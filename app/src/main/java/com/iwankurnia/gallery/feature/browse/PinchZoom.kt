package com.iwankurnia.gallery.feature.browse

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max

/*
 * Pinch to change zoom level, continuous like the big photo apps: while two fingers move, the
 * grid scales around them; on release it settles on the nearest level with a spring and the photo
 * that was under the fingers stays in view.
 *
 * Levels are indexed biggest tiles first (Library: Years 0, Months 1, Days 2, All 3; lists: 3, 4,
 * 5 columns). Spreading the fingers (scale > 1) moves towards bigger tiles (lower index);
 * pinching (scale < 1) moves towards smaller tiles and more of them (higher index).
 */

/** Scale needed before a pinch changes level at all. */
const val PINCH_THRESHOLD = 1.2f

/** Extra scale for each further level in one long gesture. */
const val PINCH_STEP_SCALE = 1.8f

/** The level a pinch with cumulative [scale] lands on, starting from [current] of [count] levels. */
fun pinchStep(current: Int, scale: Float, count: Int, threshold: Float = PINCH_THRESHOLD, stepScale: Float = PINCH_STEP_SCALE): Int {
    if (count <= 0) return 0
    if (scale.isNaN() || scale <= 0f) return current.coerceIn(0, count - 1)
    val steps = when {
        scale >= threshold -> -(1 + floor(ln(scale / threshold) / ln(stepScale)).toInt())
        scale <= 1f / threshold -> 1 + floor(ln((1f / scale) / threshold) / ln(stepScale)).toInt()
        else -> 0
    }
    return (current + steps).coerceIn(0, count - 1)
}

/**
 * How big the grid is drawn while pinching: follows the fingers, but rubber-bands (a quarter of the
 * movement) when there is no further level that way, and never below half or above double.
 */
fun pinchVisualScale(current: Int, count: Int, scale: Float): Float {
    if (scale.isNaN() || scale <= 0f) return 1f
    val atBiggest = current <= 0
    val atSmallest = current >= count - 1
    val s = when {
        scale > 1f && atBiggest -> 1f + (scale - 1f) * 0.25f
        scale < 1f && atSmallest -> 1f - (1f - scale) * 0.25f
        else -> scale
    }
    return s.coerceIn(0.5f, 2f)
}

/**
 * Scale the new layout starts at so the hand-off looks continuous: tiles in the new layout are
 * oldColumns/newColumns times bigger, so start that much smaller (or bigger) and spring to 1.
 */
fun settleStartScale(visual: Float, oldColumns: Int, newColumns: Int): Float {
    if (oldColumns <= 0 || newColumns <= 0) return 1f
    return (visual * newColumns / oldColumns).coerceIn(0.5f, 1.6f)
}

/** Column counts a list or folder grid can be pinched between, biggest tiles first. */
val LIST_COLUMNS: List<Int> = listOf(2, 3, 4, 5)

const val DEFAULT_LIST_COLUMNS = 3

/** Index of [columns] in [levels], or of the nearest count when it isn't one of them. */
fun columnLevel(columns: Int, levels: List<Int> = LIST_COLUMNS): Int =
    levels.indexOf(columns).takeIf { it >= 0 } ?: levels.indices.minByOrNull { kotlin.math.abs(levels[it] - columns) } ?: 0

/** Which kind of list a source is, so each kind remembers its own column count. */
fun listKind(source: com.iwankurnia.gallery.core.model.MediaSource): String = when (source) {
    is com.iwankurnia.gallery.core.model.MediaSource.InAlbum -> "album"
    is com.iwankurnia.gallery.core.model.MediaSource.InBucket -> "folder"
    com.iwankurnia.gallery.core.model.MediaSource.Favourites -> "favourites"
    com.iwankurnia.gallery.core.model.MediaSource.Videos -> "videos"
    com.iwankurnia.gallery.core.model.MediaSource.Screenshots -> "screenshots"
    is com.iwankurnia.gallery.core.model.MediaSource.Search -> "search"
    is com.iwankurnia.gallery.core.model.MediaSource.Place -> "place"
    is com.iwankurnia.gallery.core.model.MediaSource.Ids -> "ids"
    com.iwankurnia.gallery.core.model.MediaSource.All -> "all"
}

/** Column counts chosen by pinching, per screen kind, for this app session (memory only). */
object SessionColumns {
    private val chosen = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun get(kind: String, default: Int = DEFAULT_LIST_COLUMNS): Int = chosen[kind] ?: default
    fun set(kind: String, columns: Int) { chosen[kind] = columns }
}

/** Live pinch state for one grid: drawn scale, focal origin, and whether fingers are down. */
internal class PinchState(private val scope: CoroutineScope) {
    var scale by mutableFloatStateOf(1f)
    var raw by mutableFloatStateOf(1f)
        private set
    var active by mutableStateOf(false)
        private set
    var origin by mutableStateOf(TransformOrigin.Center)
        private set
    /** Scale to start from once the new layout is on screen (null: nothing pending). */
    var pendingStart: Float? = null
    private var job: Job? = null

    fun begin(focal: Offset, size: IntSize) {
        job?.cancel()
        active = true
        raw = 1f
        if (size.width > 0 && size.height > 0) origin = TransformOrigin(focal.x / size.width, focal.y / size.height)
    }

    fun update(rawScale: Float, visual: Float) {
        raw = rawScale
        scale = visual
    }

    fun end() {
        active = false
        raw = 1f
    }

    /** Springs from [from] (default: where it is) back to 1. */
    fun settle(from: Float = scale) {
        job?.cancel()
        scale = from
        job = scope.launch {
            animate(from, 1f, animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)) { v, _ -> scale = v }
        }
    }

    /** Applies a pending hand-off scale, if any, and springs to 1. */
    fun settlePending() {
        val p = pendingStart ?: return
        pendingStart = null
        settle(p)
    }
}

@Composable
internal fun rememberPinchState(): PinchState {
    val scope = rememberCoroutineScope()
    return remember { PinchState(scope) }
}

/** Draws the content at the pinch's scale around the fingers. */
internal fun Modifier.pinchScale(state: PinchState): Modifier = graphicsLayer {
    scaleX = state.scale
    scaleY = state.scale
    transformOrigin = state.origin
}

/**
 * Two-finger pinch detection that leaves one-finger gestures (scroll, tap, long-press, the
 * fast-scroll handle) alone. Watches the Initial pass and consumes only while two fingers are
 * down, and the leftover finger after a pinch until it lifts (so it doesn't jerk the scroll).
 */
@Composable
internal fun Modifier.pinchGestures(onStart: (Offset) -> Unit, onScale: (Float) -> Unit, onEnd: (Float) -> Unit): Modifier {
    val start by rememberUpdatedState(onStart)
    val scale by rememberUpdatedState(onScale)
    val end by rememberUpdatedState(onEnd)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var started = false
            var finished = false
            var startDist = 1f
            var current = 1f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    if (started && !finished) end(current)
                    break
                }
                if (finished) {
                    event.changes.forEach { it.consume() }
                    continue
                }
                if (pressed.size >= 2) {
                    val a = pressed[0].position
                    val b = pressed[1].position
                    val d = (a - b).getDistance()
                    if (!started) {
                        started = true
                        startDist = max(d, 1f)
                        start((a + b) / 2f)
                    } else {
                        current = d / startDist
                        scale(current)
                    }
                    event.changes.forEach { it.consume() }
                } else if (started) {
                    finished = true
                    end(current)
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }
}
