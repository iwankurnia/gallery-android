package com.iwankurnia.gallery.feature.photo

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.MediaThumb

/** Back circle, date and time with the place or folder, and the ⋮ menu. */
@Composable
internal fun ViewerTopBar(
    title: String,
    subtitle: String,
    colours: ViewerColours,
    onBack: () -> Unit,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
    menu: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(colours.scrim.copy(alpha = 0.62f), colours.scrim.copy(alpha = 0f)))),
    ) {
        Row(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, colours.circle, colours.content)
            // Date and place in a pill of their own, so they read over any photo.
            Box(Modifier.weight(1f)) {
                TitlePill(title, subtitle, colours)
            }
            Box {
                CircleButton(Icons.Rounded.MoreVert, "More options", { onMenu(!menuOpen) }, colours.circle, colours.content)
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { onMenu(false) },
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    offset = DpOffset(0.dp, 8.dp),
                ) { menu() }
            }
        }
    }
}

/** Two lines (title, subtitle) in a pill the size of its text, in the round buttons' colour. */
@Composable
internal fun TitlePill(title: String, subtitle: String?, colours: ViewerColours, modifier: Modifier = Modifier) {
    Column(
        modifier
            .heightIn(min = 56.dp)
            .background(colours.circle, RoundedCornerShape(percent = 50))
            .padding(horizontal = 22.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colours.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrEmpty()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colours.contentSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The ⋮ menu entries. */
@Composable
internal fun ViewerMenuItems(
    isVideo: Boolean,
    onAddToAlbum: () -> Unit,
    onHide: () -> Unit,
    onCopy: () -> Unit,
    onRename: () -> Unit,
    onWallpaper: () -> Unit,
    onSlideshow: () -> Unit,
) {
    @Composable
    fun entry(text: String, icon: ImageVector, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 6.dp).height(48.dp),
    )
    entry("Add to album", Icons.Rounded.LibraryAdd, onAddToAlbum)
    entry("Hide and encrypt", Icons.Rounded.Lock, onHide)
    entry("Copy to folder", Icons.Rounded.ContentCopy, onCopy)
    entry("Rename", Icons.Rounded.DriveFileRenameOutline, onRename)
    if (!isVideo) entry("Set as wallpaper", Icons.Rounded.Wallpaper, onWallpaper)
    entry("Slideshow from here", Icons.Rounded.Slideshow, onSlideshow)
}

/** Height of the video controls pill (a 44 dp button plus 6 dp padding all round, rounded up). */
internal val VIDEO_CONTROLS_HEIGHT = 58.dp

/** Neighbour filmstrip, the floating action pill and the round Edit button (plus room for video controls). */
@Composable
internal fun ViewerBottomBar(
    items: List<MediaItem>,
    index: Int,
    colours: ViewerColours,
    isFavourite: Boolean,
    onJump: (Int) -> Unit,
    onShare: () -> Unit,
    onFavourite: () -> Unit,
    onDetails: () -> Unit,
    onTrash: () -> Unit,
    onEdit: (() -> Unit)?,
    videoSpace: Boolean,
    modifier: Modifier = Modifier,
    position: () -> Float = { index.toFloat() },
    onVideoSpace: (bottomFromScreenEdgePx: Float) -> Unit = {},
) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(colours.scrim.copy(alpha = 0f), colours.scrim.copy(alpha = 0.78f)))),
    ) {
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth()
                .padding(top = 48.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Room for the video controls, which are drawn by the viewer so they can stay on screen
            // (and slide down) when the rest of the chrome hides.
            if (videoSpace) {
                Spacer(
                    Modifier.height(VIDEO_CONTROLS_HEIGHT).onGloballyPositioned { c ->
                        // positionInRoot, not boundsInRoot: the spacer has no width, so its clipped bounds are empty.
                        val root = c.findRootCoordinates()
                        onVideoSpace(root.size.height - (c.positionInRoot().y + c.size.height))
                    },
                )
            }
            Filmstrip(items, index, position, onJump, isFavourite, onFavourite, colours)
            // The pill sits in the true centre of the screen; Edit hangs on the right edge.
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Surface(
                    shape = CircleShape,
                    color = colours.pill,
                    contentColor = colours.onPill,
                    modifier = Modifier.shadow(10.dp, CircleShape, clip = false),
                ) {
                    Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val clear = colours.pill.copy(alpha = 0f)
                        CircleButton(Icons.Rounded.IosShare, "Share", onShare, clear, colours.onPill)
                        CircleButton(Icons.Outlined.Info, "Details", onDetails, clear, colours.onPill)
                        CircleButton(Icons.Rounded.DeleteOutline, "Move to Trash", onTrash, clear, colours.onPill)
                    }
                }
                if (onEdit != null) {
                    CircleButton(
                        Icons.Rounded.Tune, "Edit", onEdit, colours.accent, colours.onAccent,
                        modifier = Modifier.align(Alignment.CenterEnd).shadow(10.dp, CircleShape, clip = false),
                        size = 64.dp, iconSize = 24.dp,
                    )
                }
            }
        }
    }
}

