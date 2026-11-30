package com.iwankurnia.gallery.feature.organise.hidden

import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.iwankurnia.gallery.feature.photo.FollowVideoSound
import com.iwankurnia.gallery.feature.organise.vault.FilesItem
import com.iwankurnia.gallery.feature.organise.vault.FilesVaultClient
import kotlinx.coroutines.flow.first
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Plays a hidden video straight from Files' seekable descriptor; Files decrypts on demand and
 * nothing decrypted touches the disk.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun VaultVideoPlayer(client: FilesVaultClient, item: FilesItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(item.id) {
        ExoPlayer.Builder(context).build().apply {
            val factory = DataSource.Factory { FilesVaultDataSource(client, item) }
            setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(androidx.media3.common.MediaItem.fromUri(Uri.parse("vault://${item.id}"))))
            prepare()
            playWhenReady = true
        }
    }
    // Muted by default like the library's videos; audio focus only once unmuted.
    FollowVideoSound(player)
    val released = remember(player) { AtomicBoolean(false) }
    fun release() { if (released.compareAndSet(false, true)) player.release() }
    DisposableEffect(player) { onDispose { release() } }
    // The screen only swaps to the lock once it draws again; stop the sound the moment it locks.
    LaunchedEffect(player) {
        client.unlocked.first { !it }
        release()
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE && !released.get()) player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // The seek bar stays up (no auto-hide, taps don't hide it), as in the main viewer's full view.
    AndroidView(
        factory = {
            PlayerView(it).apply {
                this.player = player
                useController = true
                controllerShowTimeoutMs = 0
                controllerHideOnTouch = false
                showController()
            }
        },
        modifier = modifier,
    )
}

/** Positional reads (pread) on the descriptor Files hands out for one item. */
@OptIn(UnstableApi::class)
private class FilesVaultDataSource(private val client: FilesVaultClient, private val item: FilesItem) : DataSource {
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L

    override fun addTransferListener(transferListener: TransferListener) {}

    override fun open(dataSpec: DataSpec): Long {
        val d = client.openItem(item.id) ?: throw IOException("The vault is locked")
        pfd = d
        uri = dataSpec.uri
        val size = d.statSize.takeIf { it >= 0 } ?: item.size
        position = dataSpec.position
        if (position > size) throw EOFException()
        val left = size - position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) minOf(dataSpec.length, left) else left
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val fd = pfd?.fileDescriptor ?: return C.RESULT_END_OF_INPUT
        val n = try {
            Os.pread(fd, buffer, offset, minOf(length.toLong(), remaining).toInt(), position)
        } catch (e: android.system.ErrnoException) {
            // EACCES once the vault locks.
            throw IOException("Couldn't read the video", e)
        }
        if (n <= 0) return C.RESULT_END_OF_INPUT
        position += n
        remaining -= n
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        runCatching { pfd?.close() }
        pfd = null
        uri = null
    }
}
