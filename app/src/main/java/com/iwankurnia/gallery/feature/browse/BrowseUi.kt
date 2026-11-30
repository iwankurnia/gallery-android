package com.iwankurnia.gallery.feature.browse

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.ui.PILL_HEIGHT
import com.iwankurnia.gallery.core.ui.MediaThumb
import com.iwankurnia.gallery.feature.browse.index.PlaceLookup
import com.iwankurnia.gallery.nav.LibraryRoute
import androidx.compose.runtime.produceState

/** Live list for a source (null while loading). */
@Composable
internal fun rememberSourceItems(source: MediaSource): List<MediaItem>? {
    val resolver = appContainer().resolver
    val key = remember(source) { source.encode() }
    val flow = remember(source) { resolver.observe(source) }
    // Starts from the last list this source gave, so coming back from the viewer draws the grid at
    // once and it keeps its place (an empty first frame would send it back to the top).
    val items by flow.collectAsState(initial = LastLists.get(key))
    LaunchedEffect(key, items) { items?.let { LastLists.put(key, it) } }
    return items
}

/** The last few lists screens showed (process memory, small): keyed by source or screen. */
internal object LastLists {
    private val map = object : LinkedHashMap<String, List<Any>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Any>>?) = size > 8
    }
    @Suppress("UNCHECKED_CAST")
    @Synchronized fun <T : Any> get(key: String): List<T>? = map[key] as List<T>?
    @Synchronized fun put(key: String, list: List<Any>) { map[key] = list }
}

/** Rounded block corners for grid tiles: outer corners big, inner ones nearly square. */
internal fun Corners.shape(outer: Dp = 20.dp, inner: Dp = 2.dp): Shape = RoundedCornerShape(
    topStart = if (topStart) outer else inner,
    topEnd = if (topEnd) outer else inner,
    bottomEnd = if (bottomEnd) outer else inner,
    bottomStart = if (bottomStart) outer else inner,
)

/** A tappable photo tile: tap opens it, long-press shows the preview (with a haptic tick). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotoTile(
    item: MediaItem,
    shape: Shape,
    modifier: Modifier = Modifier,
    sizePx: Int = 384,
    onClick: () -> Unit,
    onLongPress: ((Rect) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val bounds = remember { TileBounds() }
    MediaThumb(
        item = item,
        shape = shape,
        sizePx = sizePx,
        modifier = modifier
            .aspectRatio(1f)
            .trackBounds(bounds)
            .combinedClickable(
                onClickLabel = "Open",
                onLongClickLabel = if (onLongPress != null) "Preview" else null,
                onLongClick = onLongPress?.let { f -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); f(bounds.rect()) } },
                onClick = onClick,
            ),
    )
}

/** Long-press handler that previews [item] from [source]. */
internal fun PreviewState.longPress(item: MediaItem, source: MediaSource, sizePx: Int = 384): (Rect) -> Unit =
    { r -> show(item, source, r, sizePx) }

/** Full pill button, [PILL_HEIGHT], tonal by default; [primary] uses the accent. */
@Composable
internal fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    height: Dp = PILL_HEIGHT,
    container: Color = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
) {
    Surface(onClick = onClick, shape = CircleShape, color = container, contentColor = content, modifier = modifier.height(height)) {
        Row(
            Modifier.padding(start = if (icon != null) 12.dp else 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Big round button (FAB-like), [size] dp. */
@Composable
internal fun RoundButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
    content: Color = MaterialTheme.colorScheme.onSurface,
    elevation: Dp = 8.dp,
) {
    Surface(
        onClick = onClick, shape = CircleShape, color = container, contentColor = content,
        shadowElevation = elevation, modifier = modifier.size(size).semantics { this.contentDescription = contentDescription },
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(if (size >= 56.dp) 26.dp else 22.dp)) }
    }
}

/** Section heading with an optional accent link on the right ("See all 6", "Open map"). */
@Composable
internal fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null && onAction != null) {
            Surface(onClick = onAction, shape = CircleShape, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.primary) {
                Text(action, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
            }
        }
        trailing?.invoke()
    }
}

/** Solid strip behind the status bar so scrolled content never sits under the clock. */
@Composable
internal fun StatusBarScrim(modifier: Modifier = Modifier) {
    // Solid behind the status bar, then a short fade, so content never meets the clock at a hard edge.
    val surface = MaterialTheme.colorScheme.surface
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(surface.copy(alpha = 0.96f)))
        Box(
            Modifier.fillMaxWidth().height(20.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(surface.copy(alpha = 0.96f), surface.copy(alpha = 0f)))),
        )
    }
}

/** Where the bottom bar of Library and Collections is: which part is highlighted. */
internal sealed interface BarSelection {
    data class Library(val zoom: Zoom) : BarSelection
    data object Collections : BarSelection
}

