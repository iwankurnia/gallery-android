package com.iwankurnia.gallery.feature.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import com.iwankurnia.gallery.core.ui.PILL_HEIGHT
import com.iwankurnia.gallery.core.ui.GRID_SIDE
import com.iwankurnia.gallery.core.ui.PageTitle
import com.iwankurnia.gallery.core.ui.TitleBlock
import com.iwankurnia.gallery.core.ui.TitleSpace
import com.iwankurnia.gallery.core.ui.formatCount
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.iwankurnia.gallery.core.data.VIEWER_LAST_ID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.iwankurnia.gallery.core.ui.parallaxTitle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.MediaFilters
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.model.SortBy
import com.iwankurnia.gallery.core.ui.BackButton
import com.iwankurnia.gallery.core.ui.BottomScrim
import com.iwankurnia.gallery.core.ui.FloatingPill
import com.iwankurnia.gallery.core.ui.RoundIconButton
import com.iwankurnia.gallery.nav.SelectRoute
import com.iwankurnia.gallery.nav.SlideshowRoute
import com.iwankurnia.gallery.nav.ViewerRoute
import kotlin.math.roundToInt

/**
 * One screen for any titled list: an album, a device folder, Favourites, Videos, a place, search
 * results. Albums add a round + (pick photos) and a menu (rename, cover, delete).
 *
 * Subtitle: when [subtitle] starts with a digit it is shown as given; otherwise the live count is
 * put in front ("3,904 items · DCIM/Camera"), so counts never go stale.
 */
