package com.iwankurnia.gallery.feature.browse

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.iwankurnia.gallery.core.ui.prefetchThumbs
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.MediaFilters
import com.iwankurnia.gallery.core.data.VIEWER_LAST_ID
import com.iwankurnia.gallery.core.ui.PILL_HEIGHT
import com.iwankurnia.gallery.core.ui.GRID_SIDE
import com.iwankurnia.gallery.core.ui.TitleBlock
import com.iwankurnia.gallery.core.ui.TitleSpace
import com.iwankurnia.gallery.core.ui.parallaxTitle
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.model.SortBy
import com.iwankurnia.gallery.core.ui.BottomScrim
import com.iwankurnia.gallery.core.ui.MediaThumb
import com.iwankurnia.gallery.core.ui.RoundIconButton
import com.iwankurnia.gallery.core.ui.formatBytes
import com.iwankurnia.gallery.nav.CollectionsRoute
import com.iwankurnia.gallery.nav.HiddenRoute
import com.iwankurnia.gallery.nav.SearchRoute
import com.iwankurnia.gallery.nav.SelectRoute
import com.iwankurnia.gallery.nav.SettingsRoute
import com.iwankurnia.gallery.nav.ViewerRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

// ---- Cells: one flat list per view, built off the main thread ----

internal sealed interface LibCell {
    val key: Any
    /** Date this cell stands for (newest item); used for anchoring and the fast-scroll bubble. */
    val date: Long
    val type: String
}

internal data class MonthHeaderCell(val monthKey: Long, val title: String, val total: Int, val shown: Int, override val date: Long) : LibCell {
    override val key: Any get() = "m$monthKey"
    override val type: String get() = "monthHeader"
}

internal data class TileCell(val item: MediaItem, val corners: Corners, override val date: Long) : LibCell {
    override val key: Any get() = item.id
    override val type: String get() = "tile"
}

internal data class YearCell(val year: Int, val cover: MediaItem, val count: Int, val compact: Boolean, override val date: Long) : LibCell {
    override val key: Any get() = "y$year"
    override val type: String get() = "year"
}

/** Rows of sample photos a month shows (times its column count). */
private const val MONTH_ROWS = 3

/** Everything a view needs, built together so the grid never shows cells with the wrong column count. */
internal data class LibraryLayout(val zoom: Zoom, val columns: Int, val sort: SortBy, val natural: Boolean, val cells: List<LibCell>)

internal fun buildLibrary(media: List<MediaItem>, zoom: Zoom, columns: Int, sort: SortBy, natural: Boolean, zone: ZoneId, today: LocalDate): LibraryLayout {
    val cells = ArrayList<LibCell>(media.size + media.size / 4)
    when (zoom) {
        Zoom.ALL -> {
            val sorted = if (sort == SortBy.DATE_TAKEN && natural) media else MediaFilters.sort(media, sort, isDescending(sort, natural))
            val n = sorted.size
            sorted.forEachIndexed { i, m ->
                // Square tiles edge to edge, like iOS Photos (his pick, 2026-11-30).
                cells += TileCell(m, Corners.NONE, if (sort == SortBy.DATE_ADDED) m.dateAdded else m.dateTaken)
            }
        }
        Zoom.MONTHS -> for (g in groupByMonth(media, zone) { it.dateTaken }) {
            val shown = sampleEvenly(g.items, MONTH_ROWS * columns)
            cells += MonthHeaderCell(g.key, monthTitle(monthKeyToYearMonth(g.key), today), g.items.size, shown.size, g.items.first().dateTaken)
            shown.forEach { m -> cells += TileCell(m, Corners.NONE, m.dateTaken) }
        }
        Zoom.YEARS -> for (g in groupByYear(media, zone) { it.dateTaken }) {
            // Cover: the newest photo that isn't a screenshot, else the newest item.
            val cover = g.items.firstOrNull { !it.isScreenshot && !it.isVideo } ?: g.items.first()
            cells += YearCell(g.key.toInt(), cover, g.items.size, compact = columns > 1, g.items.first().dateTaken)
        }
    }
    return LibraryLayout(zoom, columns, sort, natural, cells)
}

