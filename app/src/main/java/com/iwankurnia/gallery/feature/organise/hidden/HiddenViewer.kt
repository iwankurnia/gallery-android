package com.iwankurnia.gallery.feature.organise.hidden

import kotlin.math.abs
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import com.iwankurnia.gallery.feature.photo.VideoSound
import com.iwankurnia.gallery.feature.photo.noSystemBackGesture
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iwankurnia.gallery.core.ui.FloatingPill
import com.iwankurnia.gallery.feature.organise.vault.FilesVaultClient
import com.iwankurnia.gallery.feature.organise.vault.FilesItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Hidden-only viewer, drawn inside the Hidden screen (no route, so nothing outside the vault can
 * open it): pager, pinch and double-tap zoom, videos play from the encrypted file.
 */
@Composable
internal fun HiddenViewer(
    vault: FilesVaultClient,
    entries: List<FilesItem>,
    startId: String,
    onClose: () -> Unit,
    onShare: (FilesItem) -> Unit,
    onUnhide: (FilesItem) -> Unit,
    onDelete: (FilesItem) -> Unit,
) {
    BackHandler(onBack = onClose)
    LaunchedEffect(entries.isEmpty()) { if (entries.isEmpty()) onClose() }
    if (entries.isEmpty()) return
    val pager = rememberPagerState(initialPage = entries.indexOfFirst { it.id == startId }.coerceAtLeast(0)) { entries.size }
    var chrome by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf<String?>(null) }
    val current = entries.getOrNull(pager.currentPage) ?: entries.last()
    LaunchedEffect(pager.currentPage) { playing = null }

    // Swipe down to close, like the main viewer: the photo follows the finger and shrinks, the
    // black fades; past 15% of the height (or a quick flick) it closes, otherwise it springs back.
    val scope = rememberCoroutineScope()
    var dragY by remember { mutableFloatStateOf(0f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    val progress = (dragY / (heightPx * 0.5f)).coerceIn(0f, 1f)
    fun endDrag(velocityY: Float) {
        if (dragY > heightPx * 0.15f || (velocityY > 1800f && dragY > heightPx * 0.03f)) onClose()
        else scope.launch { animate(dragY, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { v, _ -> dragY = v } }
    }

    Box(Modifier.fillMaxSize().noSystemBackGesture().onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }.background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 1f - 0.9f * progress))) {
        HorizontalPager(
            state = pager,
            key = { entries[it].id },
            beyondViewportPageCount = 1,
            userScrollEnabled = dragY == 0f,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationY = dragY
                val s = 1f - 0.25f * progress
                scaleX = s; scaleY = s
            },
        ) { page ->
            val entry = entries[page]
            if (entry.isVideo && playing == entry.id) {
                // The player view takes every touch, so swipe down is caught before it gets them.
                Box(Modifier.fillMaxSize().swipeDownFirst(entry.id, onDrag = { dy -> dragY = (dragY + dy).coerceAtLeast(0f) }, onEnd = ::endDrag)) {
                    VaultVideoPlayer(vault, entry, Modifier.fillMaxSize())
                }
            } else {
                ZoomablePage(
                    vault, entry,
                    onTap = { chrome = !chrome },
                    onPlay = { playing = entry.id },
                    onDismissDrag = { dy -> dragY = (dragY + dy).coerceAtLeast(0f) },
                    onDismissEnd = ::endDrag,
                )
            }
        }

        AnimatedVisibility(chrome && dragY == 0f, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp).background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)))))

                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ShadeButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to Hidden", onClose)
                    // Date in a pill of its own, so it reads over any photo (as in the main viewer).
                    Box(Modifier.weight(1f)) {
                        Column(
                            Modifier.heightIn(min = 48.dp).background(shade(), RoundedCornerShape(percent = 50)).padding(horizontal = 18.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(formatWhen(current.shownDate), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text("Hidden · encrypted by Files on this phone", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Box {
                        ShadeButton(Icons.Rounded.MoreVert, "More options") { menu = true }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Unhide, back to the library") },
                                leadingIcon = { Icon(Icons.Outlined.LockOpen, null) },
                                onClick = { menu = false; onUnhide(current) },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete for good", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; onDelete(current) },
                            )
                        }
                    }
                }

                FloatingPill(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp)) {
                    if (current.isVideo && playing == current.id) {
                        val muted = VideoSound.muted
                        PillIcon(
                            if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            if (muted) "Unmute" else "Mute",
                        ) { VideoSound.muted = !muted }
                    }
                    PillIcon(Icons.Rounded.IosShare, "Share") { onShare(current) }
                    PillIcon(Icons.Outlined.LockOpen, "Unhide") { onUnhide(current) }
                    PillIcon(Icons.Rounded.DeleteForever, "Delete for good", tint = MaterialTheme.colorScheme.error) { onDelete(current) }
                }
            }
        }
    }
}

