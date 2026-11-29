package com.iwankurnia.gallery.core.data

import android.app.Activity
import android.app.PendingIntent
import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.CompletableDeferred

/**
 * Asks Android for permission to change photos the app doesn't own: trash, restore, favourite,
 * delete for good, or overwrite (editor "Save"). When the user granted "Manage media" in system
 * settings, Android approves these without a dialog.
 *
 * Get one with [rememberMediaRequester] in a screen; call its suspend functions from a coroutine.
 */
class MediaRequester internal constructor(
    private val resolver: ContentResolver,
    private val launch: (IntentSenderRequest) -> Unit,
) {
    internal var pending: CompletableDeferred<Boolean>? = null

    private suspend fun run(pi: PendingIntent): Boolean {
        val done = CompletableDeferred<Boolean>()
        pending?.cancel()
        pending = done
        launch(IntentSenderRequest.Builder(pi.intentSender).build())
        return done.await()
    }

    /**
     * One system request per [MAX_PER_REQUEST] items, one after another: a single request for
     * thousands of URIs is too big for Android (it fails instead of asking). False at the first
     * refusal or failure; batches before it have already gone through.
     */
    private suspend fun request(items: List<MediaItem>, create: (List<Uri>) -> PendingIntent): Boolean =
        askInBatches(items.map { it.uri }, MAX_PER_REQUEST) { batch ->
            val pi = runCatching { create(batch) }.getOrNull() ?: return@askInBatches false
            run(pi)
        }

    suspend fun trash(items: List<MediaItem>, trash: Boolean = true): Boolean =
        request(items) { MediaStore.createTrashRequest(resolver, it, trash) }

    suspend fun favourite(items: List<MediaItem>, favourite: Boolean): Boolean =
        request(items) { MediaStore.createFavoriteRequest(resolver, it, favourite) }

    suspend fun deleteForGood(items: List<MediaItem>): Boolean =
        request(items) { MediaStore.createDeleteRequest(resolver, it) }

    suspend fun write(items: List<MediaItem>): Boolean =
        request(items) { MediaStore.createWriteRequest(resolver, it) }

    companion object {
        /** Most URIs in one system request; well below the size where Android's call breaks. */
        const val MAX_PER_REQUEST = 500
    }
}

/** Runs [ask] for each batch of at most [size] items, in order; stops with false at the first false. */
internal suspend fun <T> askInBatches(items: List<T>, size: Int, ask: suspend (List<T>) -> Boolean): Boolean {
    if (items.isEmpty()) return false
    for (batch in items.chunked(size)) if (!ask(batch)) return false
    return true
}

@Composable
fun rememberMediaRequester(): MediaRequester {
    val resolver = LocalContext.current.contentResolver
    var holder: MediaRequester? = null
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        holder?.pending?.complete(result.resultCode == Activity.RESULT_OK)
        holder?.pending = null
    }
    return remember(resolver) { MediaRequester(resolver) { launcher.launch(it) } }.also { holder = it }
}