/** The last layout the Library built (process memory), so a return draws at once. */
private object LastLibraryLayout {
    @Volatile var builtFrom: List<MediaItem>? = null
        private set
    @Volatile private var layout: LibraryLayout? = null
    fun remember(media: List<MediaItem>, l: LibraryLayout) { builtFrom = media; layout = l }
    fun matching(zoom: Zoom, columns: Int, sort: SortBy, natural: Boolean): LibraryLayout? =
        layout?.takeIf { it.zoom == zoom && it.columns == columns && it.sort == sort && it.natural == natural }
}

/** End of [year] in epoch ms, for anchoring a jump. */
private fun endOfYear(year: Int, zone: ZoneId): Long = LocalDate.of(year, 12, 31).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1

// ---- Screen ----

/** Where to land after the view changes: a photo (kept under the finger at [y]) or a moment in time. */
internal data class Anchor(val itemId: Long? = null, val date: Long? = null, val y: Float? = null)

@Suppress("UNUSED_PARAMETER")
private fun topItems(l: LibraryLayout?): Int = 1 // the title row (sorting lives in its button)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(nav: NavController, startZoom: String) {
    val app = appContainer()
    val media by app.media.media.collectAsState()
    // Collections is one tap away and opens instantly: have its folder and album covers in memory
    // first, so it never draws grey covers that fill in a moment later.
    val prefetchContext = LocalContext.current
    val buckets by app.media.buckets.collectAsState()
    val albums by app.albums.albums.collectAsState()
    LaunchedEffect(buckets, albums, media) {
        val byId = media.orEmpty().associateBy { it.id }
        prefetchThumbs(prefetchContext, buckets.take(COLLECTIONS_FOLDERS).map { it.cover }, FOLDER_COVER_PX)
        prefetchThumbs(prefetchContext, albums.take(4).mapNotNull { albumCover(it, byId) }, ALBUM_COVER_PX)
    }
    var zoom by rememberSaveable { mutableStateOf(Zoom.from(startZoom)) }
    var sort by rememberSaveable { mutableStateOf(SortBy.DATE_TAKEN) }
    var natural by rememberSaveable { mutableStateOf(true) }
    val grid = rememberLazyGridState()
    val zone = remember { ZoneId.systemDefault() }
    val scope = rememberCoroutineScope()
    val preview = rememberPreviewState()
    val density = LocalDensity.current
    // The photo under the fingers when a pinch began.
    val pinchAnchor = remember { arrayOfNulls<Anchor>(1) }
    // Each view keeps its own column count, chosen by pinching (remembered for this app session).
    var columns by remember(zoom) { mutableIntStateOf(SessionColumns.get("library-${zoom.name}", zoom.columns)) }

    // Starts from the last layout built for this view, so coming back from the viewer draws the grid
    // at once and it keeps its place (an empty first frame would send it back to the top).
    val layout by produceState(LastLibraryLayout.matching(zoom, columns, sort, natural), media, zoom, columns, sort, natural) {
        val list = media ?: return@produceState
        val v = value
        if (v != null && LastLibraryLayout.builtFrom === list && v.zoom == zoom && v.columns == columns && v.sort == sort && v.natural == natural) return@produceState
        val built = withContext(Dispatchers.Default) { buildLibrary(list, zoom, columns, sort, natural, zone, LocalDate.now(zone)) }
        LastLibraryLayout.remember(list, built)
        value = built
    }
    val top = topItems(layout)
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val padTopPx = with(density) { (statusTop + 12.dp).toPx() }

    // Anchor: when the view changes, land on the same photo or moment in time.
    var anchor by remember { mutableStateOf<Anchor?>(null) }
    fun firstVisibleAnchor(): Anchor? {
        val t = topItems(layout)
        if (grid.firstVisibleItemIndex < t) return null
        return layout?.cells?.getOrNull(grid.firstVisibleItemIndex - t)?.let { Anchor(date = it.date) }
    }
    fun anchorAt(focal: Offset): Anchor? {
        val l = layout ?: return null
        // Item offsets start after the top content padding; the focal point is measured from the grid top.
        val fy = focal.y + grid.layoutInfo.viewportStartOffset
        val hit = grid.layoutInfo.visibleItemsInfo.firstOrNull {
            focal.x >= it.offset.x && focal.x <= it.offset.x + it.size.width && fy >= it.offset.y && fy <= it.offset.y + it.size.height
        } ?: return firstVisibleAnchor()
        return when (val cell = l.cells.getOrNull(hit.index - topItems(l))) {
            is TileCell -> Anchor(cell.item.id, cell.date, focal.y)
            null -> null
            else -> Anchor(null, cell.date, focal.y)
        }
    }
    fun switchTo(z: Zoom, at: Anchor? = null) {
        if (z == zoom && at == null) return
        anchor = at ?: firstVisibleAnchor()
        zoom = z
    }
    LaunchedEffect(layout) {
        val l = layout ?: return@LaunchedEffect
        if (l.zoom != zoom || l.columns != columns) return@LaunchedEffect
        val a = anchor
        anchor = null
        if (a != null) {
            val t = topItems(l)
            var idx = if (a.itemId != null) l.cells.indexOfFirst { c ->
                c is TileCell && c.item.id == a.itemId
            } else -1
            val dateOrdered = l.zoom != Zoom.ALL || (l.sort == SortBy.DATE_TAKEN && l.natural)
            if (idx < 0 && a.date != null && dateOrdered) {
                idx = l.cells.indexOfFirst { it.date <= a.date }.takeIf { it >= 0 } ?: (l.cells.size - 1)
            }
            if (idx >= 0) {
                grid.scrollToItem(idx + t)
                if (a.y != null) grid.scrollBy(-(a.y - padTopPx).coerceAtLeast(0f))
            }
        }
    }

    // Back from the viewer: if the photo it ended on is off screen, bring it into view.
    val entryForViewer = currentEntry()
    LaunchedEffect(entryForViewer) {
        val h = entryForViewer?.savedStateHandle ?: return@LaunchedEffect
        h.getStateFlow(VIEWER_LAST_ID, -1L).collectLatest { id ->
            if (id < 0) return@collectLatest
            val l = snapshotFlow { layout }.filterNotNull().first()
            h[VIEWER_LAST_ID] = -1L
            val idx = l.cells.indexOfFirst { it is TileCell && it.item.id == id }
            if (idx >= 0) bringIntoView(grid, idx + topItems(l))
        }
    }

    // Other screens (Collections, Search) send the user back here with a view and maybe a year.
    val entry = currentEntry()
    LaunchedEffect(entry) {
        val h = entry?.savedStateHandle ?: return@LaunchedEffect
        h.getStateFlow<String?>(LibraryKeys.ZOOM, null).collectLatest { z ->
            if (z != null) {
                val year = h.get<Int>(LibraryKeys.JUMP_YEAR) ?: -1
                h[LibraryKeys.ZOOM] = null
                h[LibraryKeys.JUMP_YEAR] = -1
                switchTo(Zoom.from(z), if (year > 0) Anchor(date = endOfYear(year, zone)) else null)
            }
        }
    }

    val counts = remember(media) {
        val l = media.orEmpty()
        val v = l.count { it.isVideo }
        libraryCounts(l.size - v, v)
    }
    val allSource = MediaSource.All
    val all = remember { allSource.encode() }
    val open: (MediaItem) -> Unit = { nav.navigate(ViewerRoute(all, it.id)) }
    val select: () -> Unit = { nav.navigate(SelectRoute(all)) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Box(
            Modifier
                .fillMaxSize()
                .previewBlur(preview)
                .pinchColumns(
                    // Pinch changes how many columns this view shows, live; it never switches view.
                    zoom.columnLevels, columns,
                    onStart = { focal -> pinchAnchor[0] = anchorAt(focal) },
                    onColumns = { target, focal ->
                        anchor = pinchAnchor[0]?.copy(y = focal.y) ?: firstVisibleAnchor()
                        SessionColumns.set("library-${zoom.name}", target)
                        columns = target
                    },
                ),
        ) {
            val l = layout
            val cols = l?.columns ?: columns
            val edgeToEdge = (l?.zoom ?: zoom) != Zoom.YEARS
            val gridSide = if (edgeToEdge) 0.dp else GRID_SIDE
            val side = GRID_SIDE - gridSide
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                // Photos run edge to edge; Years keeps its cards inside the margins. Text items add `side`.
                contentPadding = PaddingValues(start = gridSide, end = gridSide, top = statusTop + 12.dp, bottom = navBottom + 124.dp),
                horizontalArrangement = Arrangement.spacedBy(if (l?.zoom == Zoom.YEARS) 10.dp else 2.dp),
                verticalArrangement = Arrangement.spacedBy(if (l?.zoom == Zoom.YEARS) 10.dp else 2.dp),
            ) {
                item(key = "title", span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                    LibraryTitle(
                        modifier = Modifier.parallaxTitle(grid, 0).padding(horizontal = side),
                        counts = if (media == null) "" else counts,
                        onHidden = { nav.navigate(HiddenRoute) },
                        onSelect = select,
                        onSettings = { nav.navigate(SettingsRoute) },
                        // All can be sorted: one button beside Select opens the choices.
                        sortButton = if (zoom == Zoom.ALL) {
                            { SortButton(sort, natural, onSort = { if (it != sort) { sort = it; natural = true } }, onDirection = { natural = it }) }
                        } else null,
                    )
                }
                if (l != null) {
                    items(
                        l.cells,
                        key = { it.key },
                        contentType = { it.type },
                        span = { if (it is TileCell || it is YearCell) GridItemSpan(1) else GridItemSpan(maxLineSpan) },
                    ) { cell ->
                        when (cell) {
                            is TileCell -> {
                                val px = thumbPx(l.columns)
                                PhotoTile(
                                    cell.item, cell.corners.shape(), sizePx = px,
                                    onClick = { open(cell.item) }, onLongPress = preview.longPress(cell.item, allSource, px),
                                )
                            }
                            // See all: that month in All, in date order.
                            is MonthHeaderCell -> MonthHeader(cell, Modifier.padding(horizontal = side), onSeeAll = {
                                sort = SortBy.DATE_TAKEN
                                natural = true
                                switchTo(Zoom.ALL, Anchor(date = cell.date))
                            })
                            is YearCell -> YearCard(
                                cell,
                                onClick = { switchTo(Zoom.MONTHS, Anchor(date = cell.date)) },
                                onLongPress = preview.longPress(cell.cover, allSource, 1024),
                            )
                        }
                    }
                }
                if (media?.isEmpty() == true) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Photos you take or save will show up here.",
                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = side + 8.dp, vertical = 32.dp),
                        )
                    }
                }
            }
            if (media == null || (l == null && media?.isNotEmpty() == true)) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }

            StatusBarScrim(Modifier.align(Alignment.TopCenter))
            // Months: the month you're in floats in a pill at the top once its own header has scrolled
            // away; the next header pushes it up, like a sticky header. All: once the title has gone,
            // the pill says which dates are on screen ("26 Apr – 26 May 2026").
            val floating by remember { derivedStateOf { floatingSection(grid, layout, zone) } }
            val gapPx = with(density) { 8.dp.toPx() }
            val pillTopPx = with(density) { (statusTop + 8.dp).toPx() }
            var pillHeightPx by remember { mutableIntStateOf(0) }
            // Keeps the last text while the pill fades out.
            var shownSection by remember { mutableStateOf<FloatingSection?>(null) }
            floating?.let { shownSection = it }
            val pillAlpha by animateFloatAsState(if (floating != null) 1f else 0f, tween(150), label = "sectionPill")
            val pill = shownSection
            if (pill != null && pillAlpha > 0f) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = statusTop + 8.dp)
                        .graphicsLayer {
                            alpha = pillAlpha
                            // Months: the next month's header pushes the pill up. Set every frame.
                            translationY = floating?.nextTopPx?.let { (it - gapPx - (pillTopPx + pillHeightPx)).coerceAtMost(0f) } ?: 0f
                        }
                        .onSizeChanged { pillHeightPx = it.height },
                ) { SectionPill(pill) }
            }
            if (l != null && l.cells.size > 60) {
                FastScroller(
                    state = grid,
                    topInset = statusTop + 96.dp,
                    bottomInset = navBottom + 128.dp,
                    label = { index -> l.cells.getOrNull(index - top)?.let { scrollLabel(it, l, zone) } },
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
            BottomScrim(Modifier.align(Alignment.BottomCenter), height = 150 + navBottom.value.roundToInt())
            LibraryBar(
                selection = BarSelection.Library(zoom),
                onCollections = { nav.navigate(CollectionsRoute) { launchSingleTop = true } },
                // Tapping the current view again scrolls to the top.
                onZoom = { z -> if (z == zoom) scope.launch { grid.animateScrollToItem(0) } else switchTo(z) },
                onSearch = { nav.navigate(SearchRoute) { launchSingleTop = true } },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        PhotoPreviewOverlay(preview, nav)
    }
}

/** Decode size for a tile at [columns] wide (384 matches the viewer's placeholder key). */
private fun thumbPx(columns: Int): Int = when {
    columns >= 5 -> 256
    columns >= 3 -> 384
    columns == 2 -> 512
    else -> 768
}

private fun scrollLabel(cell: LibCell, l: LibraryLayout, zone: ZoneId): String = when {
    l.zoom == Zoom.ALL && l.sort == SortBy.NAME && cell is TileCell ->
        cell.item.displayName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"
    l.zoom == Zoom.ALL && l.sort == SortBy.SIZE && cell is TileCell -> formatBytes(cell.item.sizeBytes)
    l.zoom == Zoom.YEARS -> localDate(cell.date, zone).year.toString()
    else -> shortMonth(localDate(cell.date, zone))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryTitle(
    counts: String,
    onHidden: () -> Unit,
    onSelect: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    sortButton: (@Composable () -> Unit)? = null,
) {
    Row(
        // Buttons beside the title: the space goes under the whole row (grid spacing 2), so they stay level with it.
        modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, bottom = TitleSpace.CONTENT_GAP - 2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        TitleBlock(Modifier.weight(1f), after = 0.dp) {
            Text(
                "Library",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
                // Secret entry: long-press opens Hidden even when Collections doesn't show it.
                modifier = Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onLongClick = onHidden,
                    onClick = {},
                ),
            )
            Text(counts, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            sortButton?.invoke()
            PillButton("Select", onSelect)
            RoundIconButton(Icons.Rounded.Settings, "Settings", onSettings)
        }
    }
}

/**
 * All's sorting in one round button: a menu with what to sort by and which way round. The button
 * turns tonal while the order isn't the usual newest-first by date taken.
 */
@Composable
private fun SortButton(sort: SortBy, natural: Boolean, onSort: (SortBy) -> Unit, onDirection: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val usual = sort == SortBy.DATE_TAKEN && natural
    val scheme = MaterialTheme.colorScheme
    Box {
        IconButton(
            onClick = { open = true },
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = if (usual) scheme.surfaceContainerHigh else scheme.secondaryContainer,
                contentColor = if (usual) scheme.onSurface else scheme.onSecondaryContainer,
            ),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Sort, "Sort: ${sortLabel(sort)}, ${directionLabel(sort, natural).lowercase()}")
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = scheme.surfaceContainerHighest,
        ) {
            Text("Sort by", style = MaterialTheme.typography.labelLarge, color = scheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            SortBy.entries.forEach { s ->
                SortMenuItem(sortLabel(s), checked = s == sort) { onSort(s); open = false }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            listOf(true, false).forEach { n ->
                SortMenuItem(directionMenuLabel(sort, n), checked = n == natural) { onDirection(n); open = false }
            }
        }
    }
}

@Composable
private fun SortMenuItem(label: String, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal) },
        trailingIcon = { if (checked) Icon(Icons.Rounded.Check, contentDescription = "Chosen", tint = MaterialTheme.colorScheme.primary) },
        onClick = onClick,
    )
}

