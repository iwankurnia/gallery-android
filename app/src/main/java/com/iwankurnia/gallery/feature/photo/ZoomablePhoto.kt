package com.iwankurnia.gallery.feature.photo

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/** Zoom beyond which the viewer loads the sharper, bigger decode of a photo. */
private const val HI_RES_AT = 1.3f

/** Scale and pan of one photo. The offset is measured from the centre, as graphicsLayer applies it. */
@Stable
internal class ZoomState(private val scope: CoroutineScope) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var container by mutableStateOf(IntSize.Zero)
    /** The photo's own size (after EXIF rotation), once known. */
    var content by mutableStateOf(Size.Unspecified)

    val zoomed: Boolean get() = scale > 1.01f
    private var job: Job? = null

    private fun fitted(): Pair<Float, Float> {
        val c = content
        val w = container.width.toFloat()
        val h = container.height.toFloat()
        return if (c == Size.Unspecified) w to h else ZoomMath.fit(w, h, c.width, c.height)
    }

    private fun clamped(o: Offset, s: Float): Offset {
        val (fw, fh) = fitted()
        val (x, y) = ZoomMath.clamp(o.x, o.y, s, container.width.toFloat(), container.height.toFloat(), fw, fh)
        return Offset(x, y)
    }

    fun stop() { job?.cancel(); job = null }

    fun reset() { stop(); scale = 1f; offset = Offset.Zero }

    fun transform(zoom: Float, pan: Offset, centroid: Offset) {
        val newScale = (scale * zoom).coerceIn(0.8f, ZoomMath.MAX_SCALE)
        val (x, y) = ZoomMath.zoomAbout(
            scale, offset.x, offset.y, newScale, centroid.x, centroid.y,
            container.width / 2f, container.height / 2f, pan.x, pan.y,
        )
        scale = newScale
        offset = if (newScale >= 1f) clamped(Offset(x, y), newScale) else Offset(x, y)
    }

    private fun animateTo(targetScale: Float, targetOffset: Offset) {
        stop()
        val s0 = scale
        val o0 = offset
        job = scope.launch {
            animate(0f, 1f, animationSpec = spring(stiffness = 500f)) { t, _ ->
                scale = s0 + (targetScale - s0) * t
                offset = o0 + (targetOffset - o0) * t
            }
        }
    }

    /** After the fingers lift: back to at least 1x and inside the edges, gliding on with [velocity]. */
    fun settle(velocity: Velocity) {
        if (scale < 1f) { animateTo(1f, Offset.Zero); return }
        val inside = clamped(offset, scale)
        if (inside != offset) { animateTo(scale, inside); return }
        if (!zoomed || (velocity.x == 0f && velocity.y == 0f)) return
        stop()
        job = scope.launch {
            coroutineScope {
                launch {
                    animateDecay(offset.x, velocity.x, FloatExponentialDecaySpec()) { v, _ -> offset = clamped(Offset(v, offset.y), scale) }
                }
                launch {
                    animateDecay(offset.y, velocity.y, FloatExponentialDecaySpec()) { v, _ -> offset = clamped(Offset(offset.x, v), scale) }
                }
            }
        }
    }

    fun doubleTap(at: Offset) {
        if (zoomed) { animateTo(1f, Offset.Zero); return }
        val target = ZoomMath.DOUBLE_TAP_SCALE
        val (x, y) = ZoomMath.zoomAbout(1f, 0f, 0f, target, at.x, at.y, container.width / 2f, container.height / 2f)
        animateTo(target, clamped(Offset(x, y), target))
    }
}

/**
 * One photo with pinch zoom, double-tap zoom and pan. Single-finger drags pass through to the pager
 * and the swipe-down/up handler while the photo is at 1x; once zoomed, this consumes them.
 */
@Composable
internal fun ZoomablePhoto(
    item: MediaItem,
    isCurrent: Boolean,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onMultiTouch: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val state = remember(item.id) { ZoomState(scope) }
    val zoomed by remember(state) { derivedStateOf { state.zoomed } }
    LaunchedEffect(isCurrent) { if (!isCurrent) state.reset() }
    LaunchedEffect(isCurrent, zoomed) { if (isCurrent) onZoomChanged(zoomed) }

    // Swiping decodes each photo at screen size only: a quarter of the pixels of the old 2x decode,
    // so pages turn without waiting and memory stays calm. Zooming in past HI_RES_AT swaps in a
    // decode at up to twice the screen size (capped), over the screen-size one, so it sharpens in place.
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val screenW = with(density) { config.screenWidthDp * density.density }.roundToInt().coerceAtLeast(512)
    val screenH = with(density) { config.screenHeightDp * density.density }.roundToInt().coerceAtLeast(512)
    val hiRes by remember(state) { derivedStateOf { state.scale > HI_RES_AT } }
    // Once sharp, stay sharp for this photo (zooming out and in again shouldn't blur it).
    var wantHiRes by remember(item.id) { mutableStateOf(false) }
    if (hiRes) wantHiRes = true
    val screenKey = "screen-${item.id}-${item.dateTaken}-$screenW"
    val request = remember(item.id, item.dateTaken, screenW, screenH, wantHiRes) {
        val b = ImageRequest.Builder(context).data(item.uri).precision(Precision.INEXACT)
        if (wantHiRes) {
            val maxW = min(screenW * 2, 4096)
            val maxH = min(screenH * 2, 4096)
            b.size(maxW, maxH)
                .memoryCacheKey("full-${item.id}-${item.dateTaken}-$maxW")
                .placeholderMemoryCacheKey(screenKey)
                .crossfade(false)
        } else {
            b.size(screenW, screenH)
                .memoryCacheKey(screenKey)
                .placeholderMemoryCacheKey("thumb-${item.id}-384-${item.dateTaken}")
        }
        b.build()
    }

    AsyncImage(
        model = request,
        contentDescription = item.displayName,
        contentScale = ContentScale.Fit,
        onSuccess = { s -> state.content = s.painter.intrinsicSize },
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { state.container = it }
            .pointerInput(state) {
                detectTapGestures(onTap = { onTap() }, onDoubleTap = { state.doubleTap(it) })
            }
            .pointerInput(state) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    state.stop()
                    val tracker = VelocityTracker()
                    var moved = false
                    var pinched = false
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2 && !pinched) {
                            // From the second finger until every finger is up the gesture is a
                            // zoom: the pager (next/previous photo) must not get any of it.
                            pinched = true
                            onMultiTouch(true)
                        }
                        // After a pinch, the finger left on the glass (often flicking as the other
                        // lifts) stays with the zoom too, so a zoom-out at fit never turns the page.
                        if (pressed >= 2 || state.zoomed || pinched) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid != Offset.Unspecified && (zoom != 1f || pan != Offset.Zero)) {
                                state.transform(zoom, pan, centroid)
                                moved = true
                            }
                            if (pressed == 1) event.changes.firstOrNull { it.pressed }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (pinched) onMultiTouch(false)
                    if (moved) state.settle(if (pinched) Velocity.Zero else tracker.calculateVelocity())
                }
            }
            .graphicsLayer {
                scaleX = state.scale
                scaleY = state.scale
                translationX = state.offset.x
                translationY = state.offset.y
            },
    )
}
