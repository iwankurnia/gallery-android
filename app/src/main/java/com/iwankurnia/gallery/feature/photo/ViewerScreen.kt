package com.iwankurnia.gallery.feature.photo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.exoplayer.ExoPlayer
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.rememberMediaRequester
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.ui.AlbumChooserSheet
import com.iwankurnia.gallery.nav.EditorRoute
import com.iwankurnia.gallery.nav.SlideshowRoute
import com.iwankurnia.gallery.nav.TrashRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId
import kotlin.math.min
import kotlin.math.roundToInt

/** Waits for the live list, then shows the viewer. */
@Composable
internal fun ViewerRoot(nav: NavController, source: MediaSource, startId: Long) {
    val container = appContainer()
    val items by remember(source) { container.resolver.observe(source) }.collectAsState(initial = null)
    val list = items
    if (list == null) {
        Box(Modifier.fillMaxSize().background(viewerBackground()))
        return
    }
    ViewerContent(nav, source, list, startId)
}

@Composable
private fun ViewerContent(nav: NavController, source: MediaSource, list: List<MediaItem>, startId: Long) {
    val context = LocalContext.current
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val requester = rememberMediaRequester()
    val hider = container.vault.rememberHider(requester)
    val settings by container.settings.settings.collectAsState()

    // Pop exactly once, and only while this viewer is the top screen.
    val owner = LocalLifecycleOwner.current
    var closed by remember { mutableStateOf(false) }
    fun close(): Boolean {
        if (closed || nav.currentBackStackEntry !== owner) return false
        closed = true
        nav.popBackStack()
        return true
    }

    var currentId by rememberSaveable { mutableLongStateOf(startId) }
    val latest = rememberUpdatedState(list)
    val initialPage = remember { list.indexOfFirst { it.id == currentId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = initialPage) { latest.value.size }

    var chrome by rememberSaveable { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var infoOpen by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var albumFor by remember { mutableStateOf<MediaItem?>(null) }
    var copyFor by remember { mutableStateOf<MediaItem?>(null) }
    var renameFor by remember { mutableStateOf<MediaItem?>(null) }
    var banner by remember { mutableStateOf<Banner?>(null) }
    var pendingJump by remember { mutableStateOf<Long?>(null) }
    var favOverride by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }
    var player by remember { mutableStateOf<Pair<Long, ExoPlayer>?>(null) }

    // The list is live: keep showing the same item, or its neighbour when it went away.
    LaunchedEffect(list) {
        favOverride?.let { (id, fav) -> if (list.firstOrNull { it.id == id }?.isFavorite == fav) favOverride = null }
        pendingJump?.let { jump -> if (list.any { it.id == jump }) { currentId = jump; pendingJump = null } }
        val idx = resolveIndex(list.map { it.id }, currentId, pager.currentPage) ?: return@LaunchedEffect
        currentId = list[idx].id
        if (idx != pager.currentPage) pager.scrollToPage(idx)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { p -> latest.value.getOrNull(p)?.let { currentId = it.id } }
    }
    // Tell the screen underneath which photo this is, so going back lands on it.
    LaunchedEffect(currentId) {
        nav.previousBackStackEntry?.savedStateHandle?.set(com.iwankurnia.gallery.core.data.VIEWER_LAST_ID, currentId)
    }
    // Nothing left to show: go back (but give Undo its chance first).
    LaunchedEffect(list.isEmpty(), banner?.undo, pendingJump) {
        if (list.isEmpty() && banner?.undo == null && pendingJump == null) close()
    }
    LaunchedEffect(pendingJump) { if (pendingJump != null) { delay(3000); pendingJump = null } }
    LaunchedEffect(banner) {
        val b = banner ?: return@LaunchedEffect
        delay(if (b.undo != null) 6000 else 2800)
        if (banner == b) banner = null
    }

    val index = pager.currentPage.coerceIn(0, (list.size - 1).coerceAtLeast(0))
    val current = list.getOrNull(index)
    LaunchedEffect(index) { zoomed = false; menuOpen = false }

    val tone = rememberPhotoTone(current, settings.matchPhoto)
    val colours = rememberViewerColours(tone)
    val place = rememberPlaceName(current)
    val zone = remember { ZoneId.systemDefault() }
    val now = remember { System.currentTimeMillis() }
    val use24h = remember { is24Hour(context) }

    SystemBarsHidden(!chrome && !infoOpen)

    val toggleChrome = { chrome = !chrome; menuOpen = false }
    val isFavourite = current?.let { c -> favOverride?.takeIf { it.first == c.id }?.second ?: c.isFavorite } ?: false

    fun toggleFavourite() {
        val item = current ?: return
        val target = !isFavourite
        favOverride = item.id to target
        scope.launch { if (!requester.favourite(listOf(item), target)) favOverride = null }
    }
    fun trash() {
        val item = current ?: return
        scope.launch { if (requester.trash(listOf(item))) banner = Banner("Moved to Trash", undo = item, openTrash = true) }
    }
    fun undoTrash(item: MediaItem) {
        scope.launch {
            if (requester.trash(listOf(item), trash = false)) pendingJump = item.id
            banner = null
        }
    }

    // Drag state: down to close, up for details. (No edge peek: the system back swipe is off in the
    // viewer, and a peek could only ever reveal a blank page, never the grid underneath.)
    var dragPx by remember { mutableFloatStateOf(0f) }
    // Two fingers on a photo: a zoom, so the pager must not turn the page.
    var multiTouch by remember { mutableStateOf(false) }
    val springs = remember { arrayOfNulls<Job>(1) }
    fun springBack() {
        springs[0]?.cancel()
        springs[0] = scope.launch { animate(dragPx, 0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f)) { v, _ -> dragPx = v } }
    }
    val lift by animateFloatAsState(if (infoOpen) 1f else 0f, label = "lift")

    BoxWithConstraints(Modifier.fillMaxSize().noSystemBackGesture()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()

        // Read only inside layer lambdas, so a swipe redraws without recomposing the viewer.
        fun progressNow() = DragRules.dismissProgress(dragPx.coerceAtLeast(0f), heightPx)
        fun chromeAlphaNow() = 1f - (progressNow() * 4f).coerceAtMost(1f)

        // Underneath: the previous screen's tone, shown as the viewer slides or fades away.
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))

        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - progressNow() }.background(colours.photoBackground))

            HorizontalPager(
                state = pager,
                key = { latest.value.getOrNull(it)?.id ?: (-1L - it) },
                beyondViewportPageCount = 1,
                pageSpacing = 16.dp,
                userScrollEnabled = !zoomed && !multiTouch,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(zoomed, multiTouch) {
                        if (zoomed || multiTouch) return@pointerInput
                        val tracker = VelocityTracker()
                        val band = 120.dp.toPx()
                        val fling = 1100.dp.toPx()
                        var raw = 0f
                        detectVerticalDragGestures(
                            onDragStart = {
                                springs[0]?.cancel()
                                tracker.resetTracking()
                                raw = dragPx
                            },
                            onDragEnd = {
                                val v = tracker.calculateVelocity().y
                                when {
                                    raw > 0f && DragRules.shouldDismiss(raw, v, size.height.toFloat(), fling) -> if (!close()) springBack()
                                    raw < 0f && DragRules.shouldOpenInfo(-raw, -v, 72.dp.toPx(), fling) -> {
                                        if (latest.value.isNotEmpty()) infoOpen = true
                                        springBack()
                                    }
                                    else -> springBack()
                                }
                            },
                            onDragCancel = { springBack() },
                            onVerticalDrag = { change, dy ->
                                tracker.addPosition(change.uptimeMillis, change.position)
                                change.consume()
                                raw += dy
                                dragPx = if (raw >= 0f) raw else DragRules.rubberBand(raw, band)
                            },
                        )
                    }
                    .graphicsLayer {
                        translationY = dragPx - lift * heightPx * 0.22f
                        val s = DragRules.dismissScale(progressNow())
                        scaleX = s
                        scaleY = s
                    },
            ) { page ->
                val item = latest.value.getOrNull(page) ?: return@HorizontalPager
                if (item.isVideo) {
                    VideoPage(
                        item = item,
                        active = page == pager.settledPage && !closed,
                        onTap = toggleChrome,
                        onPlayer = { id, p -> player = if (p != null) id to p else player?.takeUnless { it.first == id } },
                    )
                } else {
                    ZoomablePhoto(
                        item = item,
                        isCurrent = page == pager.currentPage,
                        onTap = toggleChrome,
                        onZoomChanged = { zoomed = it },
                        onMultiTouch = { on ->
                            multiTouch = on
                            // A first finger may already have nudged the page: put it back.
                            if (on && pager.currentPageOffsetFraction != 0f) scope.launch { pager.animateScrollToPage(pager.settledPage) }
                        },
                    )
                }
            }

            if (current != null) {
                AnimatedVisibility(
                    visible = chrome,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.align(Alignment.TopCenter).graphicsLayer { alpha = chromeAlphaNow() },
                ) {
                    ViewerTopBar(
                        title = PhotoText.dayLabel(current.dateTaken, now, zone),
                        subtitle = "${PhotoText.time(current.dateTaken, zone, use24h)} · ${place ?: current.bucketName}",
                        colours = colours,
                        onBack = { close() },
                        menuOpen = menuOpen,
                        onMenu = { menuOpen = it },
                        menu = {
                            ViewerMenuItems(
                                isVideo = current.isVideo,
                                onAddToAlbum = { menuOpen = false; albumFor = current },
                                onHide = {
                                    menuOpen = false
                                    val item = current
                                    scope.launch {
                                        val r = hider.hide(listOf(item), null)
                                        (r.message ?: "Hidden and encrypted".takeIf { r.hidden > 0 })?.let { banner = Banner(it) }
                                    }
                                },
                                onCopy = { menuOpen = false; copyFor = current },
                                onRename = { menuOpen = false; renameFor = current },
                                onWallpaper = { menuOpen = false; PhotoActions.setAsWallpaper(context, current) },
                                onSlideshow = { menuOpen = false; nav.navigate(SlideshowRoute(source.encode(), current.id)) },
                            )
                        },
                    )
                }

                val activePlayer = player?.takeIf { it.first == current.id }?.second
                var videoSpacePx by remember { mutableFloatStateOf(0f) }
                AnimatedVisibility(
                    visible = chrome,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = chromeAlphaNow() },
                ) {
                    ViewerBottomBar(
                        items = list,
                        index = index,
                        colours = colours,
                        isFavourite = isFavourite,
                        onJump = { i -> scope.launch { pager.animateScrollToPage(i) } },
                        onShare = { PhotoActions.share(context, current) },
                        onFavourite = { toggleFavourite() },
                        onDetails = { infoOpen = true },
                        onTrash = { trash() },
                        onEdit = { nav.navigate(EditorRoute(current.id)) },
                        videoSpace = current.isVideo && activePlayer != null,
                        onVideoSpace = { videoSpacePx = it },
                        position = { pager.currentPage + pager.currentPageOffsetFraction },
                    )
                }
                // Video controls stay on screen in full view too: they sit in the bottom bar's space
                // while the chrome shows and slide down to the edge when it hides.
                if (current.isVideo && activePlayer != null) {
                    val withChrome = with(density) { videoSpacePx.toDp() }
                    val lift by animateDpAsState(if (chrome && videoSpacePx > 0f) withChrome else 24.dp, label = "videoControls")
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = lift)
                            .graphicsLayer { alpha = chromeAlphaNow() },
                        contentAlignment = Alignment.Center,
                    ) {
                        VideoControls(activePlayer, current.durationMs, colours)
                    }
                }
            }
        }

        val bannerLift by animateDpAsState(
            when {
                !chrome && current?.isVideo == true && player != null -> 24.dp + VIDEO_CONTROLS_HEIGHT + 12.dp
                !chrome -> 24.dp
                current?.isVideo == true && player != null -> 160.dp
                else -> 96.dp
            },
            label = "bannerLift",
        )
        AnimatedVisibility(
            visible = banner != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 16.dp, end = 16.dp, bottom = bannerLift),
        ) {
            // Keeps the last banner drawn while it fades out.
            val shown = remember { arrayOfNulls<Banner>(1) }
            banner?.let { shown[0] = it }
            shown[0]?.let { b ->
                BannerPill(
                    banner = b,
                    onUndo = { b.undo?.let(::undoTrash) },
                    onOpenTrash = { banner = null; nav.navigate(TrashRoute) },
                )
            }
        }
    }

    if (infoOpen && current != null) {
        InfoSheet(current, requester, onDismiss = { infoOpen = false }, onMessage = { banner = Banner(it) })
    }
    albumFor?.let { item ->
        AlbumChooserSheet(listOf(item.id)) { album ->
            albumFor = null
            if (album != null) banner = Banner("Added to ${album.name}")
        }
    }
    copyFor?.let { item ->
        CopyToFolderSheet(
            item = item,
            onPick = { bucket ->
                copyFor = null
                scope.launch {
                    val ok = PhotoActions.copyToFolder(context, item, bucket.relativePath)
                    banner = Banner(if (ok) "Copied to ${bucket.name}" else "Couldn't copy to ${bucket.name}")
                }
            },
            onDismiss = { copyFor = null },
        )
    }
    renameFor?.let { item ->
        RenameDialog(
            item = item,
            onRename = { name ->
                renameFor = null
                scope.launch {
                    if (!requester.write(listOf(item))) return@launch
                    banner = Banner(if (PhotoActions.rename(context, item, name)) "Renamed to $name" else "Couldn't rename this file")
                }
            },
            onDismiss = { renameFor = null },
        )
    }
}