@Composable
fun MediaListScreen(nav: NavController, source: MediaSource, title: String, subtitle: String) {
    val app = appContainer()
    val context = LocalContext.current
    val items = rememberSourceItems(source)
    val albums by app.albums.albums.collectAsState()
    val album = (source as? MediaSource.InAlbum)?.let { s -> albums.firstOrNull { it.id == s.albumId } }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var choosingCover by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }

    val sorted = remember(items, newestFirst) { items?.let { if (newestFirst) it else MediaFilters.sort(it, SortBy.DATE_TAKEN, descending = false) } }
    val count = items?.size
    val shownTitle = album?.name ?: title
    val shownSubtitle = when {
        count == null -> subtitle.takeIf { it.isNotBlank() } ?: " "
        subtitle.firstOrNull()?.isDigit() == true -> subtitle
        album != null -> "${plural(count, "item")} · album in this app"
        subtitle.isBlank() -> plural(count, "item")
        else -> "${plural(count, "item")} · $subtitle"
    }
    val encoded = remember(source) { source.encode() }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val padTopPx = with(density) { (statusTop + 8.dp).toPx() }

    // Pinch between 3, 4 and 5 columns; the photo under the fingers stays put.
    val kind = remember(source) { listKind(source) }
    var columns by rememberSaveable { mutableIntStateOf(SessionColumns.get(kind)) }
    val grid = rememberLazyGridState()
    val preview = rememberPreviewState()
    val pinchAnchor = remember { arrayOfNulls<Pair<Long, Float>>(1) }
    var pendingAnchor by remember { mutableStateOf<Pair<Long, Float>?>(null) }
    LaunchedEffect(columns) {
        val a = pendingAnchor
        pendingAnchor = null
        if (a != null) {
            val idx = sorted.orEmpty().indexOfFirst { it.id == a.first }
            if (idx >= 0) {
                grid.scrollToItem(idx + LIST_HEADER_ITEMS)
                grid.scrollBy(-(a.second - padTopPx).coerceAtLeast(0f))
            }
        }
    }
    fun anchorAt(focal: Offset): Pair<Long, Float>? {
        // Item offsets start after the top content padding; the focal point is measured from the grid top.
        val fy = focal.y + grid.layoutInfo.viewportStartOffset
        val hit = grid.layoutInfo.visibleItemsInfo.firstOrNull {
            focal.x >= it.offset.x && focal.x <= it.offset.x + it.size.width && fy >= it.offset.y && fy <= it.offset.y + it.size.height
        } ?: return null
        return sorted?.getOrNull(hit.index - LIST_HEADER_ITEMS)?.let { it.id to focal.y }
    }

    // Back from the viewer: if the photo it ended on is off screen, bring it into view.
    val latestSorted = rememberUpdatedState(sorted)
    val entry = currentEntry()
    LaunchedEffect(entry) {
        val h = entry?.savedStateHandle ?: return@LaunchedEffect
        h.getStateFlow(VIEWER_LAST_ID, -1L).collectLatest { id ->
            if (id < 0) return@collectLatest
            val list = snapshotFlow { latestSorted.value }.filterNotNull().first()
            h[VIEWER_LAST_ID] = -1L
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) bringIntoView(grid, idx + LIST_HEADER_ITEMS)
        }
    }

    Box(Modifier.fillMaxSize()) {
      SwipeDownToClose(atTop = { !grid.canScrollBackward }, onClose = { nav.popBackStack() }) {
      Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .previewBlur(preview)
            .pinchColumns(
                LIST_COLUMNS, columns,
                onStart = { focal -> pinchAnchor[0] = anchorAt(focal) },
                onColumns = { target, focal ->
                    pendingAnchor = pinchAnchor[0]?.let { it.first to focal.y }
                    columns = target
                    SessionColumns.set(kind, target)
                },
            ),
      ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            // Photos edge to edge; the header and text inside keep GRID_SIDE.
            contentPadding = PaddingValues(top = statusTop + 8.dp, bottom = navBottom + 124.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // The buttons and the title drift and fade together as one block (no gap under the status bar).
            item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.parallaxTitle(grid, 0).padding(horizontal = GRID_SIDE)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BackButton({ nav.popBackStack() })
                        Spacer(Modifier.weight(1f))
                        IconButton(
                            onClick = { sharing = true },
                            enabled = !sorted.isNullOrEmpty(),
                            modifier = Modifier.size(44.dp),
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
                            ),
                        ) { Icon(Icons.Rounded.Share, "Share") }
                        if (album != null) {
                            Spacer(Modifier.width(8.dp))
                            Box {
                                RoundIconButton(Icons.Rounded.MoreVert, "Album options", { menu = true })
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(24.dp)) {
                                    DropdownMenuItem(text = { Text("Rename album") }, onClick = { menu = false; renaming = true })
                                    DropdownMenuItem(text = { Text("Choose cover photo") }, onClick = { menu = false; choosingCover = true }, enabled = !sorted.isNullOrEmpty())
                                    DropdownMenuItem(
                                        text = { Text("Delete album (photos stay)", color = MaterialTheme.colorScheme.error) },
                                        onClick = { menu = false; deleting = true },
                                    )
                                }
                            }
                        }
                    }
                    TitleBlock(Modifier.padding(horizontal = 8.dp), after = TitleSpace.CONTENT_GAP - 18.dp) { // grid 2 + actions row 16
                        PageTitle(shownTitle)
                        Text(shownSubtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item(key = "actions", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(start = GRID_SIDE + 4.dp, top = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val first = sorted?.firstOrNull()
                    PillButton("Slideshow", { if (first != null) nav.navigate(SlideshowRoute(encoded, first.id)) }, icon = Icons.Rounded.PlayArrow)
                    PillButton(if (newestFirst) "Newest first" else "Oldest first", { newestFirst = !newestFirst }, icon = Icons.AutoMirrored.Rounded.Sort)
                }
            }
            val list = sorted.orEmpty()
            val px = when { columns >= 5 -> 256; columns <= 2 -> 512; else -> 384 }
            itemsIndexed(list, key = { _, m -> m.id }, contentType = { _, _ -> "tile" }) { i, m ->
                PhotoTile(
                    m, RectangleShape, sizePx = px,
                    onClick = { nav.navigate(ViewerRoute(encoded, m.id)) },
                    onLongPress = preview.longPress(m, source, px),
                )
            }
            if (sorted != null && sorted.isEmpty()) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.padding(horizontal = GRID_SIDE)) {
                        EmptyList(
                            text = if (album != null) "No photos in this album yet." else "Nothing here.",
                            action = if (album != null) "Add photos" else null,
                            onAction = { album?.let { nav.navigate(SelectRoute(MediaSource.All.encode(), mode = "pick", albumId = it.id)) } },
                        )
                    }
                }
            }
        }

        StatusBarScrim(Modifier.align(Alignment.TopCenter))
        BottomScrim(Modifier.align(Alignment.BottomCenter), height = 150 + navBottom.value.roundToInt())
        // The pill sits in the true centre; the album's + hangs on the right edge.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            FloatingPill {
                PillAction("Select", Icons.Rounded.CheckCircle, enabled = !sorted.isNullOrEmpty()) { nav.navigate(SelectRoute(encoded)) }
                PillAction("Share", Icons.Rounded.Share, enabled = !sorted.isNullOrEmpty()) { sharing = true }
            }
            if (album != null) {
                RoundButton(
                    Icons.Rounded.Add, "Add photos to this album",
                    { nav.navigate(SelectRoute(MediaSource.All.encode(), mode = "pick", albumId = album.id)) },
                    Modifier.align(Alignment.CenterEnd),
                    size = 60.dp, container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
      }
      }
      PhotoPreviewOverlay(preview, nav)
    }

    if (sharing) {
        ShareSheet(
            count = sorted.orEmpty().size,
            onDismiss = { sharing = false },
            onShareAll = { sharing = false; shareItems(context, sorted.orEmpty()) },
            onChoose = { sharing = false; nav.navigate(SelectRoute(encoded)) },
        )
    }
    if (album != null && renaming) {
        RenameDialog(album.name, onDismiss = { renaming = false }) { app.albums.rename(album.id, it); renaming = false }
    }
    if (album != null && deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete “${album.name}”?") },
            text = { Text("The album goes; the photos stay in your library and folders.") },
            confirmButton = {
                Button(
                    onClick = { deleting = false; app.albums.delete(album.id); nav.popBackStack() },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text("Delete album") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }, shape = CircleShape) { Text("Cancel") } },
            shape = RoundedCornerShape(28.dp),
        )
    }
    if (album != null && choosingCover) {
        CoverSheet(sorted.orEmpty(), onDismiss = { choosingCover = false }) { id ->
            app.albums.setCover(album.id, id)
            choosingCover = false
        }
    }
}