// Three each side leaves room for the heart and its balancing space on a 360 dp phone.
private const val FILMSTRIP_SIDE = 3
private val FILMSTRIP_CURRENT = 52.dp
private val FILMSTRIP_OTHER = 30.dp
private val FILMSTRIP_GAP = 3.dp
private val FILMSTRIP_HEIGHT = 44.dp
private val FILMSTRIP_CORNER = 9.dp

/** The strip's window: the current photo and three neighbours each side, at rest. */
private val FILMSTRIP_WINDOW = FILMSTRIP_CURRENT + FILMSTRIP_OTHER * (2 * FILMSTRIP_SIDE) + FILMSTRIP_GAP * (2 * FILMSTRIP_SIDE)

/**
 * Width of a strip thumbnail [distance] photos away from where the pager is: the current photo's
 * width at 0, a neighbour's from 1 on, and in between while a swipe is under way.
 */
internal fun filmstripWidth(distance: Float, current: Float, other: Float): Float =
    other + (current - other) * (1f - distance.coerceIn(0f, 1f))

/**
 * Centre of thumbnail [i] from the middle of the strip when the pager is at [position] (a page
 * plus how far the swipe has gone towards the next one). The thumbnails slide with the swipe:
 * at a whole page the current one sits in the middle, half-way the two share it.
 */
internal fun filmstripCentre(i: Int, position: Float, current: Float, other: Float, gap: Float): Float {
    val k = kotlin.math.floor(position).toInt()
    val f = position - k
    fun w(j: Int) = filmstripWidth(kotlin.math.abs(j - position), current, other)
    // Thumbnails k and k+1 always add up to one current and one neighbour, so their spacing is fixed.
    var x = -f * ((current + other) / 2f + gap)
    var j = k
    while (j < i) { x += (w(j) + w(j + 1)) / 2f + gap; j++ }
    while (j > i) { x -= (w(j) + w(j - 1)) / 2f + gap; j-- }
    return x
}

/** Opacity of a strip thumbnail: full for the current photo, 0.8 for neighbours, fading out past the window. */
internal fun filmstripAlpha(distance: Float): Float {
    val d = kotlin.math.abs(distance)
    val dim = 1f - 0.2f * d.coerceIn(0f, 1f)
    return dim * (FILMSTRIP_SIDE + 1 - d).coerceIn(0f, 1f)
}

/**
 * The current photo, wider and outlined, with three neighbours each side, and the Favourite heart at
 * the right end. An equal space on the left keeps the current photo centred. Neighbours that are
 * favourites carry a small heart. The strip follows the pager as it moves ([position]), so a swipe
 * slides it along under your finger instead of swapping the thumbnails when the page changes.
 */
