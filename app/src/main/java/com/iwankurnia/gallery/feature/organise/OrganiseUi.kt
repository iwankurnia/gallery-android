package com.iwankurnia.gallery.feature.organise

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iwankurnia.gallery.core.ui.PILL_HEIGHT
import com.iwankurnia.gallery.core.ui.Cookie9
import kotlinx.coroutines.delay

/**
 * Haptics shared by every selection surface. Compose's LocalHapticFeedback goes through
 * View.performHapticFeedback, so the system "touch feedback" setting is respected.
 */
internal class SelectionHaptics(private val h: HapticFeedback) {
    /** One tile selected or deselected, or the glide range moved by a tile. */
    fun tick() = h.performHapticFeedback(HapticFeedbackType.SegmentTick)
    /** A glide or long-press selection starts. */
    fun start() = h.performHapticFeedback(HapticFeedbackType.LongPress)
    /** Select all / Select none / Clear. */
    fun confirm() = h.performHapticFeedback(HapticFeedbackType.Confirm)
    /** Confirming something that cannot be undone (Delete for good, Empty trash). */
    fun reject() = h.performHapticFeedback(HapticFeedbackType.Reject)
}

@Composable
internal fun rememberSelectionHaptics(): SelectionHaptics {
    val h = LocalHapticFeedback.current
    return remember(h) { SelectionHaptics(h) }
}

/** A [PILL_HEIGHT] text pill for the top row (Cancel, Select all, Lock now). */
@Composable
internal fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(onClick = onClick, shape = CircleShape, color = container, contentColor = content, modifier = modifier.height(PILL_HEIGHT)) {
        Row(
            Modifier.padding(start = if (icon != null) 12.dp else 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** One action inside the floating pill: icon + short label, 48 dp tall, fully rounded. */
@Composable
internal fun RowScope.PillAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    container: Color = Color.Transparent,
    content: Color = MaterialTheme.colorScheme.onSurface,
    /** True: share the pill's width with its siblings (full-width bars). False: wrap the content (centred pills). */
    fill: Boolean = true,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = container,
        contentColor = content,
        modifier = (if (fill) Modifier.weight(1f) else Modifier).height(48.dp).alpha(if (enabled) 1f else 0.45f),
    ) {
        Row(
            Modifier.padding(horizontal = if (fill) 10.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A big full-width pill (Add 3, Hide 3, Unlock with fingerprint). */
@Composable
internal fun BigPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary,
    height: Dp = 60.dp,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (enabled) container else scheme.surfaceContainerHigh,
        contentColor = if (enabled) content else scheme.onSurfaceVariant,
        shadowElevation = if (enabled) 6.dp else 0.dp,
        modifier = modifier.fillMaxWidth().height(height),
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/** The selection count in the signature nine-lobe cookie; the number rolls when it changes. */
@Composable
internal fun CountCookie(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.size(64.dp).background(MaterialTheme.colorScheme.primary, Cookie9),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                val up = targetState > initialState
                (slideInVertically { if (up) it else -it } + fadeIn()) togetherWith (slideOutVertically { if (up) -it else it } + fadeOut())
            },
            label = "count",
        ) { n ->
            Text(
                "%,d".format(n),
                style = if (n >= 1000) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** Cookie with the count, a title and a hint line: the head of every selection screen. */
@Composable
internal fun SelectHeader(count: Int, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Row(modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CountCookie(count)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Surface-coloured fade behind the fixed top row so the grid reads under it. */
@Composable
internal fun TopScrim(modifier: Modifier = Modifier, height: Dp) {
    val bg = MaterialTheme.colorScheme.surface
    Box(modifier.fillMaxWidth().height(height).background(Brush.verticalGradient(0f to bg, 0.7f to bg.copy(alpha = 0.92f), 1f to bg.copy(alpha = 0f))))
}

/** Blocks the screen with a spinner while a slow job (hide, unhide, share) runs. */
@Composable
internal fun BusyOverlay(text: String) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.padding(horizontal = 28.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                Text(text, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** A short message pill near the bottom that goes away on its own. */
@Composable
internal fun MessagePill(message: String?, onGone: () -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(message) {
        if (message != null) {
            delay(3200)
            onGone()
        }
    }
    AnimatedVisibility(message != null, modifier = modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            modifier = Modifier.padding(horizontal = 16.dp).shadow(8.dp, RoundedCornerShape(20.dp), clip = false),
        ) {
            Text(message.orEmpty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
        }
    }
}

/**
 * Insets of the whole screen, for grids that scroll under the fixed top row and bottom pill. The
 * photos run edge to edge (his pick, 2026-11-30), so headers and text inside add GRID_SIDE themselves.
 */
@Composable
internal fun gridPadding(top: Dp, bottom: Dp): androidx.compose.foundation.layout.PaddingValues {
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val dir = LocalLayoutDirection.current
    return androidx.compose.foundation.layout.PaddingValues(
        start = safe.calculateStartPadding(dir),
        end = safe.calculateEndPadding(dir),
        top = safe.calculateTopPadding() + top,
        bottom = safe.calculateBottomPadding() + bottom,
    )
}

/** Biggest share sent in one go (Android's binder limit breaks a few hundred URIs); the same as browse's. */
internal const val MAX_SHARE = 200

/** What to say instead of sharing more than [MAX_SHARE]; the words browse's share sheet uses. */
internal const val TOO_MANY_TO_SHARE = "Too many to share at once. Choose up to $MAX_SHARE."

/** Whether [count] items can go to the share sheet in one go. */
internal fun canShare(count: Int): Boolean = count in 1..MAX_SHARE

/**
 * Opens the system share sheet for content URIs (one: ACTION_SEND, more: ACTION_SEND_MULTIPLE).
 * Returns false without launching for none or more than [MAX_SHARE]; callers check [canShare] first
 * to say why.
 */
internal fun shareUris(context: Context, uris: List<Uri>, mimeTypes: List<String>): Boolean {
    if (!canShare(uris.size)) return false
    val type = when {
        mimeTypes.all { it.startsWith("image/") } -> if (mimeTypes.distinct().size == 1) mimeTypes.first() else "image/*"
        mimeTypes.all { it.startsWith("video/") } -> if (mimeTypes.distinct().size == 1) mimeTypes.first() else "video/*"
        else -> "*/*"
    }
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    send.type = type
    send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
    return true
}

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
