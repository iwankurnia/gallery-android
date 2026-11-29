@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iwankurnia.gallery.feature.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val MIN_TRIM_MS = 500L

fun EditorController.durationMs(player: ExoPlayer?): Long =
    item.durationMs.takeIf { it > 0 } ?: player?.duration?.takeIf { it > 0 && it != C.TIME_UNSET } ?: 1L

@Composable
fun rememberEditorPlayer(item: MediaItem): ExoPlayer? {
    if (!item.isVideo) return null
    val context = LocalContext.current
    val player = remember(item.id) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(item.uri))
            repeatMode = Player.REPEAT_MODE_OFF
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return player
}

/** The video in the middle of the editor, playing only inside the trim, at the chosen speed. */
@Composable
fun VideoPreview(c: EditorController, player: ExoPlayer, modifier: Modifier = Modifier) {
    var playing by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    val edit by rememberUpdatedState(c.state.video)
    LaunchedEffect(edit.speed) { player.setPlaybackSpeed(edit.speed) }
    LaunchedEffect(edit.muted) { player.volume = if (edit.muted) 0f else 1f }
    LaunchedEffect(player) {
        while (true) {
            val duration = c.durationMs(player)
            val start = edit.trimStartMs
            val end = edit.endMs(duration)
            val pos = player.currentPosition
            if (player.isPlaying) {
                if (pos >= end) { player.pause(); player.seekTo(start) } else if (pos < start - 100) player.seekTo(start)
            }
            c.positionMs = pos.toFloat()
            delay(40)
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setKeepContentOnPlayerReset(true)
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize().padding(12.dp).clip(RoundedCornerShape(16.dp)),
        )
        IconButton(
            onClick = {
                if (playing) player.pause() else {
                    val end = edit.endMs(c.durationMs(player))
                    if (player.currentPosition >= end - 50 || player.currentPosition < edit.trimStartMs) player.seekTo(edit.trimStartMs)
                    player.play()
                }
            },
            modifier = Modifier.size(64.dp),
            colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White),
        ) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (playing) "Pause" else "Play", modifier = Modifier.size(34.dp))
        }
    }
}

/** Evenly spaced small frames for the trim strip. */
private fun loadFrames(context: Context, uri: Uri, durationMs: Long, count: Int): List<Bitmap> {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        (0 until count).mapNotNull { i ->
            val t = durationMs * (2 * i + 1) / (2 * count)
            runCatching { r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 200, 200) }.getOrNull()
        }
    } catch (e: Exception) {
        emptyList()
    } finally {
        runCatching { r.release() }
    }
}

private enum class TrimDrag { START, END, SEEK }

