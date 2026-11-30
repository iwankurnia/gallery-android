package com.iwankurnia.gallery.feature.organise.vault

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.AssetFileDescriptor
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Composable
import com.iwankurnia.gallery.core.data.HiddenStatus
import com.iwankurnia.gallery.core.data.HiddenVault
import com.iwankurnia.gallery.core.data.Hider
import com.iwankurnia.gallery.core.data.MediaRequester
import com.iwankurnia.gallery.feature.organise.rememberFilesHider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException

/** Whether Gallery can use Files' vault, and if not, why. */
enum class FilesAccess {
    /** Files isn't installed. */
    MISSING,
    /** Installed, but a version without the shared vault (or its vault is switched off). */
    OLD_VERSION,
    /** Installed, but signed with another key, so the two apps can't share a vault. */
    OTHER_SIGNER,
    /** Installed and signed alike, but Android hasn't granted Gallery the vault permission. */
    NO_PERMISSION,
    /** Installed, but turned off in Android's settings (Apps > Files > Disable). */
    DISABLED,
    READY,
}

/** One photo or video in Files' vault, as its provider lists it. Times are epoch ms (0 = unknown). */
data class FilesItem(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val modified: Long,
    val dateTaken: Long,
    val width: Int,
    val height: Int,
    val isVideo: Boolean,
    val relativePath: String,
    val durationMs: Long,
    val orientation: Int,
    val addedAt: Long,
    val addedBy: String,
) {
    /** The date shown and sorted by: when it was taken, else last modified, else when it was hidden. */
    val shownDate: Long get() = dateTaken.takeIf { it > 0 } ?: modified.takeIf { it > 0 } ?: addedAt
}

/** Metadata sent with `add`. [clientKey] makes retries safe ("gallery:<id>", "gallery-hide:<id>:<stamp>"). */
data class AddRequest(
    val name: String,
    val mime: String,
    val clientKey: String,
    val dateTaken: Long = 0L,
    val modified: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val isVideo: Boolean = false,
    val durationMs: Long = 0L,
    val orientation: Int = 0,
    val relativePath: String = "",
    val originalPath: String = "",
)

/** A provider call's answer: ok with its result, or an error code with a sentence to show. */
sealed interface FilesCall {
    data class Ok(val result: Bundle) : FilesCall
    data class Error(val code: String, val message: String) : FilesCall
}

sealed interface AddResult {
    /** In the vault, and Files' read-back matched what Gallery sent byte for byte. */
    data class Added(val id: String, val existing: Boolean) : AddResult
    data class Failed(val code: String, val message: String) : AddResult
}

/**
 * Gallery's Hidden from 1.1: a client of the one vault the Files app keeps (key, files, index, PIN)
 * through its signature-protected provider (Files' docs/VAULT_PROVIDER.md). Gallery keeps nothing
 * hidden itself; [legacy] is only there to move or unhide what Gallery 1.0 hid on its own.
 *
 * Every provider call runs off the main thread through an unstable provider client (so Files
 * stopping can't take Gallery down with it), and every failure, including Files missing or a
 * SecurityException, becomes a calm sentence instead of a crash.
 */
class FilesVaultClient(context: Context) : HiddenVault {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val itemsUri: Uri = Uri.Builder().scheme("content").authority(FilesContract.AUTHORITY).appendPath(FilesContract.PATH_ITEMS).build()
    private fun itemUri(id: String): Uri = itemsUri.buildUpon().appendPath(id).build()

    /** Gallery 1.0's own vault: read, unhide and move out only. Opened when Hidden first asks. */
    val legacy: LegacyVault by lazy { LegacyVault(app) }

    private val _access = MutableStateFlow(checkAccess())
    val access: StateFlow<FilesAccess> = _access.asStateFlow()