@Composable
private fun Filmstrip(
    items: List<MediaItem>,
    index: Int,
    position: () -> Float,
    onJump: (Int) -> Unit,
    isFavourite: Boolean,
    onFavourite: () -> Unit,
    colours: ViewerColours,
) {
    val outline = MaterialTheme.colorScheme.primary
    val haptics = LocalHapticFeedback.current
    var pops by remember { mutableIntStateOf(0) }
    val pop = remember { Animatable(1f) }
    LaunchedEffect(pops) {
        if (pops > 0) {
            pop.snapTo(0.7f)
            pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
        }
    }
    val last = (items.size - 1).coerceAtLeast(0).toFloat()
    val latestPosition by rememberUpdatedState(position)
    val pos = remember(last) { { latestPosition().coerceIn(0f, last) } }
    // Only the set of thumbnails recomposes, once per page; their sizes and places follow the
    // swipe in layout and drawing.
    val base by remember(pos) { derivedStateOf { kotlin.math.floor(pos()).toInt() } }
    // A list, not a loop with `continue`: an early `continue` stops Compose moving the keyed
    // thumbnails, so it rebuilt (and reloaded) every one each time the strip moved on a photo.
    val window = remember(base, items) {
        (base - FILMSTRIP_SIDE - 1..base + FILMSTRIP_SIDE + 1).mapNotNull { i -> items.getOrNull(i)?.let { i to it } }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.width(FAVOURITE_SIZE))
        Layout(
            content = {
                window.forEach { (i, item) ->
                    key(item.id) {
                        FilmstripThumb(
                            item = item,
                            distance = { kotlin.math.abs(i - pos()) },
                            outline = outline,
                            enabled = i != index,
                            onClick = { onJump(i) },
                            modifier = Modifier.layoutId(i),
                        )
                    }
                }
            },
            modifier = Modifier.width(FILMSTRIP_WINDOW).height(FILMSTRIP_HEIGHT).clipToBounds(),
        ) { measurables, constraints ->
            val p = pos()
            val current = FILMSTRIP_CURRENT.toPx()
            val other = FILMSTRIP_OTHER.toPx()
            val gap = FILMSTRIP_GAP.toPx()
            val h = FILMSTRIP_HEIGHT.roundToPx()
            val placed = measurables.map { m ->
                val i = m.layoutId as Int
                val w = filmstripWidth(kotlin.math.abs(i - p), current, other).roundToInt().coerceAtLeast(1)
                m.measure(Constraints.fixed(w, h)) to filmstripCentre(i, p, current, other, gap)
            }
            layout(constraints.maxWidth, h) {
                val mid = constraints.maxWidth / 2f
                placed.forEach { (pl, x) -> pl.place((mid + x - pl.width / 2f).roundToInt(), 0) }
            }
        }
        val favContainer = if (isFavourite) MaterialTheme.colorScheme.primaryContainer else colours.pill
        val favContent = if (isFavourite) MaterialTheme.colorScheme.onPrimaryContainer else colours.onPill
        CircleButton(
            if (isFavourite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (isFavourite) "Remove from Favourites" else "Add to Favourites",
            {
                haptics.performHapticFeedback(if (isFavourite) HapticFeedbackType.SegmentTick else HapticFeedbackType.Confirm)
                pops++
                onFavourite()
            },
            favContainer,
            favContent,
            modifier = Modifier
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                .shadow(8.dp, CircleShape, clip = false),
            size = FAVOURITE_SIZE,
        )
    }
}

/** One strip thumbnail. Its fade, outline and favourite badge read [distance] while drawing, so a swipe never recomposes it. */
@Composable
private fun FilmstripThumb(
    item: MediaItem,
    distance: () -> Float,
    outline: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.graphicsLayer { alpha = filmstripAlpha(distance()) }) {
        MediaThumb(
            item,
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    drawContent()
                    val a = 1f - distance().coerceIn(0f, 1f)
                    if (a > 0f) {
                        val stroke = 2.dp.toPx()
                        drawRoundRect(
                            color = outline.copy(alpha = outline.alpha * a),
                            topLeft = Offset(stroke / 2f, stroke / 2f),
                            size = Size(size.width - stroke, size.height - stroke),
                            cornerRadius = CornerRadius(FILMSTRIP_CORNER.toPx() - stroke / 2f),
                            style = Stroke(stroke),
                        )
                    }
                }
                .clickable(enabled = enabled, onClickLabel = "Show this photo", onClick = onClick),
            shape = RoundedCornerShape(FILMSTRIP_CORNER),
            showBadges = false,
            sizePx = 160,
        )
        if (item.isFavorite) {
            Icon(
                Icons.Rounded.Favorite, contentDescription = null, tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(2.dp).size(10.dp)
                    .graphicsLayer { alpha = distance().coerceIn(0f, 1f) },
            )
        }
    }
}

private val FAVOURITE_SIZE = 44.dp