/**
 * The bottom bar shared by Library and Collections: a round Collections button, the Years /
 * Months / Days / All pill, and the round accent Search button. Floats above the navigation bar.
 */
@Composable
internal fun LibraryBar(
    selection: BarSelection,
    onCollections: () -> Unit,
    onZoom: (Zoom) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
        val compact = maxWidth < 372.dp
        // The zoom pill is PILL_HEIGHT segments plus 6 dp padding (64 dp); Collections matches it.
        val small = if (compact) 56.dp else 64.dp
        val big = if (compact) 60.dp else 68.dp
        val segPad = if (compact) 10.dp else 14.dp
        // The zoom pill sits in the exact centre; Collections and Search sit at the two edges.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val collectionsOn = selection is BarSelection.Collections
            RoundButton(
                Icons.Rounded.GridView, "Collections", onCollections, Modifier.align(Alignment.CenterStart), size = small,
                container = if (collectionsOn) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                content = if (collectionsOn) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            )
            Surface(
                shape = CircleShape, shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Zoom.entries.forEach { z ->
                        val on = selection is BarSelection.Library && selection.zoom == z
                        Surface(
                            onClick = { onZoom(z) },
                            shape = CircleShape,
                            color = if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                            contentColor = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.height(PILL_HEIGHT).semantics { selected = on },
                        ) {
                            Box(Modifier.padding(horizontal = segPad), contentAlignment = Alignment.Center) {
                                Text(z.label, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                            }
                        }
                    }
                }
            }
            RoundButton(
                Icons.Rounded.Search, "Search photos", onSearch, Modifier.align(Alignment.CenterEnd), size = big,
                container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** Keys the Library reads from its back-stack entry when another screen sends the user back to it. */
internal object LibraryKeys {
    const val ZOOM = "browse.zoom"
    const val JUMP_YEAR = "browse.jumpYear"
}

/**
 * Returns to the Library (it is always at the bottom of the stack) showing [zoom], optionally
 * scrolled to [year]. Falls back to a fresh Library if it is not on the stack.
 */
internal fun NavController.goToLibrary(zoom: Zoom, year: Int? = null) {
    val entry = runCatching { getBackStackEntry<LibraryRoute>() }.getOrNull()
    if (entry != null) {
        entry.savedStateHandle[LibraryKeys.ZOOM] = zoom.name
        entry.savedStateHandle[LibraryKeys.JUMP_YEAR] = year ?: -1
        popBackStack<LibraryRoute>(inclusive = false)
    } else {
        navigate(LibraryRoute(zoom.name)) { launchSingleTop = true }
    }
}

/** This screen's own back-stack entry (NavHost provides it as the lifecycle owner). */
@Composable
internal fun currentEntry(): NavBackStackEntry? = LocalLifecycleOwner.current as? NavBackStackEntry

/** Scrolls grid item [index] into view (about a third of the way down) unless it's fully on screen already. */
internal suspend fun bringIntoView(grid: androidx.compose.foundation.lazy.grid.LazyGridState, index: Int) {
    val info = grid.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
    val bottom = info.viewportEndOffset - info.afterContentPadding
    if (item != null && item.offset.y >= 0 && item.offset.y + item.size.height <= bottom) return
    grid.scrollToItem(index)
    grid.scrollBy(-(info.viewportSize.height / 3f))
}

/** A place name for [p]: the cached one at once, else looked up in the background (null when unknown). */
@Composable
internal fun rememberPlaceName(p: LatLon?): String? {
    val context = LocalContext.current
    val lookup = remember { PlaceLookup.get(context) }
    val online = appContainer().settings.settings.collectAsState().value.online
    val state = produceState(initialValue = p?.let { lookup.cached(it) }, p, online) {
        value = p?.let { lookup.cached(it) }
        if (p != null && value == null && online) value = lookup.name(p)
    }
    return state.value
}

/** Shares [items] with the system share sheet. */
internal fun shareItems(context: Context, items: List<MediaItem>) {
    if (items.isEmpty()) return
    val uris = ArrayList(items.map { it.uri })
    val videos = items.count { it.isVideo }
    val mime = shareMimeType(items.size - videos, videos)
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }.apply {
        type = mime
        clipData = ClipData.newRawUri(null, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Biggest share the app sends in one go (Android's binder limit breaks a few hundred URIs). */
const val MAX_SHARE = 200

/** The share MIME type: images, videos, or any type for a mix. */
fun shareMimeType(photos: Int, videos: Int): String = when {
    videos > 0 && photos == 0 -> "video/*"
    photos > 0 && videos == 0 -> "image/*"
    else -> "*/*"
}

/** Whether "Share all" can send [count] items in one go. */
fun canShareAll(count: Int, max: Int = MAX_SHARE): Boolean = count in 1..max

/** Small accent-free caption used under tiles. */
@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
