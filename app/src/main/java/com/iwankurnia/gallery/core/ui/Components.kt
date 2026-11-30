package com.iwankurnia.gallery.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavBackStackEntry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import com.iwankurnia.gallery.core.model.MediaItem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Material 3 Expressive "cookie": a circle with [lobes] soft scallops. The app's signature shape
 * (folders, the vault, the selection count, the icon's sun). Nine lobes by default.
 */
class CookieShape(private val lobes: Int = 9, private val depth: Float = 0.08f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = minOf(cx, cy)
        val steps = lobes * 16
        for (i in 0..steps) {
            val t = 2 * PI * i / steps - PI / 2
            val rr = r * (1 - depth * (1 - cos(lobes * (t + PI / 2))) / 2).toFloat()
            val x = cx + rr * cos(t).toFloat()
            val y = cy + rr * sin(t).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

val Cookie9 = CookieShape(9)

/** A photo or video thumbnail from MediaStore, centre-cropped, with a duration badge for videos. */
/**
 * The request a thumbnail makes. Grid-sized tiles use Android's cached thumbnail; bigger ones
 * decode the photo itself. [prefetchThumbs] makes the same request, so it lands in the memory
 * cache under the same key.
 */
internal fun thumbRequest(context: android.content.Context, item: MediaItem, sizePx: Int): ImageRequest =
    ImageRequest.Builder(context)
        .data(if (sizePx <= SYSTEM_THUMB_MAX_PX) SystemThumb(item.uri) else item.uri)
        .size(sizePx)
        .precision(Precision.INEXACT)
        .memoryCacheKey("thumb-${item.id}-$sizePx-${item.dateTaken}")
        .build()

/** Loads thumbnails into memory ahead of time, so a page that shows them draws them on its first frame. */
fun prefetchThumbs(context: android.content.Context, items: List<MediaItem>, sizePx: Int) {
    val loader = coil3.SingletonImageLoader.get(context)
    items.forEach { loader.enqueue(thumbRequest(context, it, sizePx)) }
}

@Composable
fun MediaThumb(
    item: MediaItem,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(4.dp),
    showBadges: Boolean = true,
    sizePx: Int = 384,
) {
    val context = LocalContext.current
    val label = remember(item.id, item.dateTaken, item.isVideo) {
        val day = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(item.dateTaken))
        if (item.isVideo) "Video, ${formatDuration(item.durationMs)}, $day" else "Photo, $day"
    }
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).semantics { contentDescription = label }) {
        if (sizePx > SYSTEM_THUMB_MAX_PX) {
            // A big tile decodes the photo itself for sharpness; Android's cached thumbnail shows
            // underneath straight away, so it never sits empty while that happens.
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(SystemThumb(item.uri))
                    .size(SYSTEM_THUMB_MAX_PX)
                    .precision(Precision.INEXACT)
                    .memoryCacheKey("thumb-${item.id}-$SYSTEM_THUMB_MAX_PX-${item.dateTaken}")
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AsyncImage(
            model = remember(item.id, item.dateTaken, sizePx) { thumbRequest(context, item, sizePx) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (showBadges && item.isVideo) {
            Text(
                formatDuration(item.durationMs),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (showBadges && item.isFavorite) {
            Icon(
                Icons.Rounded.Favorite, contentDescription = "Favourite", tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).size(14.dp),
            )
        }
    }
}

/**
 * Height of every text pill and small round button (was 44 dp; his "it's too thin", 2026-11-30).
 * Floating pills holding these are this plus 6 dp all round, so 64 dp.
 */
val PILL_HEIGHT = 52.dp

/** Round tonal icon button, [PILL_HEIGHT], the app's standard small action. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(PILL_HEIGHT),
        colors = IconButtonDefaults.iconButtonColors(containerColor = container, contentColor = content),
    ) { Icon(icon, contentDescription = contentDescription) }
}

@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) =
    RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick, modifier)

/** The floating toolbar pill at the bottom of most screens (thumb-first). */
@Composable
fun FloatingPill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Surface(
        modifier = modifier.shadow(10.dp, CircleShape, clip = false),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** Side margin for titles, headers and text inside an edge-to-edge photo grid. */
val GRID_SIDE = 12.dp

/**
 * One UI style page header: the big title sits low in a tall block with empty space above it, which
 * the title parallax then scrolls away. The page's content (not counting the title) starts at
 * [CONTENT_AT] of the window height, whatever sits above the title. Same values as the Files app
 * (his pick, 2026-11-30: "make it 35%"; left-aligned, no centring).
 */
object TitleSpace {
    /** Where the page's content starts, as a share of the window's height. */
    const val CONTENT_AT = 0.35f

    /** The title block is never shorter than this (small windows, landscape). */
    val MIN = 96.dp

    /** Between the title and the line under it. */
    val GAP = 8.dp

    /** Space under the title block, outside it (Files: AFTER plus its usual 16 dp gap). */
    val AFTER = 16.dp

    /**
     * From the bottom of the title block to the page's content: room before AND after the title.
     * Each page passes `after = CONTENT_GAP - <the gap its layout already adds>`, so all match.
     */
    val CONTENT_GAP = 32.dp

    /**
     * Where a title's top is taken to be until it has been measured once (under the status bar).
     * A page whose title block is the first thing under the status bar passes 0 dp as its hint.
     */
    val FALLBACK_TOP = 88.dp
}

/**
 * The tall block a page's big title and its subtitle go in (see [TitleSpace]), with [after] of
 * space under it. Buttons above the title stay outside it, above. A row that puts buttons beside
 * the title passes after = 0.dp and adds the space under the whole row, so the buttons stay level
 * with the title text.
 *
 * The block measures its own top once (at rest, before any scrolling) and grows until the content,
 * [TitleSpace.CONTENT_GAP] below it, starts at [TitleSpace.CONTENT_AT] of the window.
 */
/** Where each kind of page's title block starts, once measured (see [TitleBlock]). */
private object TitleTops {
    private val map = HashMap<String, Float>()
    @Synchronized fun get(key: String): Float? = map[key]
    @Synchronized fun put(key: String, top: Float) { map[key] = top }
}

@Composable
fun TitleBlock(
    modifier: Modifier = Modifier,
    after: Dp = TitleSpace.AFTER,
    topHint: Dp = TitleSpace.FALLBACK_TOP,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val windowPx = LocalWindowInfo.current.containerSize.height
    val statusPx = WindowInsets.statusBars.getTop(density)
    // The measured top is kept per kind of page for the life of the app, so a page opened again
    // (a new back-stack entry each time, like Collections) lays out right on its first frame
    // instead of moving its title a frame later.
    val route = (LocalLifecycleOwner.current as? NavBackStackEntry)?.destination?.route
    val cacheKey = "$route|$windowPx|$statusPx"
    // Saveable, so a grid that drops the title off screen and brings it back keeps the first value.
    var measuredTop by rememberSaveable(windowPx) { mutableStateOf(TitleTops.get(cacheKey) ?: -1f) }
    // A remembered top is only a first guess: every page still measures itself once and corrects it.
    var checked by rememberSaveable(windowPx) { mutableStateOf(false) }
    val top = if (measuredTop >= 0f) measuredTop else statusPx + with(density) { topHint.toPx() }
    val minHeight = with(density) { (windowPx * TitleSpace.CONTENT_AT - top).toDp() } - TitleSpace.CONTENT_GAP
    Column(
        modifier
            .padding(bottom = after)
            .onGloballyPositioned { c ->
                if (!checked) {
                    // A page opens with a scale-in about the window's centre (AppNavHost), so the
                    // first frame sees the title out of place. The block's own height gives the
                    // scale, and undoing it gives the resting top.
                    val h = c.size.height.toFloat()
                    val y0 = c.localToWindow(Offset.Zero).y
                    val s = if (h > 0f) (c.localToWindow(Offset(0f, h)).y - y0) / h else 1f
                    val mid = windowPx / 2f
                    val y = if (s in 0.5f..1.5f) mid + (y0 - mid) / s else y0
                    // Only at rest: a title above the status bar has already been scrolled.
                    if (y >= statusPx - 1f) {
                        checked = true
                        if (kotlin.math.abs(y - measuredTop) > 0.5f) measuredTop = y
                        TitleTops.put(cacheKey, y)
                    }
                }
            }
            .heightIn(min = minHeight.coerceAtLeast(TitleSpace.MIN)),
        verticalArrangement = Arrangement.spacedBy(TitleSpace.GAP, Alignment.Bottom),
        content = content,
    )
}

/**
 * A big page title whose text comes from the user (album and folder names). It shrinks to fit
 * rather than breaking a word in the middle: a one-word name stays on one line, longer names get
 * up to two.
 */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    val style = MaterialTheme.typography.headlineLarge
    BasicText(
        text,
        modifier = modifier,
        // Line height follows the shrunk size, so two shrunk lines don't sit far apart.
        style = style.copy(color = color, lineHeight = (style.lineHeight.value / style.fontSize.value).em),
        maxLines = if (text.trim().contains(' ')) 2 else 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = style.fontSize, stepSize = 2.sp),
    )
}

/** Big Expressive page title with an optional line under it, in the tall One UI header. */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    TitleBlock(modifier.padding(horizontal = 8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Fade at the bottom so the floating toolbar reads over content. */
@Composable
fun BottomScrim(modifier: Modifier = Modifier, height: Int = 150) {
    val bg = MaterialTheme.colorScheme.surface
    Box(
        modifier
            .fillMaxWidth()
            .height(height.dp)
            .background(Brush.verticalGradient(listOf(bg.copy(alpha = 0f), bg.copy(alpha = 0.94f)))),
    )
}

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1e3)
    else -> "$bytes B"
}

fun formatCount(n: Int): String = "%,d".format(n)

/**
 * Parallax for a big page title that is item [index] of a lazy grid: as the page scrolls the title
 * moves slower than the page, so the content slides up over it, and fades out.
 */
fun Modifier.parallaxTitle(grid: androidx.compose.foundation.lazy.grid.LazyGridState, index: Int): Modifier =
    this.graphicsLayer {
        val item = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null) {
            alpha = if (grid.firstVisibleItemIndex > index) 0f else 1f
        } else {
            parallax((-item.offset.y).toFloat(), item.size.height.toFloat())
        }
    }

/** The same for a title [offsetPx] down a scrolling column (its distance from the column's top). */
fun Modifier.parallaxTitle(scroll: androidx.compose.foundation.ScrollState, offsetPx: Float = 0f): Modifier =
    this.graphicsLayer { parallax(scroll.value - offsetPx, size.height) }

private fun androidx.compose.ui.graphics.GraphicsLayerScope.parallax(scrolledPx: Float, heightPx: Float) {
    // Drifts at 70 % of the scroll speed and is gone before the content below reaches its text.
    val s = scrolledPx.coerceAtLeast(0f)
    translationY = s * 0.3f
    alpha = (1f - s / (heightPx.coerceAtLeast(1f) * 0.6f)).coerceIn(0f, 1f)
}

