package com.iwankurnia.gallery.feature.browse

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max

/*
 * Pinch to change how many columns a grid shows, live: the grid itself never scales. While two
 * fingers move, the column count steps each time the pinch passes a threshold (counted from where
 * it began), and the photo that was under the fingers is kept under them.
 *
 * Levels are indexed biggest tiles first (lists: 2, 3, 4, 5 columns). Spreading the fingers
 * (scale > 1) moves towards bigger tiles (lower index); pinching (scale < 1) towards more tiles.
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

/** Live thresholds: nothing moves until a step, so steps come sooner than a release-time pinch's. */
const val LIVE_PINCH_THRESHOLD = 1.15f
const val LIVE_PINCH_STEP = 1.4f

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

/**
 * Two-finger pinch detection that leaves one-finger gestures (scroll, tap, long-press, the
 * fast-scroll handle) alone. Watches the Initial pass and consumes only while two fingers are
 * down, and the leftover finger after a pinch until it lifts (so it doesn't jerk the scroll).
 */
@Composable
internal fun Modifier.pinchGestures(onStart: (Offset) -> Unit, onScale: (scale: Float, focal: Offset) -> Unit, onEnd: (Float) -> Unit): Modifier {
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
                        scale(current, (a + b) / 2f)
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

/**
 * Live pinch for a grid of [columns] (one of [levels]): steps the column count while the fingers
 * move. [onStart] gets the first midpoint (to note what's under the fingers); [onColumns] the new
 * count and the fingers' midpoint now (to keep that photo under them).
 */
@Composable
internal fun Modifier.pinchColumns(levels: List<Int>, columns: Int, onStart: (Offset) -> Unit, onColumns: (Int, Offset) -> Unit): Modifier {
    val cols by rememberUpdatedState(columns)
    val lv by rememberUpdatedState(levels)
    val startLevel = remember { intArrayOf(0) }
    return pinchGestures(
        onStart = { focal ->
            startLevel[0] = columnLevel(cols, lv)
            onStart(focal)
        },
        onScale = { scale, focal ->
            val target = lv[pinchStep(startLevel[0], scale, lv.size, LIVE_PINCH_THRESHOLD, LIVE_PINCH_STEP)]
            if (target != cols) onColumns(target, focal)
        },
        onEnd = {},
    )
}
