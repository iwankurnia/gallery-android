package com.iwankurnia.gallery.feature.photo

import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.alpha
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
            .heightIn(min = 48.dp)
            .background(colours.circle, RoundedCornerShape(percent = 50))
            .padding(horizontal = 18.dp, vertical = 6.dp),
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
            Filmstrip(items, index, onJump, isFavourite, onFavourite, colours)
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
                        size = 60.dp, iconSize = 24.dp,
                    )
                }
            }
        }
    }
}

// Three each side leaves room for the heart and its balancing space on a 360 dp phone.
private const val FILMSTRIP_SIDE = 3

/**
 * The current photo, wider and outlined, with four neighbours each side, and the Favourite heart at
 * the right end. An equal space on the left keeps the current photo centred. Neighbours that are
 * favourites carry a small heart.
 */
@Composable
private fun Filmstrip(
    items: List<MediaItem>,
    index: Int,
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
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.width(FAVOURITE_SIZE))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            for (d in -FILMSTRIP_SIDE..FILMSTRIP_SIDE) {
                val i = index + d
                val item = items.getOrNull(i)
                if (item == null) {
                    Spacer(Modifier.width(30.dp).height(44.dp))
                    continue
                }
                key(item.id) {
                    val current = d == 0
                    val width by animateDpAsState(if (current) 52.dp else 30.dp, label = "thumbWidth")
                    val fade by animateFloatAsState(if (current) 1f else 0.8f, label = "thumbAlpha")
                    val shape = RoundedCornerShape(if (current) 10.dp else 8.dp)
                    Box {
                        MediaThumb(
                            item,
                            Modifier
                                .width(width)
                                .height(44.dp)
                                .alpha(fade)
                                .then(if (current) Modifier.border(2.dp, outline, shape) else Modifier)
                                .clickable(enabled = !current, onClickLabel = "Show this photo") { onJump(i) },
                            shape = shape,
                            showBadges = false,
                            sizePx = 160,
                        )
                        if (!current && item.isFavorite) {
                            Icon(
                                Icons.Rounded.Favorite, contentDescription = null, tint = Color.White,
                                modifier = Modifier.align(Alignment.BottomStart).padding(2.dp).size(10.dp),
                            )
                        }
                    }
                }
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

private val FAVOURITE_SIZE = 44.dp