    private val _unlocked = MutableStateFlow(false)
    /** Whether Files' vault is open (as far as Gallery last heard; Files tells it about every change). */
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    private val _hasPin = MutableStateFlow<Boolean?>(null)
    /** Whether Files' vault has a PIN yet; null until Files has answered. */
    val hasPin: StateFlow<Boolean?> = _hasPin.asStateFlow()

    private val _items = MutableStateFlow<List<FilesItem>>(emptyList())
    /** Photos and videos in the vault, newest first; empty while locked. Files' other files are left out. */
    val items: StateFlow<List<FilesItem>> = _items.asStateFlow()

    private val _itemsLoaded = MutableStateFlow(false)
    /** True once the list has been read since the vault opened (so "nothing hidden" isn't shown too early). */
    val itemsLoaded: StateFlow<Boolean> = _itemsLoaded.asStateFlow()

    override val status: StateFlow<HiddenStatus> = combine(_access, _unlocked, _items) { a, u, list -> statusOf(a, u, list.size) }
        .stateIn(scope, SharingStarted.Eagerly, statusOf(_access.value, false, 0))

    private fun statusOf(a: FilesAccess, unlocked: Boolean, count: Int): HiddenStatus = when {
        a == FilesAccess.DISABLED -> HiddenStatus.FilesOff
        a != FilesAccess.READY -> HiddenStatus.NeedsFiles
        !unlocked -> HiddenStatus.Locked
        else -> HiddenStatus.Open(count)
    }

    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount / 1024
    }
    private val decodeLimit = Semaphore(3)
    /** Big photos decode one at a time. */
    private val bigDecodeLimit = Semaphore(1)

    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var observing = false
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        // Files notifies "items" whenever the list or the lock state changes.
        override fun onChange(selfChange: Boolean) = refresh()
    }

    /** Hiding, moving or unlocking in progress: going to the background must not lock the vault under it. */
    private val holds = AtomicInteger(0)
    /** Gallery opened or used the vault since it last locked; only then does leaving Gallery lock it. */
    @Volatile private var usedSinceLock = false
    @Volatile private var startedActivities = 0
    @Volatile private var graceUntil = 0L
    @Volatile private var pendingLock = false
    @Volatile private var backgroundedAt = 0L

    init {
        scope.launch { for (r in refreshRequests) refreshNow() }
        scope.launch { wipeShareCopies() }
        refresh()
        // The container is made during the first composition, after the activity has started, so
        // that start was missed: count it from the process's own importance instead.
        startedActivities = if (visibleNow()) 1 else 0
        (app as? Application)?.registerActivityLifecycleCallbacks(AutoLock())
    }

    private fun visibleNow(): Boolean = runCatching {
        val info = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(info)
        info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }.getOrDefault(true)

    // ---- Files: installed, ours, reachable --------------------------------------------------

    private fun checkAccess(): FilesAccess = try {
        val pm = app.packageManager
        val info = try {
            pm.getPackageInfo(FilesContract.PACKAGE, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return FilesAccess.MISSING
        }
        when {
            // Same signing key, or the two apps can't share a vault (Files refuses anyone else anyway).
            pm.checkSignatures(app.packageName, FilesContract.PACKAGE) != PackageManager.SIGNATURE_MATCH -> FilesAccess.OTHER_SIGNER
            // A turned-off app has no provider either; say so rather than "update Files".
            info.applicationInfo?.enabled == false -> FilesAccess.DISABLED
            pm.resolveContentProvider(FilesContract.AUTHORITY, 0)?.packageName != FilesContract.PACKAGE -> FilesAccess.OLD_VERSION
            app.checkSelfPermission(FilesContract.PERMISSION) != PackageManager.PERMISSION_GRANTED -> FilesAccess.NO_PERMISSION
            else -> FilesAccess.READY
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't check for Files", e)
        FilesAccess.MISSING
    }

    /** Checks again, now, whether Files is installed and lets Gallery in. */
    suspend fun accessNow(): FilesAccess = withContext(Dispatchers.IO) { checkAccess().also { _access.value = it } }

    /** Re-reads whether Files is there and whether its vault is open (and the list, when it is). */
    fun refresh() {
        refreshRequests.trySend(Unit)
    }

    private fun refreshNow() {
        val a = checkAccess()
        if (a != _access.value) Log.i(TAG, "Files: ${_access.value} -> $a")
        _access.value = a
        if (a != FilesAccess.READY) {
            stopObserving()
            setLocked()
            return
        }
        startObserving()
        when (val r = call(FilesContract.METHOD_UNLOCK_STATE)) {
            is FilesCall.Ok -> {
                _hasPin.value = r.result.getBoolean(FilesContract.RESULT_HAS_PIN)
                if (r.result.getBoolean(FilesContract.RESULT_UNLOCKED)) loadItems() else setLocked()
            }
            is FilesCall.Error -> setLocked()
        }
    }

    private fun startObserving() {
        if (observing) return
        observing = runCatching {
            resolver.registerContentObserver(itemsUri, true, observer)
            true
        }.getOrElse { Log.w(TAG, "Can't watch Files' vault", it); false }
    }

    private fun stopObserving() {
        if (!observing) return
        runCatching { resolver.unregisterContentObserver(observer) }
        observing = false
    }

    // ---- provider plumbing ------------------------------------------------------------------

    /** One provider call, never throwing. Blocking: call off the main thread. */
    private fun call(method: String, arg: String? = null, extras: Bundle? = null): FilesCall {
        var result: Bundle? = null
        try {
            val client = resolver.acquireUnstableContentProviderClient(FilesContract.AUTHORITY)
                ?: return FilesCall.Error(FilesContract.ERROR_UNREACHABLE, FilesMessages.UNREACHABLE)
            try {
                result = client.call(method, arg, extras)
            } finally {
                client.close()
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Files refused $method", e)
            return FilesCall.Error(FilesContract.ERROR_NOT_ALLOWED, FilesMessages.NO_ACCESS)
        } catch (e: DeadObjectException) {
            return FilesCall.Error(FilesContract.ERROR_FAILED, FilesMessages.STOPPED)
        } catch (e: Exception) {
            Log.w(TAG, "Files call $method failed", e)
            return FilesCall.Error(FilesContract.ERROR_UNREACHABLE, FilesMessages.UNREACHABLE)
        }
        if (result == null) return FilesCall.Error(FilesContract.ERROR_FAILED, FilesMessages.forCode(FilesContract.ERROR_FAILED, null))
        if (result.getBoolean(FilesContract.RESULT_OK, false)) return FilesCall.Ok(result)
        val code = result.getString(FilesContract.RESULT_ERROR) ?: FilesContract.ERROR_FAILED
        if (code == FilesContract.ERROR_LOCKED) {
            setLocked()
            refresh()
        }
        return FilesCall.Error(code, FilesMessages.forCode(code, result.getString(FilesContract.RESULT_MESSAGE)))
    }

    /** Reads the list. Null when Files couldn't be asked (locked: the state flips to locked). */
    private fun queryItems(): List<FilesItem>? = try {
        val client = resolver.acquireUnstableContentProviderClient(FilesContract.AUTHORITY) ?: return null
        try {
            client.query(itemsUri, FilesContract.COLUMNS, null, null, null)?.use { c ->
                fun idx(name: String) = c.getColumnIndex(name)
                val iId = idx(FilesContract.COL_ID)
                val iName = idx(FilesContract.COL_NAME)
                val iMime = idx(FilesContract.COL_MIME)
                val iSize = idx(FilesContract.COL_SIZE)
                val iMod = idx(FilesContract.COL_MODIFIED)
                val iTaken = idx(FilesContract.COL_DATE_TAKEN)
                val iW = idx(FilesContract.COL_WIDTH)
                val iH = idx(FilesContract.COL_HEIGHT)
                val iVideo = idx(FilesContract.COL_IS_VIDEO)
                val iRel = idx(FilesContract.COL_RELATIVE_PATH)
                val iDur = idx(FilesContract.COL_DURATION_MS)
                val iOri = idx(FilesContract.COL_ORIENTATION)
                val iKind = idx(FilesContract.COL_KIND)
                val iAdded = idx(FilesContract.COL_ADDED_AT)
                val iBy = idx(FilesContract.COL_ADDED_BY)
                fun str(i: Int) = if (i >= 0) c.getString(i).orEmpty() else ""
                fun long(i: Int) = if (i >= 0 && !c.isNull(i)) c.getLong(i) else 0L
                fun int(i: Int) = if (i >= 0 && !c.isNull(i)) c.getInt(i) else 0
                val out = ArrayList<FilesItem>(c.count)
                while (c.moveToNext()) {
                    val mime = str(iMime)
                    val kind = str(iKind)
                    val video = int(iVideo) == 1 || mime.startsWith("video/") || kind == "VIDEO"
                    val photo = mime.startsWith("image/") || kind == "IMAGE"
                    // Files' vault also holds documents and the like; Gallery shows photos and videos.
                    if (!video && !photo) continue
                    val id = str(iId)
                    if (id.isEmpty()) continue
                    out += FilesItem(
                        id = id, name = str(iName), mime = mime.ifBlank { if (video) "video/mp4" else "image/jpeg" },
                        size = long(iSize), modified = long(iMod), dateTaken = long(iTaken),
                        width = int(iW), height = int(iH), isVideo = video, relativePath = str(iRel),
                        durationMs = long(iDur), orientation = int(iOri), addedAt = long(iAdded), addedBy = str(iBy),
                    )
                }
                out.sortedByDescending { it.shownDate }
            }
        } finally {
            client.close()
        }
    } catch (e: IllegalStateException) {
        // "Unlock the vault in Files first."
        setLocked()
        null
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't list Files' vault", e)
        null
    }

    private fun loadItems() {
        val list = queryItems() ?: return
        val ids = list.mapTo(HashSet()) { it.id }
        thumbs.snapshot().keys.filterNot { it in ids }.forEach { thumbs.remove(it) }
        _items.value = list
        _itemsLoaded.value = true
        _unlocked.value = true
    }

    private fun setLocked() {
        val was = _unlocked.value
        _unlocked.value = false
        _items.value = emptyList()
        _itemsLoaded.value = false
        thumbs.evictAll()
        usedSinceLock = false
        if (was && SystemClock.elapsedRealtime() >= graceUntil) scope.launch { wipeShareCopies() }
    }

    /** The plaintext of one item: a read-only, seekable descriptor from Files. Blocking; caller closes it. */
    fun openItem(id: String): ParcelFileDescriptor? = try {
        val client = resolver.acquireUnstableContentProviderClient(FilesContract.AUTHORITY)
        try {
            client?.openFile(itemUri(id), "r")
        } finally {
            client?.close()
        }
    } catch (e: Exception) {
        // FileNotFoundException("Unlock the vault in Files first."), SecurityException, Files gone.
        Log.w(TAG, "Couldn't open a vault item: ${e.message}")
        null
    }

    /**
     * The item's thumbnail as Files keeps it in the vault (items/<id>/thumb), sampled for a grid tile
     * of [target] px. Null when Files has none for it, is locked, or predates stored thumbnails.
     */
    private fun storedThumbnail(item: FilesItem, target: Int): Bitmap? {
        val pfd = try {
            val client = resolver.acquireUnstableContentProviderClient(FilesContract.AUTHORITY) ?: return null
            try {
                client.openFile(itemUri(item.id).buildUpon().appendPath(FilesContract.PATH_THUMB).build(), "r")
            } finally {
                client.close()
            }
        } catch (e: Exception) {
            // FileNotFoundException: no stored thumbnail (or an older Files): decode the item instead.
            null
        } ?: return null
        return try {
            // Read in full: a thumbnail is small, and Files may hand it over as a pipe (not seekable).
            val bytes = ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
            if (bytes.isEmpty()) return null
            Log.d(TAG, "Stored thumbnail for ${item.id}: ${bytes.size} bytes")
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                var sample = 1
                while (minOf(info.size.width, info.size.height) / (sample * 2) >= target) sample *= 2
                decoder.setTargetSampleSize(sample)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read a stored vault thumbnail: ${e.message}")
            null
        } finally {
            runCatching { pfd.close() }
        }
    }

    // ---- lock and unlock --------------------------------------------------------------------

    private suspend fun readState(): Boolean? = withContext(Dispatchers.IO) {
        (call(FilesContract.METHOD_UNLOCK_STATE) as? FilesCall.Ok)?.result?.let {
            _hasPin.value = it.getBoolean(FilesContract.RESULT_HAS_PIN)
            it.getBoolean(FilesContract.RESULT_UNLOCKED)
        }
    }

    /** Asks Files whether its vault has a PIN yet; null when Files couldn't be asked. */
    suspend fun hasPinNow(): Boolean? = withContext(Dispatchers.IO) {
        (call(FilesContract.METHOD_HAS_PIN) as? FilesCall.Ok)?.result?.getBoolean(FilesContract.RESULT_HAS_PIN)?.also { _hasPin.value = it }
    }

    /** Asks the provider (the truth) whether the vault is open now. */
    suspend fun isUnlockedNow(): Boolean = readState() ?: false

    fun unlockIntent(): Intent = Intent(FilesContract.ACTION_UNLOCK_VAULT).setPackage(FilesContract.PACKAGE)

    /**
     * Opens Files' unlock screen through [start] (which launches [unlockIntent] for a result and
     * returns whether it came back RESULT_OK) and waits. True once the provider says the vault is open.
     */
    suspend fun unlockWith(start: suspend (Intent) -> Boolean): Boolean {
        if (_access.value != FilesAccess.READY) return false
        if (readState() == true) {
            usedSinceLock = true
            refresh()
            return true
        }
        val ok = holdingOpen {
            try {
                start(unlockIntent())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't open Files' unlock screen", e)
                false
            }
        }
        val open = readState() ?: ok
        if (open) usedSinceLock = true
        refresh()
        return open
    }

    /** Locks Files' vault now (Lock now, leaving Hidden, Gallery going to the background). */
    fun lock() {
        setLocked()
        pendingLock = false
        if (_access.value == FilesAccess.READY) scope.launch { call(FilesContract.METHOD_LOCK) }
    }

    /** Hidden is on screen and open: leaving Gallery from here locks the vault. */
    fun markInUse() {
        if (_unlocked.value) usedSinceLock = true
    }

    /**
     * Renews Files' short lease while Hidden is on screen (each provider call does), so the vault
     * doesn't lock under someone who is just looking. Also keeps the list fresh.
     */
    suspend fun keepAlive() = withContext(Dispatchers.IO) { if (_unlocked.value) loadItems() }

    /** Keeps the vault open while the share sheet (another app) is in front, for up to two minutes. */
    fun keepOpenWhileSharing() {
        graceUntil = SystemClock.elapsedRealtime() + GRACE_MS
    }

    /**
     * Runs [block] (an unlock, a hide, a move) without the vault being locked by Gallery going to
     * the background meanwhile. If Gallery is in the background when it ends, it locks then.
     */
    suspend fun <T> holdingOpen(block: suspend () -> T): T {
        holds.incrementAndGet()
        try {
            return block()
        } finally {
            if (holds.decrementAndGet() == 0 && startedActivities == 0 && usedSinceLock) {
                Handler(Looper.getMainLooper()).post { if (startedActivities == 0 && holds.get() == 0 && usedSinceLock) lock() }
            }
        }
    }

    private inner class AutoLock : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            startedActivities++
            if (pendingLock) {
                pendingLock = false
                if (SystemClock.elapsedRealtime() - backgroundedAt > GRACE_MS) lock()
            }
            graceUntil = 0L
            // Whether Files is there and turned on is a quick PackageManager read: take it straight
            // away, so the tile and Settings are right even if a vault call in the queue is slow.
            scope.launch {
                val a = checkAccess()
                if (a != _access.value) {
                    Log.i(TAG, "Files: ${_access.value} -> $a")
                    _access.value = a
                }
            }
            refresh()
        }

        override fun onActivityStopped(activity: Activity) {
            startedActivities = (startedActivities - 1).coerceAtLeast(0)
            if (startedActivities > 0 || activity.isChangingConfigurations) return
            if (!usedSinceLock || holds.get() > 0) return
            val now = SystemClock.elapsedRealtime()
            if (now < graceUntil) {
                pendingLock = true
                backgroundedAt = now
            } else {
                lock()
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    // ---- changing the vault -----------------------------------------------------------------

    /**
     * Hands Gallery 1.0's PIN record (and its fingerprint choice) to Files, which has none yet.
     * [pinLength], when known, lets Files' keypad submit by itself; without it Files shows an Unlock button.
     */
    suspend fun adoptPin(record: PinRecord, fingerprint: Boolean, pinLength: Int?): FilesCall = withContext(Dispatchers.IO) {
        call(FilesContract.METHOD_ADOPT_PIN, null, Bundle().apply {
            putByteArray(FilesContract.EXTRA_SALT, record.salt)
            putByteArray(FilesContract.EXTRA_HASH, record.hash)
            putInt(FilesContract.EXTRA_ITERATIONS, record.iterations)
            putBoolean(FilesContract.EXTRA_FINGERPRINT, fingerprint)
            if (pinLength != null) putInt(FilesContract.EXTRA_PIN_LENGTH, pinLength)
        }).also { if (it is FilesCall.Ok) _hasPin.value = true }
    }

    /** Unhide: Files puts the file back in its folder (or Download) and tells MediaStore. */
    suspend fun takeOut(item: FilesItem): FilesCall = withContext(Dispatchers.IO) {
        call(FilesContract.METHOD_TAKE_OUT, item.id).also { if (it is FilesCall.Ok) dropLocally(item.id) }
    }

    /** Deletes an item from the vault for good. */
    suspend fun remove(id: String): FilesCall = withContext(Dispatchers.IO) {
        call(FilesContract.METHOD_REMOVE, id).also { if (it is FilesCall.Ok) dropLocally(id) }
    }

    private fun dropLocally(id: String) {
        thumbs.remove(id)
        _items.value = _items.value.filterNot { it.id == id }
    }

    /**
     * Streams one item into the vault through a reliable pipe: [produce] writes the plaintext on a
     * second thread that counts and hashes as it goes (and tells Files if it fails half-way), while
     * Files reads, encrypts, syncs and reads it back. Added only when Files' read-back size and
     * SHA-256 equal the writer's. Blocking work runs on the IO pool and can't be cancelled half-way.
     */
    suspend fun add(request: AddRequest, produce: (OutputStream) -> Unit): AddResult = withContext(Dispatchers.IO + NonCancellable) {
        if (_access.value != FilesAccess.READY) return@withContext AddResult.Failed(FilesContract.ERROR_UNREACHABLE, FilesMessages.UNREACHABLE)
        val pipe = try {
            ParcelFileDescriptor.createReliablePipe()
        } catch (e: IOException) {
            return@withContext AddResult.Failed(FilesContract.ERROR_FAILED, "Couldn't start the copy. Try again.")
        }
        val read = pipe[0]
        val write = pipe[1]
        coroutineScope {
            val writer = async(Dispatchers.IO) { writeHashing(PfdSink(write), produce) }
            val answer = try {
                call(FilesContract.METHOD_ADD, null, Bundle().apply {
                    putParcelable(FilesContract.EXTRA_FD, read)
                    putString(FilesContract.EXTRA_NAME, request.name)
                    putString(FilesContract.EXTRA_MIME, request.mime)
                    putString(FilesContract.EXTRA_CLIENT_KEY, request.clientKey)
                    putLong(FilesContract.EXTRA_DATE_TAKEN, request.dateTaken)
                    putLong(FilesContract.EXTRA_MODIFIED, request.modified)
                    putInt(FilesContract.EXTRA_WIDTH, request.width)
                    putInt(FilesContract.EXTRA_HEIGHT, request.height)
                    putBoolean(FilesContract.EXTRA_IS_VIDEO, request.isVideo)
                    putLong(FilesContract.EXTRA_DURATION_MS, request.durationMs)
                    putInt(FilesContract.EXTRA_ORIENTATION, request.orientation)
                    putString(FilesContract.EXTRA_RELATIVE_PATH, request.relativePath)
                    putString(FilesContract.EXTRA_ORIGINAL_PATH, request.originalPath)
                })
            } finally {
                // Our copy of the reading end. Closing it also unblocks a writer Files stopped reading.
                runCatching { read.close() }
            }
            val written = writer.await()
            when {
                answer is FilesCall.Error -> AddResult.Failed(answer.code, answer.message)
                written is WriteResult.Failed -> {
                    undoNewAdd(answer as FilesCall.Ok)
                    AddResult.Failed(FilesContract.ERROR_FAILED, sourceFailure(written.error))
                }
                else -> {
                    val ok = (answer as FilesCall.Ok).result
                    val id = ok.getString(FilesContract.RESULT_ID).orEmpty()
                    val check = (written as WriteResult.Done).written
                    if (id.isNotEmpty() && check.matches(ok.getLong(FilesContract.RESULT_SIZE, -1L), ok.getString(FilesContract.RESULT_SHA256))) {
                        usedSinceLock = true
                        AddResult.Added(id, ok.getBoolean(FilesContract.RESULT_EXISTING))
                    } else {
                        undoNewAdd(answer)
                        AddResult.Failed(FilesContract.ERROR_MISMATCH, FilesMessages.forCode(FilesContract.ERROR_MISMATCH, null))
                    }
                }
            }
        }
    }

    /** Files kept something that doesn't match what Gallery sent: take it out again (only if it is new). */
    private fun undoNewAdd(ok: FilesCall.Ok) {
        val id = ok.result.getString(FilesContract.RESULT_ID) ?: return
        if (!ok.result.getBoolean(FilesContract.RESULT_EXISTING)) call(FilesContract.METHOD_REMOVE, id)
    }

    private fun sourceFailure(e: Throwable): String = when (e) {
        is java.io.FileNotFoundException -> "That photo couldn't be opened, so it wasn't hidden."
        else -> "The copy into the vault stopped part-way, so nothing was kept. Try again."
    }

    private class PfdSink(private val pfd: ParcelFileDescriptor) : PipeSink {
        // Never closed itself: closing the descriptor (normally or with an error) is what Files sees.
        override val stream: OutputStream = FileOutputStream(pfd.fileDescriptor).buffered(256 * 1024)
        override fun close() = pfd.close()
        override fun closeWithError(message: String) = pfd.closeWithError(message)
    }

    // ---- reading (only while unlocked) ------------------------------------------------------

    fun cachedThumbnail(item: FilesItem): Bitmap? = if (_unlocked.value) thumbs.get(item.id) else null

    /** A small bitmap for the grid, decoded in memory from Files' descriptor and cached until the vault locks. */
    suspend fun thumbnail(item: FilesItem, sizePx: Int = 360): Bitmap? {
        cachedThumbnail(item)?.let { return it }
        if (!_unlocked.value) return null
        // The thumbnail Files keeps (encrypted) in the vault first: a few KB instead of the whole item.
        val bmp = decodeLimit.withPermit { withContext(Dispatchers.IO) { storedThumbnail(item, sizePx) } }
            ?: decodePermit(item) { withContext(Dispatchers.IO) { decode(item, sizePx, crop = true) } }
        if (bmp != null && _unlocked.value) thumbs.put(item.id, bmp)
        return bmp
    }

    /** A screen-sized bitmap for the viewer (not cached). */
    suspend fun fullImage(item: FilesItem, maxSidePx: Int = 2560): Bitmap? {
        if (!_unlocked.value) return null
        return decodePermit(item) { withContext(Dispatchers.IO) { decode(item, maxSidePx, crop = false) } }
    }

    private suspend fun <T> decodePermit(item: FilesItem, block: suspend () -> T): T =
        if (!item.isVideo && item.size > BIG_DECODE_BYTES) bigDecodeLimit.withPermit { decodeLimit.withPermit { block() } }
        else decodeLimit.withPermit { block() }

    private fun decode(item: FilesItem, target: Int, crop: Boolean): Bitmap? {
        val pfd = openItem(item.id) ?: return null
        return try {
            if (item.isVideo) videoFrame(pfd, item, target) else {
                // Seekable descriptor: ImageDecoder reads only what it needs and applies EXIF rotation.
                val source = ImageDecoder.createSource { AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH) }
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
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
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't decode a vault item: ${e.message}")
            null
        } finally {
            runCatching { pfd.close() }
        }
    }

    private fun videoFrame(pfd: ParcelFileDescriptor, item: FilesItem, target: Int): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(pfd.fileDescriptor)
            val w = item.width.takeIf { it > 0 } ?: target
            val h = item.height.takeIf { it > 0 } ?: target
            val scale = target.toFloat() / minOf(w, h)
            if (scale < 1f) mmr.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            else mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            runCatching { mmr.release() }
        }
    }

    /** Copies items into the share folder (cleared on lock) and returns content URIs for a share intent. */
    suspend fun prepareShare(list: List<FilesItem>): List<Uri> = withContext(Dispatchers.IO) {
        wipeShareCopies()
        list.mapNotNull { item ->
            runCatching {
                val pfd = openItem(item.id) ?: error("locked")
                val folder = item.id.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val name = item.name.replace('/', '_').ifBlank { folder }
                val f = File(File(VaultShareProvider.shareRoot(app), folder).apply { mkdirs() }, name)
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input -> f.outputStream().use { input.copyTo(it, 256 * 1024) } }
                VaultShareProvider.uriFor(app, folder, name)
            }.onFailure { Log.w(TAG, "Couldn't get a vault item ready to share", it) }.getOrNull()
        }
    }

    private fun wipeShareCopies() {
        runCatching { VaultShareProvider.shareRoot(app).deleteRecursively() }
    }

    // ---- outside Hidden ---------------------------------------------------------------------

    override fun openFiles(context: Context) {
        val launch = if (_access.value == FilesAccess.READY) app.packageManager.getLaunchIntentForPackage(FilesContract.PACKAGE) else null
        startSafely(context, launch ?: getFilesIntent())
    }

    /** The page to download Files, or Files' page in Android's settings when it's only turned off. */
    fun getFiles(context: Context) = startSafely(context, getFilesIntent())

    private fun getFilesIntent() =
        if (_access.value == FilesAccess.DISABLED) {
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", FilesContract.PACKAGE, null))
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(FilesContract.RELEASES_URL))
        }

    private fun startSafely(context: Context, intent: Intent) {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure { Log.w(TAG, "Couldn't open ${intent.action}", it) }
    }

    @Composable
    override fun rememberHider(requester: MediaRequester): Hider = rememberFilesHider(this, requester)

    private companion object {
        const val TAG = "FilesVault"
        const val GRACE_MS = 120_000L
        const val BIG_DECODE_BYTES = 16L * 1024 * 1024
    }
}