/** "Newest first", "A to Z", "Largest first"… for the direction rows of the sort menu. */
private fun directionMenuLabel(by: SortBy, natural: Boolean): String {
    val l = directionLabel(by, natural)
    return if (by == SortBy.NAME) l else "$l first"
}

/**
 * What the floating pill says (the month the top of the grid is in, or the dates on screen in All)
 * and, in Months, the next header's top on screen, which pushes the pill up.
 */
private data class FloatingSection(val title: String, val detail: String?, val nextTopPx: Float?)

private fun isSectionHeader(c: LibCell?): Boolean = c is MonthHeaderCell

private fun floatingSection(grid: LazyGridState, layout: LibraryLayout?, zone: ZoneId): FloatingSection? {
    val l = layout ?: return null
    if (l.zoom == Zoom.ALL) return visibleDates(grid, l, zone)
    if (l.zoom != Zoom.MONTHS) return null
    val info = grid.layoutInfo
    val visible = info.visibleItemsInfo
    val t = topItems(l)
    // The first item still showing below the top content edge.
    val first = visible.firstOrNull { it.offset.y + it.size.height > 0 } ?: return null
    var h = first.index - t
    if (h < 0) return null // the Library title is still on screen
    while (h >= 0 && !isSectionHeader(l.cells.getOrNull(h))) h--
    if (h < 0) return null
    val headerItem = visible.firstOrNull { it.index == h + t }
    // Its own header is still mostly visible: no pill yet.
    if (headerItem != null && headerItem.offset.y + headerItem.size.height * 0.6f > 0) return null
    val next = visible.firstOrNull { it.index > h + t && isSectionHeader(l.cells.getOrNull(it.index - t)) }
    // Item offsets count from below the top content padding; the pill is placed from the screen top.
    val nextTop = next?.let { (it.offset.y - info.viewportStartOffset).toFloat() }
    val month = l.cells[h] as MonthHeaderCell
    return FloatingSection(month.title, plural(month.total, "item"), nextTop)
}