@Composable
private fun ZoomablePage(
    vault: FilesVaultClient,
    entry: FilesItem,
    onTap: () -> Unit,
    onPlay: () -> Unit,
    onDismissDrag: (Float) -> Unit,
    onDismissEnd: (velocityY: Float) -> Unit,
) {
    val bitmap by produceState<Bitmap?>(vault.cachedThumbnail(entry), entry.id) {
        val full = if (entry.isVideo) vault.thumbnail(entry, 1080) else vault.fullImage(entry)
        if (full != null) value = full
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(entry.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tap ->
                        if (scale > 1f) { scale = 1f; offset = Offset.Zero } else {
                            scale = 2.5f
                            val centre = Offset(size.width / 2f, size.height / 2f)
                            offset = clampOffset((centre - tap) * 1.5f, scale, size.width.toFloat(), size.height.toFloat())
                        }
                    },
                )
            }
            .pointerInput(entry.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val velocity = VelocityTracker()
                    var dismissing = false
                    var travel = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // One finger, not zoomed, mostly downward: swipe down to close.
                        if (!dismissing && fingers == 1 && scale <= 1f) {
                            event.changes.firstOrNull { it.id == down.id }?.let { c ->
                                travel += c.position - c.previousPosition
                                if (travel.y > viewConfiguration.touchSlop && travel.y > abs(travel.x) * 1.5f) dismissing = true
                            }
                        }
                        if (dismissing) {
                            val c = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                            velocity.addPosition(c.uptimeMillis, c.position)
                            onDismissDrag(c.position.y - c.previousPosition.y)
                            event.changes.forEach { it.consume() }
                            if (!c.pressed) onDismissEnd(velocity.calculateVelocity().y)
                            continue
                        }
                        if (fingers >= 2 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                            offset = if (scale <= 1f) Offset.Zero
                            else clampOffset(offset + event.calculatePan(), scale, size.width.toFloat(), size.height.toFloat())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = entry.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offset.x; translationY = offset.y
                },
            )
        }
        if (entry.isVideo) {
            IconButton(
                onClick = onPlay,
                modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Icon(Icons.Rounded.PlayArrow, "Play", Modifier.size(40.dp)) }
        }
    }
}

private fun clampOffset(o: Offset, scale: Float, w: Float, h: Float): Offset {
    val maxX = w * (scale - 1f) / 2f
    val maxY = h * (scale - 1f) / 2f
    return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
}

/** Round button on a soft shade, readable over any photo. */
@Composable
private fun ShadeButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = shade(), contentColor = MaterialTheme.colorScheme.onSurface),
    ) { Icon(icon, description) }
}

/** Behind the round buttons and the title pill: the main viewer's tone, firm enough over busy photos. */
@Composable
private fun shade(): Color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)

@Composable
private fun PillIcon(icon: ImageVector, description: String, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) { Icon(icon, description, tint = tint) }
}

private fun formatWhen(millis: Long): String =
    if (millis <= 0) "Hidden" else SimpleDateFormat("d MMM yyyy, HH:mm", Locale.UK).format(Date(millis))

/**
 * Swipe down to close over a view that would otherwise swallow the touch (the video player):
 * watches in the Initial pass, and once a one-finger drag is clearly downward takes it over, so
 * the player gets a cancel instead. Taps and sideways drags still reach the player.
 */
private fun Modifier.swipeDownFirst(key: Any, onDrag: (Float) -> Unit, onEnd: (velocityY: Float) -> Unit): Modifier =
    pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val velocity = VelocityTracker()
            var dismissing = false
            var travel = Offset.Zero
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val c = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!dismissing && event.changes.count { it.pressed } == 1) {
                    travel += c.position - c.previousPosition
                    if (travel.y > viewConfiguration.touchSlop && travel.y > abs(travel.x) * 1.5f) dismissing = true
                }
                if (dismissing) {
                    velocity.addPosition(c.uptimeMillis, c.position)
                    onDrag(c.position.y - c.previousPosition.y)
                    event.changes.forEach { it.consume() }
                    if (!c.pressed) onEnd(velocity.calculateVelocity().y)
                }
                if (event.changes.none { it.pressed }) break
            }
        }
    }
