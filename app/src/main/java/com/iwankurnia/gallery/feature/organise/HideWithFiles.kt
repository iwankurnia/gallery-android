package com.iwankurnia.gallery.feature.organise

import android.app.Activity
import android.content.Context
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.iwankurnia.gallery.core.data.EditOriginals
import com.iwankurnia.gallery.core.data.Hider
import com.iwankurnia.gallery.core.data.MediaRequester
import com.iwankurnia.gallery.core.data.openOriginalStream
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.feature.organise.vault.AddRequest
import com.iwankurnia.gallery.feature.organise.vault.AddResult
import com.iwankurnia.gallery.feature.organise.vault.FilesAccess
import com.iwankurnia.gallery.feature.organise.vault.FilesCall
import com.iwankurnia.gallery.feature.organise.vault.FilesVaultClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/**
 * Hiding for one screen, the same for every entry point: Select's Hide, pick mode with hide=true,
 * the viewer's and the long-press preview's "Hide and encrypt". Composes Files' unlock launcher and
 * the "Hidden needs the Files app" dialog; the decisions are [HideFlow]'s.
 */
@Composable
internal fun rememberFilesHider(client: FilesVaultClient, requester: MediaRequester): Hider {
    val context = LocalContext.current
    val unlock = rememberFilesUnlock(client)
    var askForFiles by remember { mutableStateOf(false) }
    if (askForFiles) {
        NeedsFilesDialog(
            turnedOff = client.access.value == FilesAccess.DISABLED,
            onGet = { askForFiles = false; client.getFiles(context) },
            onDismiss = { askForFiles = false },
        )
    }
    return remember(client, requester, unlock) {
        Hider { items, onProgress ->
            val outcome = try {
                client.holdingOpen { HideFlow(LibraryHideOps(client, context.applicationContext, requester, unlock)).run(items, onProgress) }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never expected (every step catches its own errors), but hiding must never crash a screen.
                HideOutcome.Finished(total = items.size, hidden = 0, error = "Something went wrong")
            }
            if (outcome == HideOutcome.NeedsFiles) askForFiles = true
            HideFlow.resultFor(outcome)
        }
    }
}

/** Hiding's side effects: Files' vault through [client], the library through [requester] and MediaStore. */
private class LibraryHideOps(
    private val client: FilesVaultClient,
    private val app: Context,
    private val requester: MediaRequester,
    private val openVault: suspend () -> Boolean,
) : HideOps<MediaItem> {
    private val resolver = app.contentResolver

    override suspend fun filesReady(): Boolean = client.accessNow() == FilesAccess.READY

    override suspend fun isUnlocked(): Boolean = client.isUnlockedNow()

    override suspend fun unlock(): Boolean = openVault()

    override suspend fun add(item: MediaItem): AddOutcome {
        val facts = withContext(Dispatchers.IO) { libraryFacts(item) }
        val stamp = facts.modified.takeIf { it > 0 } ?: item.sizeBytes
        val request = AddRequest(
            name = item.displayName.ifBlank { "${item.id}.${if (item.isVideo) "mp4" else "jpg"}" },
            mime = item.mimeType.ifBlank { if (item.isVideo) "video/mp4" else "image/jpeg" },
            clientKey = "gallery-hide:${item.id}:$stamp",
            dateTaken = item.dateTaken,
            modified = facts.modified,
            width = item.width,
            height = item.height,
            isVideo = item.isVideo,
            durationMs = item.durationMs,
            orientation = item.orientation,
            relativePath = item.relativePath,
            originalPath = facts.path,
        )
        // The original (location kept), so a photo keeps its GPS when it comes back out.
        val result = client.add(request) { out ->
            val input = openOriginalStream(resolver, item.uri) ?: throw FileNotFoundException("No stream for ${item.id}")
            input.use { it.copyTo(out, 256 * 1024) }
        }
        return when (result) {
            is AddResult.Added -> AddOutcome.Added(result.id)
            is AddResult.Failed -> AddOutcome.Failed(result.message)
        }
    }

    override suspend fun deleteOriginals(items: List<MediaItem>): Boolean = requester.deleteForGood(items)

    override suspend fun stillInLibrary(item: MediaItem): Boolean? = withContext(Dispatchers.IO) {
        runCatching {
            resolver.query(item.uri, arrayOf(MediaStore.MediaColumns._ID), null, null)?.use { it.moveToFirst() }
        }.getOrNull()
    }

    override suspend fun remove(vaultId: String): Boolean = client.remove(vaultId) is FilesCall.Ok

    override suspend fun discardEdits(items: List<MediaItem>) {
        // The editor's plain-text original of an edited photo must not outlive its hiding.
        withContext(Dispatchers.IO) { runCatching { EditOriginals.discard(app, items.map { it.id }) } }
    }

    override fun lock() = client.lock()

    private class Facts(val modified: Long, val path: String)

    /** DATE_MODIFIED (for the client key and the vault's metadata) and the file's path, when MediaStore has them. */
    @Suppress("DEPRECATION")
    private fun libraryFacts(item: MediaItem): Facts = runCatching {
        resolver.query(item.uri, arrayOf(MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATA), null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val modified = if (c.isNull(0)) 0L else c.getLong(0) * 1000L
            val path = if (c.isNull(1)) "" else c.getString(1).orEmpty()
            Facts(modified, path)
        }
    }.getOrNull() ?: Facts(0L, "")
}

/** Holds the one result Files' unlock screen will send back. */
private class UnlockWaiter {
    var pending: CompletableDeferred<Boolean>? = null
}

/**
 * Opens Files' unlock screen for a result (so Files can tell the caller is Gallery and gives it
 * the lease) and suspends until RESULT_OK or RESULT_CANCELED. True once the vault is open.
 */
@Composable
internal fun rememberFilesUnlock(client: FilesVaultClient): suspend () -> Boolean {
    val waiter = remember { UnlockWaiter() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        waiter.pending?.complete(r.resultCode == Activity.RESULT_OK)
        waiter.pending = null
    }
    return remember(client, launcher) {
        suspend {
            client.unlockWith { intent ->
                val done = CompletableDeferred<Boolean>()
                waiter.pending?.cancel()
                waiter.pending = done
                launcher.launch(intent)
                done.await()
            }
        }
    }
}

/**
 * While this screen is in front and the vault is open, renews Files' short lease every 30 s (each
 * provider call does), so the vault doesn't lock under someone looking at Hidden or choosing what
 * to hide next. Stops as soon as the screen isn't resumed.
 */
@Composable
internal fun KeepVaultOpenWhileShown(client: FilesVaultClient, onResume: () -> Unit = {}) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(client, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            onResume()
            while (true) {
                delay(30_000L)
                client.keepAlive()
            }
        }
    }
}

/** Shown instead of hiding when Files isn't installed. Nothing has been touched. */
@Composable
internal fun NeedsFilesDialog(turnedOff: Boolean, onGet: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
        title = { Text("Hidden needs the Files app") },
        text = {
            Text(
                if (turnedOff) "Files is turned off on this phone. Turn it on again to hide photos and videos: nothing in the vault is lost."
                else "Install Files to hide photos and videos. Gallery and Files share one encrypted vault.",
            )
        },
        confirmButton = { Button(onClick = onGet, shape = CircleShape) { Text(if (turnedOff) "Turn on Files" else "Get Files") } },
        dismissButton = { FilledTonalButton(onClick = onDismiss, shape = CircleShape) { Text("Not now") } },
        shape = RoundedCornerShape(32.dp),
    )
}