/** All, sorted by a date: the dates the tiles on screen cover, once the Library title has mostly scrolled away. */
private fun visibleDates(grid: LazyGridState, l: LibraryLayout, zone: ZoneId): FloatingSection? {
    if (l.sort != SortBy.DATE_TAKEN && l.sort != SortBy.DATE_ADDED) return null
    val info = grid.layoutInfo
    val t = topItems(l)
    val visible = info.visibleItemsInfo
    val title = visible.firstOrNull { it.index == 0 }
    if (title != null && title.offset.y + title.size.height * 0.6f > 0) return null
    var newest = Long.MIN_VALUE
    var oldest = Long.MAX_VALUE
    for (it in visible) {
        if (it.offset.y + it.size.height <= 0 || it.offset.y >= info.viewportEndOffset) continue
        val cell = l.cells.getOrNull(it.index - t) as? TileCell ?: continue
        if (cell.date > newest) newest = cell.date
        if (cell.date < oldest) oldest = cell.date
    }
    if (newest == Long.MIN_VALUE) return null
    return FloatingSection(dateRange(oldest, newest, zone), null, null)
}

/** A floating section title (the month, or All's dates on screen), in a pill like the viewer's title. */
@Composable
private fun SectionPill(section: FloatingSection) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.heightIn(min = PILL_HEIGHT)
            .shadow(6.dp, CircleShape, clip = false)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.92f), CircleShape)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(section.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 1)
        section.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1) }
    }
}

