package com.iwankurnia.gallery.feature.organise.vault

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.os.SystemClock
import android.util.Log
import com.iwankurnia.gallery.core.data.publishPending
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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import javax.crypto.AEADBadTagException

/**
 * Gallery 1.0's own Hidden vault, kept from 1.1 only so its items can be moved into Files' shared
 * vault or unhidden back to the library. Nothing new is ever hidden here.
 *
 * Files: filesDir/vault/<id>.bin (see [VaultCrypto]) and an encrypted index (vault/index.bin); the
 * index is readable without the PIN (the Keystore key opens it), so the count is known up front.
 * The PIN (pbkdf2 hash, same back-off as 1.0) gates the move and the unhide in the UI. Once the
 * vault is empty, [wipeIfEmpty] deletes its files, index, PIN and key.
 */
class LegacyVault(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "vault")
    private val indexFile = File(dir, "index.bin")
    private val crypto = VaultCrypto(VaultKeystore::key)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val loaded = CompletableDeferred<Unit>()
    private val pins = app.getSharedPreferences(PIN_PREFS, Context.MODE_PRIVATE)

    private val _entries = MutableStateFlow<List<VaultEntry>>(emptyList())
    /** Newest first. Metadata only; content stays encrypted until it is moved or unhidden. */
    val entries: StateFlow<List<VaultEntry>> = _entries.asStateFlow()

    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()

    private val _ready = MutableStateFlow(false)
    /** True once the index has been read (or found missing), so [count] can be trusted. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _unavailable = MutableStateFlow(false)
    /** The index is on disk but couldn't be read just now (a Keystore or storage hiccup); nothing changes until it reads. */
    val unavailable: StateFlow<Boolean> = _unavailable.asStateFlow()

    /** Whether Gallery 1.0 had a PIN. Items hidden before one was set have none to ask for. */
    val hasPin: Boolean get() = pins.contains(K_HASH)

    /** The stored PIN record ("pbkdf2-sha256$…"), for handing over to Files. */
    fun pinRecord(): String? = pins.getString(K_HASH, null)

    /**
     * How many digits the PIN has, once it has been typed in 1.1 (Gallery 1.0 didn't keep it), so
     * Files' keypad can submit by itself at that length. Null after a fingerprint-only unlock.
     */
    fun pinLength(): Int? = pins.getInt(K_PIN_LENGTH, 0).takeIf { it in PinHasher.MIN_LENGTH..PinHasher.MAX_LENGTH }

    init {
        scope.launch {
            try {
                if (dir.isDirectory) {
                    dir.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() }
                    load()
                    if (!_unavailable.value && _entries.value.isEmpty()) wipeLocked()
                }
            } finally {
                loaded.complete(Unit)
                _ready.value = true
            }
        }
    }

    // ---- PIN --------------------------------------------------------------------------------

    /**
     * Checks Gallery 1.0's PIN. The wait after wrong tries runs on the elapsed-time clock (see
     * [PinPolicy.waitDeadline]); [PinResult.Wait] carries a wall-clock time only for the countdown.
     */
    suspend fun verifyPin(pin: String): PinResult = withContext(Dispatchers.Default) {
        val now = SystemClock.elapsedRealtime()
        val boot = bootCount()
        val fails = pins.getInt(K_FAILS, 0)
        val deadline = PinPolicy.waitDeadline(fails, pins.getLong(K_DEADLINE, 0L), pins.getInt(K_BOOT, boot), now, boot)
        if (deadline > now) {
            pins.edit().putLong(K_DEADLINE, deadline).putInt(K_BOOT, boot).apply()
            return@withContext PinResult.Wait(System.currentTimeMillis() + (deadline - now))
        }
        val stored = pins.getString(K_HASH, null) ?: return@withContext PinResult.Wrong(PinPolicy.FREE_TRIES)
        if (PinHasher.verify(pin, stored)) {
            pins.edit().putInt(K_FAILS, 0).remove(K_DEADLINE).remove(K_BOOT).remove(K_UNTIL_OLD)
                .putInt(K_PIN_LENGTH, pin.length).apply()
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

    // ---- index ------------------------------------------------------------------------------

    /**
     * Reads the index. Only an index that can never be read is set aside (a failed authentication
     * tag or a file that isn't a valid index); any other error leaves the file untouched and marks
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
            setIndexAside(e)
            return
        } catch (e: IllegalArgumentException) {
            setIndexAside(e)
            return
        } catch (e: Exception) {
            markUnavailable(e)
            return
        }
        _unavailable.value = false
        publish(index.entries)
    }

    private fun markUnavailable(e: Exception) {
        Log.w(TAG, "Gallery 1.0's vault index could not be opened just now; leaving it as it is", e)
        _unavailable.value = true
    }

    private fun setIndexAside(e: Exception) {
        Log.e(TAG, "Gallery 1.0's vault index is unreadable; setting it aside", e)
        indexFile.renameTo(File(dir, "$BROKEN_PREFIX${System.currentTimeMillis()}"))
        _unavailable.value = false
    }

    /** "Try again" when the index could not be opened. */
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
        check(!_unavailable.value) { "Gallery 1.0's hidden items can't be opened right now" }
        val tmp = File(dir, "index.bin.tmp")
        tmp.writeBytes(crypto.encryptBytes(VaultIndexCodec.encode(VaultIndex(entries = list)).encodeToByteArray()))
        if (!tmp.renameTo(indexFile)) throw IOException("Could not save the vault index")
        publish(list)
    }

    private fun fileOf(id: String) = File(dir, "$id.bin")

    // ---- moving out -------------------------------------------------------------------------

    /** The decrypted content of one item, streamed (every segment authenticated). Caller closes it. */
    fun openPlain(entry: VaultEntry): InputStream = crypto.decrypt(fileOf(entry.id).inputStream().buffered(256 * 1024))

    /** Deletes one item (its index entry, saved at once, then its file). False when it couldn't be saved. */
    suspend fun deleteOne(entry: VaultEntry): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        loaded.await()
        runCatching {
            mutex.withLock { save(_entries.value.filterNot { it.id == entry.id }) }
            fileOf(entry.id).delete()
            true
        }.onFailure { Log.w(TAG, "Couldn't remove a Gallery 1.0 item", it) }.getOrDefault(false)
    }

    /** Decrypts each entry back into MediaStore (same folder, name and date taken), then removes it here. */
    suspend fun unhide(list: List<VaultEntry>, onProgress: ((Int, Int) -> Unit)? = null): Int = withContext(Dispatchers.IO + NonCancellable) {
        loaded.await()
        var done = 0
        list.forEachIndexed { i, e ->
            onProgress?.invoke(i + 1, list.size)
            if (restore(e)) {
                mutex.withLock { save(_entries.value.filterNot { it.id == e.id }) }
                fileOf(e.id).delete()
                done++
            }
        }
        done
    }

    /**
     * Writes the original bytes back (so a photo keeps its location) as a pending MediaStore item and
     * pins its capture date when publishing it ([publishPending]).
     */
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
            out.use { o -> openPlain(e).use { s -> s.copyTo(o, 256 * 1024) } }
            publishPending(resolver, uri, e.dateTaken)
            true
        } catch (ex: Exception) {
            Log.e(TAG, "Could not unhide ${e.id}", ex)
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    // ---- when it is empty -------------------------------------------------------------------

    /**
     * Once everything has moved or been unhidden: deletes the vault's files, index, PIN and key, so
     * Hidden never mentions Gallery 1.0 again. Does nothing while the index can't be read, while it
     * still lists anything, or when an index that was set aside is still there.
     */
    suspend fun wipeIfEmpty(): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        loaded.await()
        mutex.withLock { wipeLocked() }
    }

    private fun wipeLocked(): Boolean {
        if (_unavailable.value || _entries.value.isNotEmpty()) return false
        val names = dir.list().orEmpty()
        if (names.any { it.startsWith(BROKEN_PREFIX) || it.startsWith("index.unreadable-") }) return false
        if (dir.exists() && !dir.deleteRecursively()) return false
        pins.edit().clear().commit()
        VaultKeystore.delete()
        _count.value = 0
        Log.i(TAG, "Gallery 1.0's vault is empty; its files, PIN and key are gone")
        return true
    }

    private companion object {
        const val TAG = "LegacyVault"
        const val PIN_PREFS = "hidden_vault_pin"
        const val K_HASH = "pinHash"
        const val K_PIN_LENGTH = "pinLength"
        const val K_FAILS = "fails"
        /** The old wall-clock wait (a changed clock skipped it); removed on the next PIN check. */
        const val K_UNTIL_OLD = "lockedUntil"
        const val K_DEADLINE = "waitDeadlineElapsed"
        const val K_BOOT = "waitBootCount"
        const val BROKEN_PREFIX = "index.bin.broken-"
    }
}
