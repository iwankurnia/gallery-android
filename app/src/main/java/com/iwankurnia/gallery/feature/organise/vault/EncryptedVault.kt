package com.iwankurnia.gallery.feature.organise.vault

import android.app.Activity
import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.util.LruCache
import com.iwankurnia.gallery.core.data.EditOriginals
import com.iwankurnia.gallery.core.data.HiddenVault
import com.iwankurnia.gallery.core.data.openOriginalStream
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import javax.crypto.AEADBadTagException
import kotlin.coroutines.cancellation.CancellationException

/**
 * The Hidden vault: photos and videos moved out of MediaStore into app-private storage, encrypted
 * (see [VaultCrypto]). Files: filesDir/vault/<id>.bin and an encrypted index (vault/index.bin).
 *
 * Lock state lives here so every screen agrees; it locks when the app goes to the background
 * (activity lifecycle callbacks) and on "Lock now". Decrypted thumbnails are cached in memory
 * only and dropped on lock.
 */
class EncryptedVault(context: Context) : HiddenVault {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "vault").apply { mkdirs() }
    private val indexFile = File(dir, "index.bin")
    private val crypto = VaultCrypto(VaultKeystore::key)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val loaded = CompletableDeferred<Unit>()
    private val decodeLimit = Semaphore(3)
    /** Big photos decode one at a time: their whole encoded bytes sit in memory while ImageDecoder runs. */
    private val bigDecodeLimit = Semaphore(1)
    private val pins = app.getSharedPreferences("hidden_vault_pin", Context.MODE_PRIVATE)

    private val _entries = MutableStateFlow<List<VaultEntry>>(emptyList())
    /** Newest first. Metadata only; the photos stay encrypted until a screen asks for one. */
    val entries: StateFlow<List<VaultEntry>> = _entries.asStateFlow()

    private val _count = MutableStateFlow(0)
    override val count: StateFlow<Int> = _count.asStateFlow()

    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    private val _hasPin = MutableStateFlow(pins.contains(K_HASH))
    val hasPin: StateFlow<Boolean> = _hasPin.asStateFlow()

    private val _unavailable = MutableStateFlow(false)
    /**
     * True while the index is on disk but could not be read just now (a Keystore or storage hiccup).
     * Nothing can be hidden or changed until it reads again ([retryLoad]); the file is left as it is.
     */
    val unavailable: StateFlow<Boolean> = _unavailable.asStateFlow()

    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount / 1024
    }

    init {
        scope.launch {
            try {
                dir.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() }
                wipeDecryptedCopies()
                load()
            } finally {
                loaded.complete(Unit)
            }
        }
        (app as? Application)?.registerActivityLifecycleCallbacks(AutoLock())
    }

    // ---- lock state -------------------------------------------------------------------------

    fun lock() {
        _unlocked.value = false
        thumbs.evictAll()
        crypto.clearKeyCache()
        graceUntil = 0L
        scope.launch { wipeDecryptedCopies() }
    }

    /** Called by the Hidden screen after BiometricPrompt succeeded. */
    fun unlockWithBiometric() {
        if (_hasPin.value) _unlocked.value = true
    }

    suspend fun unlockWithPin(pin: String): PinResult = checkPin(pin, unlock = true)

    /** Checks the PIN without unlocking (Change PIN); wrong tries count towards the wait. */
    suspend fun verifyPin(pin: String): PinResult = checkPin(pin, unlock = false)

    /**
     * The wait after wrong tries runs on the elapsed-time clock, which changing the date and time in
     * Settings does not move; see [PinPolicy.waitDeadline] for restarts. [PinResult.Wait] still carries
     * a wall-clock time, only for the countdown on screen.
     */
    private suspend fun checkPin(pin: String, unlock: Boolean): PinResult = withContext(Dispatchers.Default) {
        val now = SystemClock.elapsedRealtime()
        val boot = bootCount()
        val fails = pins.getInt(K_FAILS, 0)
        val deadline = PinPolicy.waitDeadline(fails, pins.getLong(K_DEADLINE, 0L), pins.getInt(K_BOOT, boot), now, boot)
        if (deadline > now) {
            // Stored back: after a restart the wait has just started again and must count down from here.
            pins.edit().putLong(K_DEADLINE, deadline).putInt(K_BOOT, boot).apply()
            return@withContext PinResult.Wait(System.currentTimeMillis() + (deadline - now))
        }
        val stored = pins.getString(K_HASH, null) ?: return@withContext PinResult.Wrong(PinPolicy.FREE_TRIES)
        if (PinHasher.verify(pin, stored)) {
            pins.edit().putInt(K_FAILS, 0).remove(K_DEADLINE).remove(K_BOOT).remove(K_UNTIL_OLD).apply()
            if (unlock) _unlocked.value = true
            PinResult.Ok
        } else {
            val missed = fails + 1
            val wait = PinPolicy.lockoutMillis(missed)
            pins.edit().putInt(K_FAILS, missed).putLong(K_DEADLINE, if (wait > 0) now + wait else 0L)
                .putInt(K_BOOT, boot).remove(K_UNTIL_OLD).apply()
            if (wait > 0) PinResult.Wait(System.currentTimeMillis() + wait) else PinResult.Wrong(PinPolicy.FREE_TRIES - missed)
        }
    }

    /** Settings.Global.BOOT_COUNT: tells a restart (elapsed time back to zero) apart from time passing. */
    private fun bootCount(): Int = runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)

    /** Sets the first PIN (only when none exists) and unlocks. */
    suspend fun createPin(pin: String): Boolean = withContext(Dispatchers.Default) {
        if (_hasPin.value || !PinHasher.isValid(pin)) return@withContext false
        pins.edit().putString(K_HASH, PinHasher.hash(pin)).putInt(K_FAILS, 0).remove(K_DEADLINE).remove(K_BOOT).remove(K_UNTIL_OLD).commit()
        _hasPin.value = true
        _unlocked.value = true
        true
    }

    /** Settings > Change PIN. The current PIN must be right (same back-off as unlocking). */
    suspend fun changePin(current: String, new: String): PinResult {
        if (!PinHasher.isValid(new)) return PinResult.Wrong(PinPolicy.FREE_TRIES)
        val r = checkPin(current, unlock = false)
        if (r == PinResult.Ok) withContext(Dispatchers.Default) { pins.edit().putString(K_HASH, PinHasher.hash(new)).commit() }
        return r
    }

    @Volatile private var graceUntil = 0L
    @Volatile private var pendingLock = false
    @Volatile private var backgroundedAt = 0L

    /** Keeps the vault open while the share sheet (another app) is in front, for up to two minutes. */
    fun keepOpenWhileSharing() {
        graceUntil = SystemClock.elapsedRealtime() + GRACE_MS
    }

    private inner class AutoLock : Application.ActivityLifecycleCallbacks {
        private var started = 0
        override fun onActivityStarted(activity: Activity) {
            started++
            if (pendingLock) {
                pendingLock = false
                if (SystemClock.elapsedRealtime() - backgroundedAt > GRACE_MS) lock()
            }
            graceUntil = 0L
        }

        override fun onActivityStopped(activity: Activity) {
            started = (started - 1).coerceAtLeast(0)
            if (started > 0 || activity.isChangingConfigurations) return
            val now = SystemClock.elapsedRealtime()
            if (_unlocked.value && now < graceUntil) {
                pendingLock = true
                backgroundedAt = now
            } else if (_unlocked.value) {
                lock()
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    // ---- index ------------------------------------------------------------------------------

    /**
     * Reads the index. Runs once at start, then only from [retryLoad] (under [mutex]).
     *
     * Only an index that can never be read is set aside (renamed, and the vault starts empty): a
     * failed authentication tag (wrong key, damaged file) or a file that isn't a valid index. Any
     * other error (the Keystore or storage having a bad moment) leaves the file untouched and marks
     * the vault unavailable, so a hiccup can't make everything hidden disappear.
     */
    private fun load() {
        if (!indexFile.exists()) {
            _unavailable.value = false
            return
        }
        val bytes = try {
            indexFile.readBytes()
        } catch (e: Exception) {
            markUnavailable(e)
            return
        }
        val index = try {
            VaultIndexCodec.decode(crypto.decryptBytes(bytes).decodeToString())
        } catch (e: AEADBadTagException) {
            setIndexAside(e)
            return
        } catch (e: IOException) {
            // Decrypted from memory, so an IOException is the file's own shape (header, truncation).
            setIndexAside(e)
            return
        } catch (e: IllegalArgumentException) {
            // Decrypted fine but not a valid index (SerializationException is one of these).
            setIndexAside(e)
            return
        } catch (e: Exception) {
            markUnavailable(e)
            return
        }
        _unavailable.value = false
        publish(index.entries)
        deleteOrphans(index.entries)
    }

    private fun markUnavailable(e: Exception) {
        Log.w(TAG, "Vault index could not be opened just now; leaving it as it is", e)
        _unavailable.value = true
    }

    private fun setIndexAside(e: Exception) {
        // Without the right key nothing in here can be read again; keep the file aside, start fresh.
        Log.e(TAG, "Vault index unreadable; setting it aside", e)
        indexFile.renameTo(File(dir, "$BROKEN_PREFIX${System.currentTimeMillis()}"))
        _unavailable.value = false
    }

    /**
     * Removes encrypted files the index doesn't list (left by a hide that stopped half-way). Skipped
     * while an index that was set aside is still here: its files may be wanted by whoever recovers it.
     */
    private fun deleteOrphans(entries: List<VaultEntry>) {
        val names = dir.list() ?: return
        if (names.any { it.startsWith(BROKEN_PREFIX) || it.startsWith("index.unreadable-") }) return
        val listed = entries.mapTo(HashSet()) { "${it.id}.bin" }
        names.filter { it.endsWith(".bin") && it != indexFile.name && it !in listed }.forEach { name ->
            Log.i(TAG, "Removing a vault file the index doesn't list")
            File(dir, name).delete()
        }
    }

    /** Hidden's "Try again" when the index could not be opened. */
    suspend fun retryLoad() = withContext(Dispatchers.IO) {
        loaded.await()
        mutex.withLock { if (_unavailable.value) load() }
    }

    private fun publish(list: List<VaultEntry>) {
        val sorted = list.sortedByDescending { it.dateTaken }
        _entries.value = sorted
        _count.value = sorted.size
    }

    /** Caller holds [mutex]. */
    private fun save(list: List<VaultEntry>) {
        // While the index can't be read, the list here is empty: saving would replace every hidden item.
        check(!_unavailable.value) { "Hidden can't open right now" }
        val tmp = File(dir, "index.bin.tmp")
        tmp.writeBytes(crypto.encryptBytes(VaultIndexCodec.encode(VaultIndex(entries = list)).encodeToByteArray()))
        if (!tmp.renameTo(indexFile)) throw java.io.IOException("Could not save the vault index")
        publish(list)
    }

    private fun fileOf(id: String) = File(dir, "$id.bin")

    // ---- hide / unhide / delete -------------------------------------------------------------

    override suspend fun hide(items: List<MediaItem>, requestDelete: suspend (List<MediaItem>) -> Boolean): Int =
        hide(items, requestDelete, null)

    /**
     * Encrypts a copy of each item, checks it, records it, then asks Android to delete the originals.
     * If the user says no, the copies are removed again. [onProgress] gets (done, total).
     */
    suspend fun hide(
        items: List<MediaItem>,
        requestDelete: suspend (List<MediaItem>) -> Boolean,
        onProgress: ((Int, Int) -> Unit)?,
    ): Int {
        if (items.isEmpty()) return 0
        loaded.await()
        check(!_unavailable.value) { "Hidden can't open right now" }
        // Copying and recording run as one step that cancelling can't split: otherwise encrypted
        // files could be left behind that no index entry points to.
        val copied = withContext(Dispatchers.IO + NonCancellable) {
            val out = ArrayList<Pair<MediaItem, VaultEntry>>()
            items.forEachIndexed { i, item ->
                encryptCopy(item)?.let { out += item to it }
                onProgress?.invoke(i + 1, items.size)
            }
            if (out.isNotEmpty()) {
                try {
                    mutex.withLock { save(_entries.value + out.map { it.second }) }
                } catch (e: Exception) {
                    out.forEach { fileOf(it.second.id).delete() }
                    throw e
                }
            }
            out
        }
        if (copied.isEmpty()) return 0

        val allowed = try {
            requestDelete(copied.map { it.first })
        } catch (e: CancellationException) {
            // The system dialog may still be answered after this: keep the copies rather than risk
            // losing both. At worst a photo is in the library and in Hidden.
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Delete request failed", e)
            false
        }
        val hidden = if (allowed) copied else withContext(Dispatchers.IO) {
            // Big selections are asked in several requests; any that went through before a refusal
            // already deleted their originals. Keep the copies of whatever has left the library.
            val (stillThere, gone) = copied.partition { stillInLibrary(it.first.uri) }
            if (stillThere.isNotEmpty()) {
                val ids = stillThere.map { it.second.id }.toSet()
                mutex.withLock { save(_entries.value.filterNot { it.id in ids }) }
                ids.forEach { fileOf(it).delete() }
            }
            gone
        }
        // The editor's plain-text original of an edited photo must not outlive its hiding.
        if (hidden.isNotEmpty()) withContext(Dispatchers.IO) { runCatching { EditOriginals.discard(app, hidden.map { it.first.id }) } }
        return hidden.size
    }

    /** Whether [uri] is still in the library. Unsure counts as gone, so a copy is never thrown away by mistake. */
    private fun stillInLibrary(uri: Uri): Boolean = runCatching {
        app.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null)?.use { it.moveToFirst() } ?: false
    }.getOrDefault(false)

    private fun encryptCopy(item: MediaItem): VaultEntry? {
        val id = UUID.randomUUID().toString()
        val tmp = File(dir, "$id.bin.tmp")
        return try {
            // The original, so a photo keeps its location when it is unhidden later.
            val plainBytes = openOriginalStream(app.contentResolver, item.uri)?.use { input ->
                tmp.outputStream().buffered(256 * 1024).use { crypto.encrypt(input, it) }
            } ?: return null
            // Verify: the size must match the plaintext we read, and the first segment must decrypt.
            val headerLen = tmp.inputStream().use { crypto.headerLength(it) }
            if (plainBytes <= 0 || tmp.length() != crypto.expectedFileLength(plainBytes, headerLen)) error("size check failed")
            tmp.inputStream().use { crypto.decrypt(it).use { s -> s.read(ByteArray(1)) } }
            if (!tmp.renameTo(fileOf(id))) error("rename failed")
            VaultEntry(
                id = id,
                displayName = item.displayName.ifBlank { "$id.${if (item.isVideo) "mp4" else "jpg"}" },
                mimeType = item.mimeType.ifBlank { if (item.isVideo) "video/mp4" else "image/jpeg" },
                dateTaken = item.dateTaken,
                dateAdded = item.dateAdded,
                sizeBytes = plainBytes,
                width = item.width,
                height = item.height,
                relativePath = item.relativePath,
                isVideo = item.isVideo,
                durationMs = item.durationMs,
                orientation = item.orientation,
                hiddenAt = System.currentTimeMillis(),
            )
        } catch (e: Exception) {
            Log.e(TAG, "Could not hide ${item.id}", e)
            tmp.delete()
            null
        }
    }

    /** Decrypts each entry back into MediaStore (same folder, name and date taken), then removes it here. */
    suspend fun unhide(list: List<VaultEntry>, onProgress: ((Int, Int) -> Unit)? = null): Int = withContext(Dispatchers.IO) {
        loaded.await()
        var done = 0
        list.forEachIndexed { i, e ->
            if (restore(e)) {
                mutex.withLock { save(_entries.value.filterNot { it.id == e.id }) }
                fileOf(e.id).delete()
                thumbs.remove(e.id)
                done++
            }
            onProgress?.invoke(i + 1, list.size)
        }
        done
    }

    private fun restore(e: VaultEntry): Boolean {
        val resolver = app.contentResolver
        val collection = if (e.isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val fallback = if (e.isVideo) "Movies/" else "Pictures/"
        fun insert(path: String): Uri? = resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, e.displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, e.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            if (e.dateTaken > 0) put(MediaStore.MediaColumns.DATE_TAKEN, e.dateTaken)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        })
        // The original folder may not be allowed for this collection (e.g. Download/ for images).
        val uri = runCatching { insert(e.relativePath.ifBlank { fallback }) }.getOrNull()
            ?: runCatching { insert(fallback) }.getOrNull()
            ?: return false
        return try {
            val out = resolver.openOutputStream(uri) ?: error("no output stream")
            out.use { o -> fileOf(e.id).inputStream().use { crypto.decrypt(it).use { s -> s.copyTo(o, 256 * 1024) } } }
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                if (e.dateTaken > 0) put(MediaStore.MediaColumns.DATE_TAKEN, e.dateTaken)
            }, null, null)
            true
        } catch (ex: Exception) {
            Log.e(TAG, "Could not unhide ${e.id}", ex)
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    /** Removes entries and their encrypted files for good. */
    suspend fun deleteForGood(list: List<VaultEntry>): Int = withContext(Dispatchers.IO) {
        loaded.await()
        val ids = list.map { it.id }.toSet()
        mutex.withLock { save(_entries.value.filterNot { it.id in ids }) }
        ids.forEach { fileOf(it).delete(); thumbs.remove(it) }
        ids.size
    }

    // ---- reading (only while unlocked) ------------------------------------------------------

    fun cachedThumbnail(entry: VaultEntry): Bitmap? = if (_unlocked.value) thumbs.get(entry.id) else null

    /** A small bitmap for the grid, decrypted in memory and cached until the vault locks. */
    suspend fun thumbnail(entry: VaultEntry, sizePx: Int = 360): Bitmap? {
        cachedThumbnail(entry)?.let { return it }
        if (!_unlocked.value) return null
        val bmp = decodePermit(entry) { withContext(Dispatchers.IO) { decode(entry, sizePx, crop = true) } }
        if (bmp != null && _unlocked.value) thumbs.put(entry.id, bmp)
        return bmp
    }

    /** A screen-sized bitmap for the viewer (not cached). */
    suspend fun fullImage(entry: VaultEntry, maxSidePx: Int = 2560): Bitmap? {
        if (!_unlocked.value) return null
        return decodePermit(entry) { withContext(Dispatchers.IO) { decode(entry, maxSidePx, crop = false) } }
    }

    private suspend fun <T> decodePermit(entry: VaultEntry, block: suspend () -> T): T =
        // The big-file permit first, so big photos waiting their turn don't hold the shared permits.
        if (!entry.isVideo && entry.sizeBytes > BIG_DECODE_BYTES) bigDecodeLimit.withPermit { decodeLimit.withPermit { block() } }
        else decodeLimit.withPermit { block() }

    private fun decode(entry: VaultEntry, target: Int, crop: Boolean): Bitmap? = runCatching {
        if (entry.isVideo) videoFrame(entry, target) else {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(readPlain(entry)))) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                // Grid: shortest side reaches the target. Viewer: longest side fits within it.
                val side = if (crop) minOf(w, h) else maxOf(w, h)
                var sample = 1
                while (side / (sample * 2) >= target) sample *= 2
                decoder.setTargetSampleSize(sample)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
    }.onFailure { Log.w(TAG, "Could not decode ${entry.id}", it) }.getOrNull()

    /**
     * The whole plaintext in one array of exactly its size (known from the file length), filled once:
     * no growing buffer and no second copy, so a big photo needs its size in memory once, not twice.
     */
    private fun readPlain(entry: VaultEntry): ByteArray = crypto.openRandom(fileOf(entry.id)).use { r ->
        if (r.size > Int.MAX_VALUE - 16) throw IOException("Too big to decode")
        val out = ByteArray(r.size.toInt())
        var pos = 0
        while (pos < out.size) {
            val n = r.readAt(pos.toLong(), out, pos, out.size - pos)
            if (n <= 0) throw EOFException("Vault file is truncated")
            pos += n
        }
        out
    }

    /** A frame from an encrypted video, read through [MediaDataSource] so no plain copy touches the disk. */
    private fun videoFrame(entry: VaultEntry, target: Int): Bitmap? {
        val reader = crypto.openRandom(fileOf(entry.id))
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(ReaderDataSource(reader))
            val w = entry.width.takeIf { it > 0 } ?: target
            val h = entry.height.takeIf { it > 0 } ?: target
            val scale = target.toFloat() / minOf(w, h)
            if (scale < 1f) mmr.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            else mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            runCatching { mmr.release() }
            runCatching { reader.close() }
        }
    }

    /** Random access to a hidden video's plaintext, for the player. Caller closes it. */
    fun openReader(entry: VaultEntry): VaultRandomReader {
        check(_unlocked.value) { "Vault is locked" }
        return crypto.openRandom(fileOf(entry.id))
    }

    /** Decrypts entries into the share folder and returns content URIs for a share intent. */
    suspend fun prepareShare(list: List<VaultEntry>): List<Uri> = withContext(Dispatchers.IO) {
        check(_unlocked.value) { "Vault is locked" }
        wipeDecryptedCopies()
        list.mapNotNull { e ->
            runCatching {
                val name = e.displayName.replace('/', '_').ifBlank { e.id }
                val f = File(File(VaultShareProvider.shareRoot(app), e.id).apply { mkdirs() }, name)
                f.outputStream().use { o -> fileOf(e.id).inputStream().use { crypto.decrypt(it).use { s -> s.copyTo(o, 256 * 1024) } } }
                VaultShareProvider.uriFor(app, e.id, name)
            }.onFailure { Log.w(TAG, "Could not prepare ${e.id} for sharing", it) }.getOrNull()
        }
    }

    private fun wipeDecryptedCopies() {
        VaultShareProvider.shareRoot(app).deleteRecursively()
    }

    private class ReaderDataSource(private val r: VaultRandomReader) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = r.readAt(position, buffer, offset, size)
        override fun getSize(): Long = r.size
        override fun close() = r.close()
    }

    private companion object {
        const val TAG = "HiddenVault"
        const val K_HASH = "pinHash"
        const val K_FAILS = "fails"
        /** The old wall-clock wait (a changed clock skipped it); removed on the next PIN check. */
        const val K_UNTIL_OLD = "lockedUntil"
        const val K_DEADLINE = "waitDeadlineElapsed"
        const val K_BOOT = "waitBootCount"
        const val GRACE_MS = 120_000L
        const val BROKEN_PREFIX = "index.bin.broken-"
        const val BIG_DECODE_BYTES = 16L * 1024 * 1024
    }
}