@Composable
private fun MonthHeader(cell: MonthHeaderCell, modifier: Modifier, onSeeAll: () -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(start = 8.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(cell.title, style = MaterialTheme.typography.headlineSmall)
            Caption(plural(cell.total, "item"))
        }
        if (cell.total > cell.shown) PillButton("See all", onSeeAll)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun YearCard(cell: YearCell, onClick: () -> Unit, onLongPress: (Rect) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val bounds = remember { TileBounds() }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(24.dp)).trackBounds(bounds)
            .combinedClickable(
                onClickLabel = "Show ${cell.year}", onLongClickLabel = "Preview",
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress(bounds.rect()) },
                onClick = onClick,
            ),
    ) {
        MediaThumb(cell.cover, Modifier.fillMaxSize(), shape = RoundedCornerShape(24.dp), showBadges = false, sizePx = 1024)
        // Legibility scrim over photo content (photo-relative, so fixed black is intended).
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
        Column(Modifier.align(Alignment.BottomStart).padding(if (cell.compact) 14.dp else 20.dp)) {
            Text(cell.year.toString(), style = if (cell.compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall, color = Color.White)
            Text(plural(cell.count, "item"), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
        }
    }
}

/**
 * Right-edge fast scroller: a slim handle that appears while scrolling; drag it to jump, with a
 * bubble saying where you are ("Nov 2026").
 */
@Composable
private fun FastScroller(
    state: LazyGridState,
    topInset: androidx.compose.ui.unit.Dp,
    bottomInset: androidx.compose.ui.unit.Dp,
    label: (Int) -> String?,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    var target by remember { mutableIntStateOf(-1) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collectLatest { s ->
            if (s) visible = true else { delay(1_200); visible = false }
        }
    }
    LaunchedEffect(target) { if (target >= 0) state.scrollToItem(target) }
    val shown = visible || dragging
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(180), label = "scroller")
    if (alpha == 0f) return

    BoxWithConstraints(modifier.fillMaxHeight().padding(top = topInset, bottom = bottomInset).width(140.dp).alpha(alpha)) {
        val density = LocalDensity.current
        val handleH = 48.dp
        val trackPx = with(density) { (maxHeight - handleH).toPx() }.coerceAtLeast(1f)
        val info = state.layoutInfo
        val total = info.totalItemsCount
        val visibleCount = info.visibleItemsInfo.size
        val scrollFraction = if (total <= visibleCount) 0f else state.firstVisibleItemIndex.toFloat() / (total - visibleCount).coerceAtLeast(1)
        val fraction = (if (dragging) dragFraction else scrollFraction).coerceIn(0f, 1f)
        val y = (fraction * trackPx).roundToInt()

        Box(
            Modifier.align(Alignment.TopEnd).fillMaxHeight().width(36.dp)
                .pointerInput(total) {
                    detectVerticalDragGestures(
                        onDragStart = { o ->
                            dragging = true
                            dragFraction = ((o.y - handleH.toPx() / 2) / trackPx).coerceIn(0f, 1f)
                            target = (dragFraction * (total - 1).coerceAtLeast(0)).roundToInt()
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            dragFraction = ((change.position.y - handleH.toPx() / 2) / trackPx).coerceIn(0f, 1f)
                            target = (dragFraction * (total - 1).coerceAtLeast(0)).roundToInt()
                        },
                    )
                },
        ) {
            Box(
                Modifier.offset { IntOffset(0, y) }.align(Alignment.TopEnd).padding(end = 6.dp)
                    .size(width = 5.dp, height = handleH)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
        }
        if (dragging) {
            val text = label(target.coerceAtLeast(state.firstVisibleItemIndex))
            if (text != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(-with(density) { 22.dp.roundToPx() }, y) },
                ) {
                    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
        }
    }
}
