package com.iwankurnia.gallery.feature.organise

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.MediaThumb
import kotlinx.coroutines.isActive
import kotlin.math.abs

/** Which tiles are selected, plus the state of a drag-to-select in progress. */
@Stable
internal class GridSelection<K : Any> {
    var selected by mutableStateOf<Set<K>>(emptySet())
        private set
    private var base: Set<K> = emptySet()
    private var anchor = -1
    private var adding = true
    private var current = -1

    fun toggle(k: K) { selected = if (k in selected) selected - k else selected + k }
    fun set(keys: Set<K>) { selected = keys }
    fun clear() { selected = emptySet() }

    /** Drops keys that are no longer in the list (deleted elsewhere, hidden, restored). */
    fun retain(existing: Collection<K>) {
        val keep = selected.intersect(existing.toSet())
        if (keep.size != selected.size) selected = keep
    }

    fun startDrag(order: List<K>, index: Int) {
        if (index !in order.indices) return
        base = selected
        anchor = index
        adding = order[index] !in base
        current = index
        selected = SelectionLogic.dragRange(base, order, anchor, index, adding)
    }

    /** Returns true when the range end moved to another tile (one haptic tick per tile). */
    fun dragTo(order: List<K>, index: Int): Boolean {
        if (anchor < 0 || index == current) return false
        current = index
        selected = SelectionLogic.dragRange(base, order, anchor, index, adding)
        return true
    }

    fun endDrag() { anchor = -1; current = -1 }
}

private const val TILE = "tile"
private enum class Outcome { TAP, LONG, DRAG, CANCEL }

/**
 * Reusable media grid with iOS-style glide selection (for the Library and any other list):
 * while [selecting], a finger that starts on a tile and moves mostly sideways selects the whole
 * range in reading order between the first tile and the tile under the finger (or deselects it when
 * the first tile was selected); moving back restores the earlier states; up/down extends across
 * rows and the grid auto-scrolls near the edges. Long-press then drag works too and, when not
 * [selecting], calls [onStartSelecting] first. A tap toggles while selecting, else calls [onOpen].
 * A vertical start always scrolls normally.
 */
@Composable
fun SelectableMediaGrid(
    items: List<MediaItem>,
    selected: Set<Long>,
    onSelectionChange: (Set<Long>) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 3,
    selecting: Boolean = true,
    onOpen: (MediaItem) -> Unit = {},
    onStartSelecting: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp),
    state: LazyGridState = rememberLazyGridState(),
    header: (LazyGridScope.() -> Unit)? = null,
    footer: (LazyGridScope.() -> Unit)? = null,
) {
    val selection = remember { GridSelection<Long>() }
    val latestSelected by rememberUpdatedState(selected)
    val onChange by rememberUpdatedState(onSelectionChange)
    LaunchedEffect(selected) { if (selection.selected != selected) selection.set(selected) }
    LaunchedEffect(selection) {
        snapshotFlow { selection.selected }.collect { if (it != latestSelected) onChange(it) }
    }
    SelectableGrid(
        items = items, key = { it.id }, selection = selection, selecting = selecting,
        contentPadding = contentPadding, modifier = modifier, state = state, onOpen = onOpen,
        onStartSelecting = onStartSelecting, columns = columns, header = header, footer = footer,
    ) { item, _, shape -> MediaThumb(item, Modifier.fillMaxSize(), shape) }
}

/**
 * A grid where a tap toggles a tile (or opens it when not [selecting]), long-press then
 * drag selects a range, and while [selecting] a sideways drag starts a range straight away. Near
 * the top and bottom edges the grid scrolls on its own while dragging.
 */
