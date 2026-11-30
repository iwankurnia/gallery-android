package com.iwankurnia.gallery.feature.photo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import kotlinx.coroutines.launch
import java.time.ZoneId
import kotlin.math.roundToInt

/** Waits for the live list, then runs the slideshow over its photos (videos are skipped). */
@Composable
internal fun SlideshowRoot(nav: NavController, source: MediaSource, startId: Long) {
    // The slideshow is immersive and looks the same in both modes: white type over the photo's
    // darkened edges. In light mode dark type would land on dark photo edges, so use the dark palette.
    com.iwankurnia.gallery.core.ui.GalleryTheme(com.iwankurnia.gallery.core.data.ThemeMode.DARK) {
        SlideshowContent(nav, source, startId)
    }
}

@Composable
private fun SlideshowContent(nav: NavController, source: MediaSource, startId: Long) {
    val container = appContainer()
    val items by remember(source) { container.resolver.observe(source) }.collectAsState(initial = null)
    val all = items
    if (all == null) {
        Box(Modifier.fillMaxSize().background(viewerBackground()))
        return
    }
    SlideshowContent(nav, all, startId)
}

private fun MediaItem.shownAspect(): Float {
    if (width <= 0 || height <= 0) return 0f
    val rotated = orientation == 90 || orientation == 270
    return if (rotated) height.toFloat() / width else width.toFloat() / height
}

private fun slideRequest(context: android.content.Context, item: MediaItem, w: Int, h: Int, crop: Boolean): ImageRequest =
    ImageRequest.Builder(context)
        .data(item.uri)
        .size(w, h)
        .scale(if (crop) Scale.FILL else Scale.FIT)
        .precision(Precision.INEXACT)
        .memoryCacheKey("slide-${item.id}-${item.dateTaken}-$w-$crop")
        // The viewer's screen-size decode of the same photo, when it has one.
        .placeholderMemoryCacheKey("screen-${item.id}-${item.dateTaken}-${w.coerceAtLeast(512)}")
        .build()

