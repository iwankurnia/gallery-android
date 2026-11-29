package com.iwankurnia.gallery.feature.browse

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.rememberMediaRequester
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.ui.AlbumChooserSheet
import com.iwankurnia.gallery.core.ui.MediaThumb
import com.iwankurnia.gallery.nav.SelectRoute
import com.iwankurnia.gallery.nav.ViewerRoute
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Long-press preview (like iOS Photos): the photo grows out of its tile into a big rounded card
 * over a blurred, dimmed screen, with a context menu under it. Tap the card to open the viewer;
 * tap outside or press Back and it shrinks back into its tile.
 */

/** Where the card and menu go. All values in px of the overlay. */
data class PreviewLayout(val cardLeft: Float, val cardTop: Float, val cardWidth: Float, val cardHeight: Float, val menuTop: Float)

/**
 * Card at ~85% of the width with the photo's own aspect, shrunk if needed so the card and the
 * menu under it fit between the insets; the pair is centred vertically.
 */
fun previewLayout(
    width: Float, height: Float, aspect: Float, menuHeight: Float,
    insetTop: Float, insetBottom: Float, gap: Float, widthFraction: Float = 0.85f,
): PreviewLayout {
    val a = if (aspect.isNaN() || aspect <= 0f) 1f else aspect.coerceIn(0.3f, 3.5f)
    var w = width * widthFraction
    var h = w / a
    val avail = height - insetTop - insetBottom - gap * 3 - menuHeight
    if (h > avail && avail > 0f) { h = avail; w = h * a }
    if (w > width * widthFraction) { w = width * widthFraction; h = w / a }
    val block = h + gap + menuHeight
    val top = max(insetTop + gap, insetTop + (height - insetTop - insetBottom - block) / 2f)
    return PreviewLayout((width - w) / 2f, top, w, h, top + h + gap)
}

/** Shown aspect (width / height), taking the EXIF/MediaStore orientation into account. */
fun displayAspect(width: Int, height: Int, orientation: Int): Float {
    if (width <= 0 || height <= 0) return 1f
    val rotated = orientation == 90 || orientation == 270
    return if (rotated) height.toFloat() / width else width.toFloat() / height
}

/** Hoisted state: which photo is previewed, from which list, and where its tile was. */
internal class PreviewState {
    var item by mutableStateOf<MediaItem?>(null)
        private set
    var source: MediaSource = MediaSource.All
        private set
    var from: Rect = Rect.Zero
        private set
    var thumbPx: Int = 384
        private set
    /** 0 = in the tile, 1 = full preview. Drives blur, scrim, card and menu. */
    val progress = Animatable(0f)
    var closing by mutableStateOf(false)
        internal set

    fun show(item: MediaItem, source: MediaSource, tileBounds: Rect, thumbPx: Int) {
        this.source = source
        this.from = tileBounds
        this.thumbPx = thumbPx
        closing = false
        this.item = item
    }

    internal fun clear() {
        item = null
        closing = false
    }
}

@Composable
internal fun rememberPreviewState(): PreviewState = remember { PreviewState() }

/**
 * Blurs the screen behind an open preview (RenderEffect blur, API 31+). The animated value is read
 * in the layer block, so the screen only redraws per frame; it doesn't recompose.
 */
internal fun Modifier.previewBlur(state: PreviewState): Modifier =
    if (state.item == null) this else this.graphicsLayer {
        val r = 18.dp.toPx() * state.progress.value.coerceIn(0f, 1f)
        renderEffect = if (r > 0.5f) BlurEffect(r, r, TileMode.Clamp) else null
    }

/** Holder for a tile's live coordinates, so its bounds can be read at long-press time. */
internal class TileBounds {
    var coords: LayoutCoordinates? = null
    fun rect(): Rect = coords?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
}

internal fun Modifier.trackBounds(holder: TileBounds): Modifier = onPlaced { holder.coords = it }

