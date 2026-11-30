package com.iwankurnia.gallery.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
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
            model = ImageRequest.Builder(context)
                // Grid-sized tiles: Android's cached thumbnail; bigger ones decode the photo itself.
                .data(if (sizePx <= SYSTEM_THUMB_MAX_PX) SystemThumb(item.uri) else item.uri)
                .size(sizePx)
                .precision(Precision.INEXACT)
                .memoryCacheKey("thumb-${item.id}-$sizePx-${item.dateTaken}")
                .build(),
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

/** Round tonal icon button, 44 dp, the app's standard small action. */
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
        modifier = modifier.size(44.dp),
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

/** Big Expressive page title with an optional line under it. */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