@Composable
private fun SlideshowContent(nav: NavController, all: List<MediaItem>, startId: Long) {
    val context = LocalContext.current
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    val photos = remember(all) { all.filter { !it.isVideo } }

    val owner = LocalLifecycleOwner.current
    var closed by remember { mutableStateOf(false) }
    fun close() {
        if (closed || nav.currentBackStackEntry !== owner) return
        closed = true
        nav.popBackStack()
    }

    if (photos.isEmpty()) {
        LaunchedEffect(Unit) { close() }
        Box(Modifier.fillMaxSize().background(viewerBackground()))
        return
    }

    var currentId by rememberSaveable {
        mutableLongStateOf(SlideshowRules.startId(all.map { it.id }, all.map { it.isVideo }, startId) ?: photos.first().id)
    }
    var index by rememberSaveable { mutableIntStateOf(photos.indexOfFirst { it.id == currentId }.coerceAtLeast(0)) }
    var playing by rememberSaveable { mutableStateOf(true) }
    var seconds by rememberSaveable { mutableIntStateOf(5) }
    var loop by rememberSaveable { mutableStateOf(false) }
    var controls by rememberSaveable { mutableStateOf(true) }
    // Bumped on every jump so the timer restarts even when the index stays the same.
    var cycle by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }
    val seen = remember { IntArray(1) { -1 } }
    val reduced = remember { reducedMotion(context) }
    val latestPhotos by rememberUpdatedState(photos)
    val latestLoop by rememberUpdatedState(loop)
    val latestIndex by rememberUpdatedState(index)

    fun go(to: Int) {
        val list = latestPhotos
        if (to !in list.indices) return
        index = to
        currentId = list[to].id
        cycle++
    }

    // Live list: stay on the same photo, or the one that took its place.
    LaunchedEffect(photos) {
        val i = resolveIndex(photos.map { it.id }, currentId, index) ?: return@LaunchedEffect
        index = i
        currentId = photos[i].id
    }

    LaunchedEffect(cycle, playing, seconds) {
        if (seen[0] != cycle) {
            progress.snapTo(0f)
            seen[0] = cycle
        }
        if (!playing) return@LaunchedEffect
        val remaining = 1f - progress.value
        if (remaining > 0f) {
            progress.animateTo(1f, tween((remaining * seconds * 1000).roundToInt().coerceAtLeast(1), easing = LinearEasing))
        }
        val next = SlideshowRules.next(latestIndex, latestPhotos.size, latestLoop)
        if (next == null) playing = false else go(next)
    }

    val photo = photos[index.coerceIn(0, photos.size - 1)]
    val byId = remember(photos) { photos.associateBy { it.id } }
    val tone = rememberPhotoTone(photo, settings.matchPhoto)
    val colours = rememberViewerColours(tone)
    val place = rememberPlaceName(photo)
    val zone = remember { ZoneId.systemDefault() }
    val use24h = remember { is24Hour(context) }

    SystemBarsHidden(true)
    KeepScreenOn(playing)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(colours.photoBackground)
            .pointerInput(Unit) { detectTapGestures(onTap = { controls = !controls }) },
    ) {
        val w = constraints.maxWidth.coerceAtLeast(1)
        val h = constraints.maxHeight.coerceAtLeast(1)
        val screenAspect = w.toFloat() / h

        // Preload the next photo so the crossfade never waits.
        LaunchedEffect(index, photos) {
            SlideshowRules.next(index, photos.size, loop)?.let { n ->
                val p = photos[n]
                context.imageLoader.enqueue(slideRequest(context, p, w, h, SlideshowRules.cropToFill(p.shownAspect(), screenAspect)))
            }
        }

        Crossfade(targetState = photo.id, animationSpec = tween(if (reduced) 250 else 900), label = "slide") { id ->
            val item = byId[id] ?: return@Crossfade
            val isCurrent = id == photo.id
            val crop = SlideshowRules.cropToFill(item.shownAspect(), screenAspect)
            val drift = remember(id) { SlideshowRules.drift((item.id % 4).toInt(), reduced) }
            val last = remember(id) { FloatArray(1) }
            val request = remember(id, w, h, crop) { slideRequest(context, item, w, h, crop) }
            AsyncImage(
                model = request,
                contentDescription = item.displayName,
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = if (isCurrent) progress.value.also { last[0] = it } else last[0]
                        val s = drift.fromScale + (drift.toScale - drift.fromScale) * p
                        scaleX = s
                        scaleY = s
                        translationX = (drift.fromX + (drift.toX - drift.fromX) * p) * size.width
                        translationY = (drift.fromY + (drift.toY - drift.fromY) * p) * size.height
                    },
            )
        }

        AnimatedVisibility(visible = controls, enter = fadeIn(tween(200)), exit = fadeOut(tween(200)), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to colours.scrim.copy(alpha = 0.5f),
                                0.24f to Color.Transparent,
                                0.58f to Color.Transparent,
                                1f to colours.scrim.copy(alpha = 0.78f),
                            ),
                        ),
                )
                // Top: progress, position and place, close.
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val bar = colours.content
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(bar.copy(alpha = 0.3f))
                            .semantics { contentDescription = "Photo ${index + 1} of ${photos.size}" }
                            .drawBehind {
                                val f = SlideshowRules.overall(index, photos.size, progress.value)
                                drawRoundRect(bar, size = Size(size.width * f, size.height), cornerRadius = CornerRadius(size.height / 2))
                            },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${index + 1} / ${photos.size} · ${place ?: photo.bucketName}",
                            style = MaterialTheme.typography.labelLarge,
                            color = colours.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        CircleButton(Icons.Rounded.Close, "End slideshow", { close() }, colours.circle, colours.content, size = 44.dp, iconSize = 20.dp)
                    }
                }

                // Bottom: big time and date, then the controls.
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .fillMaxWidth()
                        .padding(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    Column(Modifier.padding(horizontal = 24.dp)) {
                        Text(
                            PhotoText.time(photo.dateTaken, zone, use24h),
                            fontSize = 64.sp,
                            lineHeight = 62.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-2).sp,
                            color = colours.content,
                        )
                        Text(
                            PhotoText.fullDate(photo.dateTaken, zone),
                            style = MaterialTheme.typography.titleMedium,
                            color = colours.content,
                        )
                    }
                    // One centred group: previous, play/pause (accent, in the middle), next, then
                    // seconds and loop. Nothing beside it, so it stays in the true centre.
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Surface(shape = CircleShape, color = colours.pill, contentColor = colours.onPill) {
                            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                val clear = Color.Transparent
                                val prev = SlideshowRules.previous(index, photos.size, loop)
                                val next = SlideshowRules.next(index, photos.size, loop)
                                CircleButton(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous photo", { prev?.let(::go) },
                                    clear, colours.onPill, size = 48.dp, enabled = prev != null,
                                )
                                CircleButton(
                                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    if (playing) "Pause" else "Play",
                                    {
                                        if (!playing && progress.value >= 1f) {
                                            go(SlideshowRules.next(index, photos.size, loop) ?: 0)
                                        }
                                        playing = !playing
                                    },
                                    colours.accent, colours.onAccent, size = 56.dp, iconSize = 26.dp,
                                )
                                CircleButton(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next photo", { next?.let(::go) },
                                    clear, colours.onPill, size = 48.dp, enabled = next != null,
                                )
                                PillToggle("$seconds s", selected = false, colours = colours, description = "Seconds per photo: $seconds") {
                                    seconds = SlideshowRules.nextSeconds(seconds)
                                }
                                PillToggle("Loop", selected = loop, colours = colours, description = if (loop) "Loop is on" else "Loop is off") {
                                    loop = !loop
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PillToggle(text: String, selected: Boolean, colours: ViewerColours, description: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) scheme.secondaryContainer else Color.Transparent,
        contentColor = if (selected) scheme.onSecondaryContainer else colours.onPill,
        modifier = Modifier.height(52.dp).semantics { contentDescription = description },
    ) {
        Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}
