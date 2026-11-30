package com.iwankurnia.gallery.feature.photo

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.ExifReader
import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.PILL_HEIGHT
import com.iwankurnia.gallery.core.ui.LocalIsDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Colours for everything drawn over a photo. Theme roles unless "Match the photo on screen" is on. */
@Immutable
internal data class ViewerColours(
    /** Gradient colour behind the top and bottom chrome. */
    val scrim: Color,
    /** Text and icons straight over the photo. */
    val content: Color,
    val contentSoft: Color,
    /** Round buttons and the title pill straight over the photo. */
    val circle: Color,
    /** The floating toolbar pill. */
    val pill: Color,
    val onPill: Color,
    /** The round Edit / Play button. */
    val accent: Color,
    val onAccent: Color,
    /** Behind letterboxed photos. */
    val photoBackground: Color,
)

/** Two colours read from the photo with Palette (ARGB). */
@Immutable
internal data class PhotoTone(val muted: Int, val vibrant: Int)

@Composable
internal fun viewerBackground(): Color = MaterialTheme.colorScheme.surfaceContainerLowest

@Composable
internal fun rememberViewerColours(tone: PhotoTone?): ViewerColours {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    val basePill = scheme.surfaceContainerHigh.copy(alpha = 0.92f)
    val pillTarget: Color
    val onPillTarget: Color
    val accentTarget: Color
    val onAccentTarget: Color
    if (tone != null) {
        val pillArgb = ToneMath.toneForTheme(tone.muted, dark)
        pillTarget = Color(pillArgb).copy(alpha = 0.92f)
        onPillTarget = if (ToneMath.wantsDarkContent(pillArgb)) Color.Black.copy(alpha = 0.87f) else Color.White
        accentTarget = Color(tone.vibrant)
        onAccentTarget = if (ToneMath.wantsDarkContent(tone.vibrant)) Color.Black.copy(alpha = 0.87f) else Color.White
    } else {
        pillTarget = basePill
        onPillTarget = scheme.onSurface
        accentTarget = scheme.primary
        onAccentTarget = scheme.onPrimary
    }
    val pill by animateColorAsState(pillTarget, tween(400), label = "pill")
    val onPill by animateColorAsState(onPillTarget, tween(400), label = "onPill")
    val accent by animateColorAsState(accentTarget, tween(400), label = "accent")
    val onAccent by animateColorAsState(onAccentTarget, tween(400), label = "onAccent")
    return ViewerColours(
        scrim = scheme.surface,
        content = scheme.onSurface,
        contentSoft = scheme.onSurface.copy(alpha = 0.78f),
        // The bottom toolbar's tone: firm enough to read over busy photos (screenshots, text) and
        // still visible over the plain background around a letterboxed photo.
        circle = scheme.surfaceContainerHigh.copy(alpha = 0.9f),
        pill = pill,
        onPill = onPill,
        accent = accent,
        onAccent = onAccent,
        photoBackground = viewerBackground(),
    )
}

/** Palette colours of [item] when [enabled], else null. Reads a 96 px copy, so it is cheap. */
@Composable
internal fun rememberPhotoTone(item: MediaItem?, enabled: Boolean): PhotoTone? {
    val context = LocalContext.current
    var tone by remember { mutableStateOf<Pair<Long, PhotoTone?>?>(null) }
    LaunchedEffect(item?.id, enabled) {
        if (!enabled || item == null) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(item.uri).size(96).allowHardware(false)
            .memoryCacheKey("tone-${item.id}-${item.dateTaken}").build()
        val result = context.imageLoader.execute(request)
        val bitmap = (result as? SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
        val palette = withContext(Dispatchers.Default) { runCatching { Palette.from(bitmap).generate() }.getOrNull() }
            ?: return@LaunchedEffect
        val dominant = palette.getDominantColor(0xFF808080.toInt())
        tone = item.id to PhotoTone(
            muted = palette.getDarkMutedColor(palette.getMutedColor(dominant)),
            vibrant = palette.getVibrantColor(palette.getLightVibrantColor(dominant)),
        )
    }
    if (!enabled || item == null) return null
    // Keep the last colour while the next one loads, so the toolbar doesn't flash.
    return tone?.second
}

/** "Kota Tua, Jakarta" for [item] when it has a GPS position and place names are on; else null. */
@Composable
internal fun rememberPlaceName(item: MediaItem?): String? {
    val container = appContainer()
    val context = LocalContext.current
    val online by remember { container.settings.settings }.collectAsState()
    var place by remember { mutableStateOf<Pair<Long, String?>?>(null) }
    LaunchedEffect(item?.id, online.online) {
        if (item == null) return@LaunchedEffect
        val loc: LatLon? = container.locations.locations.value[item.id]
            ?: if (item.isVideo) null else ExifReader.read(context, item.uri)?.location
        val name = loc?.let { container.places.cached(it) ?: container.places.name(it) }
        place = item.id to name
    }
    return place?.takeIf { it.first == item?.id }?.second
}

internal fun is24Hour(context: Context): Boolean = DateFormat.is24HourFormat(context)

internal fun reducedMotion(context: Context): Boolean =
    runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
        .getOrDefault(false)

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Hides the status and navigation bars while [hidden]; a swipe from the edge shows them for a moment. */
@Composable
internal fun SystemBarsHidden(hidden: Boolean) {
    val view = LocalView.current
    DisposableEffect(hidden) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        // Screens overlap during a navigation transition (viewer -> slideshow), and the one leaving
        // is disposed last. Count who wants the bars hidden, so a leaving screen can't undo the
        // arriving screen's choice.
        if (hidden) BarHiders.count++
        BarHiders.apply(controller)
        onDispose {
            if (hidden) BarHiders.count--
            BarHiders.apply(controller)
        }
    }
}

/**
 * Turns the system back swipe off while on screen: hides the navigation bar (a swipe up from the
 * bottom shows it for a moment) and excludes the whole screen from system gestures. Android only
 * honours more than 200 dp of exclusion per edge while the navigation bar is hidden this way, so
 * the two go together. Back still works from the screen's own Back button.
 */
@Composable
internal fun Modifier.noSystemBackGesture(): Modifier {
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        BarHiders.navCount++
        BarHiders.apply(controller)
        onDispose {
            BarHiders.navCount--
            BarHiders.apply(controller)
        }
    }
    return this.systemGestureExclusion()
}

private object BarHiders {
    /** Screens that want both bars hidden. */
    var count = 0
    /** Screens that want the navigation bar hidden (the status bar may show). */
    var navCount = 0
    fun apply(controller: WindowInsetsControllerCompat?) {
        controller ?: return
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (count > 0) controller.hide(WindowInsetsCompat.Type.statusBars()) else controller.show(WindowInsetsCompat.Type.statusBars())
        if (count > 0 || navCount > 0) controller.hide(WindowInsetsCompat.Type.navigationBars())
        else controller.show(WindowInsetsCompat.Type.navigationBars())
    }
}

/** Keeps the screen awake while [on]. */
@Composable
internal fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

/** A round icon button in the given colours (every button is a circle or a pill). */
@Composable
internal fun CircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    size: Dp = PILL_HEIGHT,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.size(size),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = container, contentColor = content,
            disabledContainerColor = container, disabledContentColor = content.copy(alpha = 0.4f),
        ),
    ) { Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(iconSize)) }
}