@Composable
internal fun PhotoPreviewOverlay(state: PreviewState, nav: NavController) {
    val app = appContainer()
    val context = LocalContext.current
    val requester = rememberMediaRequester()
    val hider = app.vault.rememberHider(requester)
    val scope = rememberCoroutineScope()
    var albumFor by remember { mutableStateOf<MediaItem?>(null) }
    val target = state.item

    albumFor?.let { item ->
        AlbumChooserSheet(listOf(item.id)) { album ->
            albumFor = null
            if (album != null) Toast.makeText(context, "Added to ${album.name}", Toast.LENGTH_SHORT).show()
        }
    }
    if (target == null) return

    val media by app.media.media.collectAsState()
    val live = remember(media, target) { media?.firstOrNull { it.id == target.id } ?: target }

    fun dismiss() {
        if (state.closing) return
        state.closing = true
        scope.launch {
            state.progress.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow))
            state.clear()
        }
    }
    fun closeNow() {
        scope.launch { state.progress.snapTo(0f); state.clear() }
    }
    LaunchedEffect(target) {
        state.progress.snapTo(0f)
        state.progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
    }
    BackHandler { dismiss() }

    val density = LocalDensity.current
    val insetTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val insetBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var origin by remember { mutableStateOf(Rect.Zero) }
    var size by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    val p = state.progress.value
    val menuHeight = 48.dp * 6 + 12.dp + 5.dp

    Box(
        Modifier.fillMaxSize()
            .onPlaced { origin = it.boundsInRoot(); size = androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()) }
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f * p.coerceIn(0f, 1f)))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close preview") { dismiss() },
    ) {
        if (size.width <= 0f) return@Box
        val layout = with(density) {
            previewLayout(
                size.width, size.height, displayAspect(live.width, live.height, live.orientation), menuHeight.toPx(),
                insetTop.toPx(), insetBottom.toPx(), 16.dp.toPx(),
            )
        }
        val end = Rect(layout.cardLeft, layout.cardTop, layout.cardLeft + layout.cardWidth, layout.cardTop + layout.cardHeight)
        val start = if (state.from == Rect.Zero) end.deflate(end.width * 0.3f) else state.from.translate(-origin.left, -origin.top)
        val r = lerp(start, end, p)
        val corner: Dp = (4f + 26f * p.coerceIn(0f, 1f)).dp
        val cardShape = RoundedCornerShape(corner)
        val wDp = with(density) { r.width.toDp() }
        val hDp = with(density) { r.height.toDp() }

        Surface(
            onClick = {
                closeNow()
                nav.navigate(ViewerRoute(state.source.encode(), live.id))
            },
            shape = cardShape,
            shadowElevation = (16f * p.coerceIn(0f, 1f)).dp,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }.size(wDp, hDp),
        ) {
            Box(Modifier.fillMaxSize()) {
                // The tile's own (cached) thumbnail first so nothing flashes, the sharper one over it.
                MediaThumb(live, Modifier.fillMaxSize(), shape = cardShape, showBadges = false, sizePx = state.thumbPx)
                MediaThumb(live, Modifier.fillMaxSize(), shape = cardShape, showBadges = false, sizePx = 1280)
                if (live.isVideo && p > 0.6f && !state.closing) MutedVideo(live, Modifier.fillMaxSize())
            }
        }

        val menuAlpha = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 8.dp,
            modifier = Modifier
                .offset { IntOffset(layout.cardLeft.roundToInt(), layout.menuTop.roundToInt()) }
                .size(width = with(density) { min(layout.cardWidth, 300.dp.toPx()).toDp() }, height = menuHeight)
                .graphicsLayer {
                    alpha = menuAlpha
                    val s = 0.85f + 0.15f * menuAlpha
                    scaleX = s
                    scaleY = s
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                }
                // Swallow taps on the menu's padding so they don't close the preview.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(vertical = 6.dp)) {
                MenuRow("Share", Icons.Rounded.Share) { shareItems(context, listOf(live)); closeNow() }
                MenuRow(if (live.isFavorite) "Remove from favourites" else "Favourite", if (live.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) {
                    scope.launch { requester.favourite(listOf(live), !live.isFavorite) }
                    dismiss()
                }
                MenuRow("Add to album", Icons.Rounded.LibraryAdd) { albumFor = live; closeNow() }
                MenuRow("Select", Icons.Rounded.CheckCircle) {
                    closeNow()
                    nav.navigate(SelectRoute(state.source.encode()))
                    // Offered to the selection screen: it may read this and start with the photo ticked.
                    nav.currentBackStackEntry?.savedStateHandle?.set(PRESELECT_KEY, live.id)
                }
                MenuRow("Hide and encrypt", Icons.Rounded.Lock) {
                    val item = live
                    closeNow()
                    scope.launch {
                        val r = hider.hide(listOf(item), null)
                        (r.message ?: "Hidden and encrypted".takeIf { r.hidden > 0 })?.let { Toast.makeText(context, it, if (r.message != null) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show() }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.outlineVariant)
                MenuRow("Move to Trash", Icons.Rounded.Delete, danger = true) {
                    val item = live
                    closeNow()
                    scope.launch { requester.trash(listOf(item)) }
                }
            }
        }
    }
}

/** savedStateHandle key on the SelectRoute entry: the photo the user long-pressed. */
internal const val PRESELECT_KEY = "select.preselectId"

@Composable
private fun MenuRow(text: String, icon: ImageVector, danger: Boolean = false, onClick: () -> Unit) {
    val colour = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().height(48.dp).clickable(onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = colour)
        Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = colour, maxLines = 1)
    }
}

/** A video looping without sound inside the preview card. */
@Composable
private fun MutedVideo(item: MediaItem, modifier: Modifier) {
    val context = LocalContext.current
    val player = remember(item.id) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(item.uri))
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                this.player = player
            }
        },
        modifier = modifier,
    )
}
