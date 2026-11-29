package com.iwankurnia.gallery.core.data

import android.app.Activity
import android.app.PendingIntent
import android.content.ContentResolver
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

    suspend fun trash(items: List<MediaItem>, trash: Boolean = true): Boolean =
        items.isNotEmpty() && run(MediaStore.createTrashRequest(resolver, items.map { it.uri }, trash))

    suspend fun favourite(items: List<MediaItem>, favourite: Boolean): Boolean =
        items.isNotEmpty() && run(MediaStore.createFavoriteRequest(resolver, items.map { it.uri }, favourite))

    suspend fun deleteForGood(items: List<MediaItem>): Boolean =
        items.isNotEmpty() && run(MediaStore.createDeleteRequest(resolver, items.map { it.uri }))

    suspend fun write(items: List<MediaItem>): Boolean =
        items.isNotEmpty() && run(MediaStore.createWriteRequest(resolver, items.map { it.uri }))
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