/** Back row, title and action row sit above the photos in the grid. */
private const val LIST_HEADER_ITEMS = 2

@Composable
private fun PillAction(text: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape, color = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
        modifier = Modifier.height(PILL_HEIGHT),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** "Share all N" (when it fits in one go) or "Choose photos…". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(count: Int, onDismiss: () -> Unit, onShareAll: () -> Unit, onChoose: () -> Unit) {
    val all = canShareAll(count)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Share", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
            Surface(
                onClick = onShareAll, enabled = all, shape = CircleShape,
                color = if (all) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (all) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Share, null)
                    Text("Share all ${formatCount(count)}", style = MaterialTheme.typography.titleMedium)
                }
            }
            if (!all && count > MAX_SHARE) {
                Text(
                    "Too many to share at once. Choose up to $MAX_SHARE.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            Surface(
                onClick = onChoose, shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.CheckCircle, null)
                    Text("Choose photos…", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
internal fun EmptyList(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) PillButton(action, onAction, primary = true, height = 48.dp)
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename album") },
        text = {
            OutlinedTextField(name, { name = it }, singleLine = true, shape = RoundedCornerShape(28.dp), label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { Button(onClick = { onRename(name) }, enabled = name.isNotBlank(), shape = CircleShape) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss, shape = CircleShape) { Text("Cancel") } },
        shape = RoundedCornerShape(28.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CoverSheet(items: List<com.iwankurnia.gallery.core.model.MediaItem>, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        Text("Choose cover photo", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth().height(480.dp),
        ) {
            itemsIndexed(items, key = { _, m -> m.id }) { i, m ->
                PhotoTile(m, cornersFor(i, items.size, 4, true).shape(16.dp), sizePx = 256, onClick = { onPick(m.id) })
            }
        }
    }
}
