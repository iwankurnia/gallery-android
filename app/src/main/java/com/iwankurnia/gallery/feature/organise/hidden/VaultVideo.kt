package com.iwankurnia.gallery.feature.organise.hidden

import android.net.Uri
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
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.iwankurnia.gallery.feature.organise.vault.EncryptedVault
import com.iwankurnia.gallery.feature.organise.vault.VaultEntry
import com.iwankurnia.gallery.feature.organise.vault.VaultRandomReader
import kotlinx.coroutines.flow.first
import java.io.EOFException
import java.util.concurrent.atomic.AtomicBoolean

/** Plays a hidden video straight from its encrypted file; nothing decrypted is written to disk. */
@OptIn(UnstableApi::class)
@Composable
internal fun VaultVideoPlayer(vault: EncryptedVault, entry: VaultEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(entry.id) {
        ExoPlayer.Builder(context).build().apply {
            // Takes audio focus: pauses for a call or another player, like the library's videos.
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            val factory = DataSource.Factory { VaultDataSource(vault, entry) }
            setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(androidx.media3.common.MediaItem.fromUri(Uri.parse("vault://${entry.id}"))))
            prepare()
            playWhenReady = true
        }
    }
    val released = remember(player) { AtomicBoolean(false) }
    fun release() { if (released.compareAndSet(false, true)) player.release() }
    DisposableEffect(player) { onDispose { release() } }
    // The screen only swaps to the lock once it draws again; stop the sound the moment it locks.
    LaunchedEffect(player) {
        vault.unlocked.first { !it }
        release()
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE && !released.get()) player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(factory = { PlayerView(it).apply { this.player = player; useController = true } }, modifier = modifier)
}

@OptIn(UnstableApi::class)
private class VaultDataSource(private val vault: EncryptedVault, private val entry: VaultEntry) : DataSource {
    private var reader: VaultRandomReader? = null
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L

    override fun addTransferListener(transferListener: TransferListener) {}

    override fun open(dataSpec: DataSpec): Long {
        val r = vault.openReader(entry)
        reader = r
        uri = dataSpec.uri
        position = dataSpec.position
        if (position > r.size) throw EOFException()
        val left = r.size - position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) minOf(dataSpec.length, left) else left
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val n = reader?.readAt(position, buffer, offset, minOf(length.toLong(), remaining).toInt()) ?: -1
        if (n <= 0) return C.RESULT_END_OF_INPUT
        position += n
        remaining -= n
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        reader?.close()
        reader = null
        uri = null
    }
}
