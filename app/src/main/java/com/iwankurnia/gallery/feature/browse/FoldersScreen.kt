package com.iwankurnia.gallery.feature.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.iwankurnia.gallery.core.ui.TitleBlock
import com.iwankurnia.gallery.core.ui.TitleSpace
import com.iwankurnia.gallery.core.ui.parallaxTitle
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.ui.BackButton

private const val FOLDERS_KIND = "folders"

/** Cookie size for a column count: big covers in two columns, small ones in five. */
private fun folderCover(columns: Int): Int = when (columns) { 2 -> 120; 3 -> 76; 4 -> 58; else -> 46 }

/** All device folders as a grid of cookie covers (3 columns; pinch for 2 to 5). */
@Composable
fun FoldersScreen(nav: NavController) {
    val buckets by appContainer().media.buckets.collectAsState()
    // Folders come from the media list: until that has loaded, an empty list means "not yet", not "none".
    val loaded = appContainer().media.media.collectAsState().value != null
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val grid = rememberLazyGridState()
    val density = LocalDensity.current
    val padTopPx = with(density) { (statusTop + 8.dp).toPx() }

    // Pinch between 2 and 5 columns, remembered for the session; the folder under the fingers stays put.
    var columns by remember { mutableIntStateOf(SessionColumns.get(FOLDERS_KIND)) }
    val pinchAnchor = remember { arrayOfNulls<Pair<Long, Float>>(1) }
    var pendingAnchor by remember { mutableStateOf<Pair<Long, Float>?>(null) }
    LaunchedEffect(columns) {
        val a = pendingAnchor
        pendingAnchor = null
        if (a != null) {
            val idx = buckets.indexOfFirst { it.id == a.first }
            if (idx >= 0) {
                grid.scrollToItem(idx + FOLDERS_HEADER_ITEMS)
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
        return buckets.getOrNull(hit.index - FOLDERS_HEADER_ITEMS)?.let { it.id to focal.y }
    }

    SwipeDownToClose(atTop = { !grid.canScrollBackward }, onClose = { nav.popBackStack() }) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .pinchColumns(
                LIST_COLUMNS, columns,
                onStart = { focal -> pinchAnchor[0] = anchorAt(focal) },
                onColumns = { target, focal ->
                    pendingAnchor = pinchAnchor[0]?.let { it.first to focal.y }
                    columns = target
                    SessionColumns.set(FOLDERS_KIND, target)
                },
            ),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = statusTop + 8.dp, bottom = navBottom + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Back and the title drift and fade together as one block.
            item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.parallaxTitle(grid, 0)) {
                    Box { BackButton({ nav.popBackStack() }) }
                    TitleBlock(Modifier.padding(horizontal = 8.dp), after = TitleSpace.CONTENT_GAP - 8.dp) { // grid spacing 8
                        Text("Device folders", style = MaterialTheme.typography.headlineLarge)
                        Text(
                            "The real folders on this phone. Other apps and file managers see these too.",
                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val list = buckets
            items(list, key = { it.id }) { b ->
                Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    FolderCookie(b, Modifier.padding(horizontal = 4.dp, vertical = 10.dp), coverSize = folderCover(columns), showCount = true) { nav.openBucket(b) }
                }
            }
            if (loaded && list.isEmpty()) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { EmptyList("No folders with photos yet.") }
            }
        }
        StatusBarScrim(Modifier.align(Alignment.TopCenter))
    }
    }
}

/** Grid items before the first folder: the Back-and-title block. */
private const val FOLDERS_HEADER_ITEMS = 1