@Composable
fun VideoPanel(c: EditorController, player: ExoPlayer, onSaveFrame: () -> Unit) {
    val context = LocalContext.current
    val duration = c.durationMs(player)
    val frames by produceState<List<Bitmap>>(emptyList(), c.item.id) {
        value = withContext(Dispatchers.IO) { loadFrames(context, c.item.uri, c.item.durationMs.coerceAtLeast(1L), 8) }
    }
    val v = c.state.video
    val end = v.endMs(duration)
    val latest by rememberUpdatedState(c.state)
    val density = LocalDensity.current
    val touch = with(density) { 28.dp.toPx() }
    val primary = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    frames.forEach { f ->
                        Image(f.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight())
                    }
                }
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(duration) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                val w = size.width.toFloat()
                                val st = latest.video
                                val sx = st.trimStartMs.toFloat() / duration * w
                                val ex = st.endMs(duration).toFloat() / duration * w
                                val x = down.position.x
                                val mode = when {
                                    abs(x - sx) < touch && abs(x - sx) <= abs(x - ex) -> TrimDrag.START
                                    abs(x - ex) < touch -> TrimDrag.END
                                    else -> TrimDrag.SEEK
                                }
                                down.consume()
                                fun msAt(px: Float) = (px / w * duration).toLong().coerceIn(0L, duration)
                                if (mode == TrimDrag.SEEK) {
                                    player.pause()
                                    player.seekTo(msAt(x).coerceIn(st.trimStartMs, st.endMs(duration)))
                                } else c.begin()
                                horizontalDrag(down.id) { change ->
                                    change.consume()
                                    val ms = msAt(change.position.x)
                                    val cur = latest.video
                                    when (mode) {
                                        TrimDrag.START -> {
                                            val s = min(ms, cur.endMs(duration) - MIN_TRIM_MS).coerceAtLeast(0L)
                                            c.live(latest.copy(video = cur.copy(trimStartMs = s)))
                                            player.seekTo(s)
                                        }
                                        TrimDrag.END -> {
                                            val e = max(ms, cur.trimStartMs + MIN_TRIM_MS).coerceAtMost(duration)
                                            c.live(latest.copy(video = cur.copy(trimEndMs = if (e >= duration) -1L else e)))
                                            player.seekTo(e)
                                        }
                                        TrimDrag.SEEK -> player.seekTo(ms.coerceIn(cur.trimStartMs, cur.endMs(duration)))
                                    }
                                }
                                if (mode != TrimDrag.SEEK) c.end()
                            }
                        },
                ) {
                    val w = size.width
                    val sx = v.trimStartMs.toFloat() / duration * w
                    val ex = end.toFloat() / duration * w
                    val shade = Color.Black.copy(alpha = 0.6f)
                    drawRect(shade, Offset.Zero, Size(sx, size.height))
                    drawRect(shade, Offset(ex, 0f), Size(w - ex, size.height))
                    val side = 12.dp.toPx()
                    val edge = 3.dp.toPx()
                    drawRoundRect(primary, Offset(sx, 0f), Size(ex - sx, size.height), CornerRadius(12.dp.toPx()), style = DrawStroke(edge))
                    drawRoundRect(primary, Offset(sx, 0f), Size(side, size.height), CornerRadius(12.dp.toPx(), 12.dp.toPx()))
                    drawRoundRect(primary, Offset(ex - side, 0f), Size(side, size.height), CornerRadius(12.dp.toPx(), 12.dp.toPx()))
                    val grip = Color.Black.copy(alpha = 0.5f)
                    drawLine(grip, Offset(sx + side / 2, size.height * 0.35f), Offset(sx + side / 2, size.height * 0.65f), 2.dp.toPx())
                    drawLine(grip, Offset(ex - side / 2, size.height * 0.35f), Offset(ex - side / 2, size.height * 0.65f), 2.dp.toPx())
                    val px = (c.positionMs / duration * w).coerceIn(sx + side, ex - side)
                    drawRoundRect(Color.White, Offset(px - 1.5.dp.toPx(), -2f), Size(3.dp.toPx(), size.height + 4f), CornerRadius(2.dp.toPx()))
                }
            }
            Row {
                Text(formatDuration(v.trimStartMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(
                    "${formatDuration(((end - v.trimStartMs) / v.speed).toLong())} of ${formatDuration(duration)}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0.5f to "0.5×", 1f to "1×", 2f to "2×").forEach { (s, label) ->
                item { PillChip(label, v.speed == s, onClick = { c.apply(c.state.copy(video = v.copy(speed = s))) }) }
            }
            item {
                PillChip(
                    if (v.muted) "Muted" else "Mute",
                    v.muted,
                    onClick = { c.apply(c.state.copy(video = v.copy(muted = !v.muted))) },
                    icon = if (v.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                )
            }
            item { PillChip("Save frame as photo", false, onClick = onSaveFrame, icon = Icons.Rounded.AddPhotoAlternate) }
        }
    }
}

object VideoTools {
    /** Grabs the frame at [positionMs] at full size. Blocking. */
    fun frameAt(context: Context, uri: Uri, positionMs: Long): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            r.getFrameAtTime(positionMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    /**
     * Exports the trimmed, muted and/or re-timed video with Media3 Transformer into the cache,
     * then adds it to MediaStore next to the original. [onProgress] gets 0..100 on the main thread.
     */
    suspend fun export(context: Context, item: MediaItem, edit: VideoEdit, onProgress: (Int) -> Unit): Uri {
        val out = File(context.cacheDir, "export-${System.currentTimeMillis()}.mp4")
        try {
            withContext(Dispatchers.Main) { runTransformer(context, item, edit, out, onProgress) }
            return withContext(Dispatchers.IO) {
                val base = item.displayName.substringBeforeLast('.', item.displayName).ifEmpty { "Video" }
                EditSaver.insertNextTo(context, item, out, "video/mp4", "${base}_edited.mp4", item.dateTaken, video = true)
                    ?: error("Android did not accept the new video.")
            }
        } finally {
            out.delete()
        }
    }

    private suspend fun runTransformer(context: Context, item: MediaItem, edit: VideoEdit, out: File, onProgress: (Int) -> Unit) =
        suspendCancellableCoroutine { cont ->
            val duration = item.durationMs
            val clipping = androidx.media3.common.MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(edit.trimStartMs.coerceAtLeast(0L))
                .apply { if (edit.trimEndMs > 0 && (duration <= 0 || edit.trimEndMs < duration)) setEndPositionMs(edit.trimEndMs) }
                .build()
            val mediaItem = androidx.media3.common.MediaItem.Builder().setUri(item.uri).setClippingConfiguration(clipping).build()
            val audio = ArrayList<AudioProcessor>()
            val video = ArrayList<Effect>()
            if (edit.speed != 1f) {
                val speed = edit.speed
                val pair = Effects.createExperimentalSpeedChangingEffect(object : SpeedProvider {
                    override fun getSpeed(timeUs: Long): Float = speed
                    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                })
                if (!edit.muted) audio += pair.first
                video += pair.second
            }
            val edited = EditedMediaItem.Builder(mediaItem)
                .setRemoveAudio(edit.muted)
                .setEffects(Effects(audio, video))
                .build()
            val handler = Handler(Looper.getMainLooper())
            val transformer = Transformer.Builder(context)
                .setLooper(Looper.getMainLooper())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }
                })
                .build()
            val holder = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (!cont.isActive) return
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                    handler.postDelayed(this, 200)
                }
            }
            cont.invokeOnCancellation { handler.post { runCatching { transformer.cancel() } } }
            try {
                transformer.start(edited, out.absolutePath)
                handler.post(poll)
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
}
