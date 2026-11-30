package com.iwankurnia.gallery.feature.photo

import android.view.TextureView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.formatDuration
import kotlinx.coroutines.delay
import androidx.media3.common.MediaItem as PlayerItem

private fun MediaItem.aspect(): Float {
    if (width <= 0 || height <= 0) return 16f / 9f
    val rotated = orientation == 90 || orientation == 270
    return if (rotated) height.toFloat() / width else width.toFloat() / height
}

/**
 * One video page. Plays only while [active] (the settled page); otherwise shows its first frame.
 * The player lives exactly as long as the page is active and is handed up through [onPlayer] so the
 * viewer's chrome can draw the play/pause button and scrubber.
 */
@Composable
internal fun VideoPage(
    item: MediaItem,
    active: Boolean,
    onTap: () -> Unit,
    onPlayer: (id: Long, player: ExoPlayer?) -> Unit,
) {
    val context = LocalContext.current
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) },
        contentAlignment = Alignment.Center,
    ) {
        var firstFrame by remember(item.id, active) { mutableStateOf(false) }
        if (active) {
            val player = remember(item.id) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(PlayerItem.fromUri(item.uri))
                    prepare()
                    playWhenReady = true
                }
            }
            FollowVideoSound(player)
            var ratio by remember(item.id) { mutableFloatStateOf(item.aspect()) }
            DisposableEffect(player) {
                val listener = object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                        }
                    }
                    override fun onRenderedFirstFrame() { firstFrame = true }
                }
                player.addListener(listener)
                onPlayer(item.id, player)
                onDispose {
                    player.removeListener(listener)
                    onPlayer(item.id, null)
                    player.release()
                }
            }
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            DisposableEffect(lifecycle, player) {
                val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) player.pause() }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
            AndroidView(
                factory = { TextureView(it) },
                update = { player.setVideoTextureView(it) },
                onRelease = { player.clearVideoTextureView(it) },
                // Largest size of this shape that fits the screen (letterboxed like photos).
                modifier = Modifier.aspectRatio(ratio),
            )
        }
        if (!firstFrame) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(item.uri)
                    .placeholderMemoryCacheKey("thumb-${item.id}-384-${item.dateTaken}").build(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Play/pause and a scrubber for the active video, drawn by the viewer's bottom chrome. */
@Composable
internal fun VideoControls(player: ExoPlayer, fallbackDurationMs: Long, colours: ViewerColours, modifier: Modifier = Modifier) {
    var playing by remember(player) { mutableStateOf(player.isPlaying || player.playWhenReady) }
    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(fallbackDurationMs) }
    var scrubbing by remember(player) { mutableStateOf<Float?>(null) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING) }
            override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) playing = false }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            player.duration.takeIf { it > 0 && it != C.TIME_UNSET }?.let { duration = it }
            delay(200)
        }
    }
    val fraction = scrubbing ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Surface(shape = CircleShape, color = colours.pill, contentColor = colours.onPill, modifier = modifier.widthIn(max = 520.dp)) {
        Row(
            Modifier.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircleButton(
                icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                onClick = {
                    if (playing) player.pause() else {
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                        player.play()
                    }
                    playing = !playing
                },
                container = colours.accent,
                content = colours.onAccent,
                size = 44.dp,
            )
            Text(formatDuration((fraction * duration).toLong()), style = MaterialTheme.typography.labelMedium)
            Slider(
                value = fraction,
                onValueChange = { scrubbing = it; player.seekTo((it * duration).toLong()) },
                onValueChangeFinished = { scrubbing = null },
                colors = SliderDefaults.colors(
                    thumbColor = colours.onPill,
                    activeTrackColor = colours.onPill,
                    inactiveTrackColor = colours.onPill.copy(alpha = 0.3f),
                ),
                modifier = Modifier.weight(1f),
            )
            Text(formatDuration(duration), style = MaterialTheme.typography.labelMedium)
            MuteButton(colours.onPill.copy(alpha = 0.12f), colours.onPill)
        }
    }
}

/**
 * Sound for every video in the app: muted by default each time the app starts; the mute button in
 * the viewer (and Hidden) flips it for all videos until the app is closed.
 */
internal object VideoSound {
    var muted by mutableStateOf(true)
}

private val MOVIE_AUDIO: AudioAttributes =
    AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

/**
 * Keeps [player] in step with [VideoSound]: silent and without audio focus while muted (so music
 * in another app keeps playing), with focus and full volume once unmuted.
 */
@Composable
internal fun FollowVideoSound(player: ExoPlayer) {
    LaunchedEffect(player) {
        snapshotFlow { VideoSound.muted }.collect { muted ->
            player.setAudioAttributes(MOVIE_AUDIO, !muted)
            player.volume = if (muted) 0f else 1f
        }
    }
}

/** The round mute button for a video's controls. */
@Composable
internal fun MuteButton(container: Color, content: Color, size: Dp = 44.dp) {
    val muted = VideoSound.muted
    CircleButton(
        icon = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
        contentDescription = if (muted) "Unmute" else "Mute",
        onClick = { VideoSound.muted = !muted },
        container = container,
        content = content,
        size = size,
    )
}