@Composable
internal fun <T, K : Any> SelectableGrid(
    items: List<T>,
    key: (T) -> K,
    selection: GridSelection<K>,
    selecting: Boolean,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    onOpen: (T) -> Unit = {},
    onStartSelecting: () -> Unit = {},
    columns: Int = 3,
    spacing: Dp = 2.dp,
    header: (LazyGridScope.() -> Unit)? = null,
    footer: (LazyGridScope.() -> Unit)? = null,
    tile: @Composable (item: T, selected: Boolean, shape: Shape) -> Unit,
) {
    val order = remember(items) { items.map(key) }
    val indexOf = remember(order) { HashMap<Any, Int>(order.size * 2).apply { order.forEachIndexed { i, k -> put(k, i) } } }
    val currentOrder by rememberUpdatedState(order)
    val currentIndexOf by rememberUpdatedState(indexOf)
    val currentItems by rememberUpdatedState(items)
    val isSelecting by rememberUpdatedState(selecting)
    val open by rememberUpdatedState(onOpen)
    val startSelecting by rememberUpdatedState(onStartSelecting)
    val haptics = rememberSelectionHaptics()
    val density = LocalDensity.current
    val edgePx = with(density) { 72.dp.toPx() }
    val maxSpeed = with(density) { 14.dp.toPx() }

    var autoSpeed by remember { mutableFloatStateOf(0f) }
    var lastPos by remember { mutableStateOf<Offset?>(null) }

    fun tick() = haptics.tick()

    // Item offsets count from the end of the top content padding (viewportStartOffset is minus that
    // padding), while pointer positions count from the top of the grid; line them up first.
    fun hit(pos: Offset): Int? {
        val info = state.layoutInfo
        val y = pos.y + info.viewportStartOffset
        return info.visibleItemsInfo.firstOrNull {
            it.contentType == TILE &&
                pos.x >= it.offset.x && pos.x < it.offset.x + it.size.width &&
                y >= it.offset.y && y < it.offset.y + it.size.height
        }?.let { currentIndexOf[it.key] }
    }

    LaunchedEffect(autoSpeed != 0f) {
        if (autoSpeed == 0f) return@LaunchedEffect
        while (isActive && autoSpeed != 0f) {
            state.scrollBy(autoSpeed)
            lastPos?.let { p -> hit(p)?.let { if (selection.dragTo(currentOrder, it)) tick() } }
            withFrameNanos { }
        }
    }

    val gestures = Modifier.pointerInput(state, selection) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val startIdx = hit(down.position) ?: return@awaitEachGesture
            // A touch that lands while the grid is still flinging only stops it (as on iOS).
            val stopsFling = state.isScrollInProgress
            val slop = viewConfiguration.touchSlop
            val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var result = Outcome.CANCEL
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    if (ev.changes.count { it.pressed } > 1) break
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (ch.isConsumed) break
                    val d = ch.position - down.position
                    // Lifted where it went down: a tap. Lifted elsewhere (the moves arrived late or
                    // batched, as in a quick flick): a scroll, never a tap on the tile it began on.
                    if (!ch.pressed) { result = if (d.getDistance() <= slop) Outcome.TAP else Outcome.CANCEL; break }
                    if (isSelecting && abs(d.x) > slop && abs(d.x) > abs(d.y)) { result = Outcome.DRAG; break }
                    if (d.getDistance() > slop) break
                }
                result
            } ?: Outcome.LONG

            when (outcome) {
                Outcome.CANCEL -> Unit
                Outcome.TAP -> {
                    if (stopsFling) return@awaitEachGesture
                    val item = currentItems.getOrNull(startIdx) ?: return@awaitEachGesture
                    if (isSelecting) { selection.toggle(currentOrder[startIdx]); haptics.tick() } else open(item)
                }
                Outcome.LONG, Outcome.DRAG -> {
                    haptics.start()
                    if (!isSelecting) startSelecting()
                    selection.startDrag(currentOrder, startIdx)
                    lastPos = down.position
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id }
                            ev.changes.forEach { it.consume() }
                            if (ch == null) break
                            // The lift counts too: with batched moves it can be the first event on the last tile.
                            hit(ch.position)?.let { if (selection.dragTo(currentOrder, it)) tick() }
                            if (!ch.pressed) break
                            lastPos = ch.position
                            autoSpeed = SelectionLogic.autoScrollSpeed(ch.position.y, size.height.toFloat(), edgePx, maxSpeed)
                        }
                    } finally {
                        autoSpeed = 0f
                        lastPos = null
                        selection.endDrag()
                    }
                }
            }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
        modifier = modifier.then(gestures),
    ) {
        header?.invoke(this)
        items(items, key = { key(it) }, contentType = { TILE }) { item ->
            val k = key(item)
            val on = k in selection.selected
            SelectTileFrame(
                selected = on,
                showCheck = selecting,
                modifier = Modifier.semantics {
                    selected = on
                    onClick(label = if (selecting) "Select" else "Open") {
                        if (isSelecting) selection.toggle(k) else open(item)
                        true
                    }
                },
            ) { shape -> tile(item, on, shape) }
        }
        footer?.invoke(this)
    }
}

/**
 * The selection look: a selected tile shrinks inside a rounded accent rim and shows a filled check;
 * while selecting, unselected tiles show an empty ring.
 */
@Composable
internal fun SelectTileFrame(
    selected: Boolean,
    showCheck: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (Shape) -> Unit,
) {
    val bouncy = spring<Dp>(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)
    val inset by animateDpAsState(if (selected) 6.dp else 0.dp, bouncy, label = "inset")
    // Square tiles edge to edge; a selected one shrinks inside a rounded accent rim.
    val outer by animateDpAsState(if (selected) 28.dp else 0.dp, bouncy, label = "outer")
    val inner by animateDpAsState(if (selected) 22.dp else 0.dp, bouncy, label = "inner")
    val rim by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, label = "rim")
    Box(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(outer.coerceAtLeast(0.dp)))
            .background(rim),
    ) {
        Box(Modifier.fillMaxSize().padding(inset.coerceAtLeast(0.dp))) {
            content(RoundedCornerShape(inner.coerceAtLeast(0.dp)))
        }
        if (showCheck || selected) CheckCircle(selected, Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

@Composable
internal fun CheckCircle(on: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .size(24.dp)
            .then(
                if (on) Modifier.background(scheme.primary, CircleShape)
                // Over a photo: a light ring on a soft shade reads on any picture, dark or light theme.
                else Modifier.background(Color.Black.copy(alpha = 0.25f), CircleShape).border(2.dp, Color.White, CircleShape),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Icon(Icons.Rounded.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(16.dp))
    }
}
