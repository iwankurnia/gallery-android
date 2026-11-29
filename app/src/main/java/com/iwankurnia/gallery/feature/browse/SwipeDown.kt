package com.iwankurnia.gallery.feature.browse

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * Swipe down to close a list (MeeGo-style, like the photo viewer): only when the grid is already
 * at the very top, a further downward drag pulls the whole screen down with the finger; let go
 * past a quarter of the height, or flick down, and it closes; otherwise it springs back.
 */

/** Fraction of the screen height past which letting go closes the screen. */
const val SWIPE_CLOSE_FRACTION = 0.25f

/** Downward fling speed (dp per second) that closes the screen whatever the distance. */
const val SWIPE_CLOSE_FLING_DP = 1_400f

/** Whether releasing a pull of [pull] px on a [height] px screen at [velocityY] px/s closes it. */
fun swipeShouldClose(pull: Float, height: Float, velocityY: Float, flingThreshold: Float, fraction: Float = SWIPE_CLOSE_FRACTION): Boolean {
    if (pull <= 0f || height <= 0f) return false
    return pull >= height * fraction || velocityY >= flingThreshold
}

/** How the screen looks at a pull: it follows the finger, shrinks to 0.92, rounds to 32 dp, dims behind. */
data class SwipeVisuals(val translationY: Float, val scale: Float, val cornerDp: Float, val dim: Float)

fun swipeVisuals(pull: Float, height: Float): SwipeVisuals {
    if (pull <= 0f || height <= 0f) return SwipeVisuals(0f, 1f, 0f, 0f)
    val progress = (pull / height).coerceIn(0f, 1f)
    val shrink = (progress / 0.4f).coerceAtMost(1f)
    return SwipeVisuals(
        translationY = pull,
        scale = 1f - 0.08f * shrink,
        cornerDp = 32f * (progress / 0.12f).coerceAtMost(1f),
        dim = 0.5f * (progress / 0.5f).coerceAtMost(1f),
    )
}

/**
 * Wraps a screen whose scrolling grid is inside [content]. [atTop] says whether the grid is
 * scrolled to the very top; only drags that start there can pull the screen.
 */
@Composable
internal fun SwipeDownToClose(
    atTop: () -> Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val flingPx = with(density) { SWIPE_CLOSE_FLING_DP.dp.toPx() }
    val close by rememberUpdatedState(onClose)
    val top by rememberUpdatedState(atTop)
    var pull by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(0f) }
    var closed by remember { mutableStateOf(false) }
    val armed = remember { booleanArrayOf(false) }
    val job = remember { arrayOfNulls<Job>(1) }

    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Pushing back up while pulled: undo the pull before the grid scrolls.
                if (pull > 0f && available.y < 0f && source == NestedScrollSource.UserInput) {
                    val used = maxOf(available.y, -pull)
                    pull += used
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && armed[0] && available.y > 0f && !closed) {
                    job[0]?.cancel()
                    pull += available.y
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull <= 0f) return Velocity.Zero
                if (swipeShouldClose(pull, height, available.y, flingPx)) {
                    if (!closed) { closed = true; close() }
                } else {
                    val from = pull
                    job[0] = scope.launch {
                        animate(from, 0f, animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium)) { v, _ -> pull = v }
                    }
                }
                return available
            }
        }
    }

    val v = swipeVisuals(pull, height)
    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { height = it.height.toFloat() }
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = v.dim))
            .pointerInput(Unit) {
                // Arm only for drags that begin with the grid at the very top.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    armed[0] = top()
                }
            }
            .nestedScroll(connection),
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationY = v.translationY
                scaleX = v.scale
                scaleY = v.scale
                if (v.cornerDp > 0f) {
                    shape = RoundedCornerShape(v.cornerDp.dp)
                    clip = true
                }
            },
            content = content,
        )
    }
}
