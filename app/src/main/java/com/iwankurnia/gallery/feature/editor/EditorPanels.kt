package com.iwankurnia.gallery.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.Deblur
import androidx.compose.material.icons.rounded.Details
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Exposure
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.Lens
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PanoramaFishEye
import androidx.compose.material.icons.rounded.Rotate90DegreesCcw
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material.icons.rounded.Vignette
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

fun Adjust.icon(): ImageVector = when (this) {
    Adjust.EXPOSURE -> Icons.Rounded.Exposure
    Adjust.BRILLIANCE -> Icons.Rounded.AutoAwesome
    Adjust.HIGHLIGHTS -> Icons.Rounded.WbSunny
    Adjust.SHADOWS -> Icons.Rounded.Tonality
    Adjust.CONTRAST -> Icons.Rounded.Contrast
    Adjust.BRIGHTNESS -> Icons.Rounded.Brightness6
    Adjust.BLACK_POINT -> Icons.Rounded.Lens
    Adjust.SATURATION -> Icons.Rounded.WaterDrop
    Adjust.VIBRANCE -> Icons.Rounded.Palette
    Adjust.WARMTH -> Icons.Rounded.Thermostat
    Adjust.TINT -> Icons.Rounded.FormatColorFill
    Adjust.SHARPNESS -> Icons.Rounded.Details
    Adjust.DEFINITION -> Icons.Rounded.Deblur
    Adjust.NOISE_REDUCTION -> Icons.Rounded.BlurOn
    Adjust.VIGNETTE -> Icons.Rounded.Vignette
}

fun Pen.icon(): ImageVector = when (this) {
    Pen.PEN -> Icons.Rounded.Create
    Pen.HIGHLIGHTER -> Icons.Rounded.Highlight
    Pen.PENCIL -> Icons.Rounded.Edit
    Pen.ERASER -> Icons.Rounded.AutoFixOff
    Pen.ARROW -> Icons.AutoMirrored.Rounded.CallMade
    Pen.RECTANGLE -> Icons.Rounded.CheckBoxOutlineBlank
    Pen.ELLIPSE -> Icons.Rounded.PanoramaFishEye
    Pen.TEXT -> Icons.Rounded.TextFields
    Pen.BLUR -> Icons.Rounded.GridOn
}

internal fun formatSigned(v: Float): String {
    val i = v.roundToInt()
    return if (i > 0) "+$i" else i.toString()
}

/**
 * The editor's thick slider. Drags are relative (fine control, like iOS): touching it does not
 * jump the value. [onStart]/[onEnd] bracket a drag so it is one undo step.
 */
@Composable
fun ThickSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onStart: () -> Unit,
    onChange: (Float) -> Unit,
    onEnd: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val current by rememberUpdatedState(value)
    // The gesture outlives recompositions (it is keyed on enabled/range only), so it must call
    // the latest callbacks: switching tools changes what onChange edits.
    val start by rememberUpdatedState(onStart)
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onEnd)
    val haptics = LocalHapticFeedback.current
    val bipolar = range.start < 0f
    val primary = MaterialTheme.colorScheme.primary
    val negative = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val halo = MaterialTheme.colorScheme.surface
    val tick = MaterialTheme.colorScheme.outline
    Canvas(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .semantics {
                contentDescription = label
                stateDescription = formatSigned(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value, range, steps = 0)
                if (enabled) {
                    setProgress { target ->
                        start()
                        change(target.coerceIn(range.start, range.endInclusive).roundToInt().toFloat())
                        finish()
                        true
                    }
                }
            }
            .pointerInput(enabled, range) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    start()
                    var v = current
                    val span = range.endInclusive - range.start
                    horizontalDrag(down.id) { event ->
                        val dx = event.positionChange().x
                        event.consume()
                        val before = v
                        v = (v + dx / size.width * span * 1.15f).coerceIn(range.start, range.endInclusive)
                        val rounded = v.roundToInt().toFloat()
                        if (bipolar && kotlin.math.sign(before) != kotlin.math.sign(v)) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        // Snap gently to zero.
                        change(if (bipolar && abs(v) < span * 0.012f) 0f else rounded)
                    }
                    finish()
                }
            },
    ) {
        val h = 16.dp.toPx()
        val cy = size.height / 2
        val alpha = if (enabled) 1f else 0.4f
        drawRoundRect(track.copy(alpha = track.alpha * alpha), Offset(0f, cy - h / 2), Size(size.width, h), CornerRadius(h / 2))
        val frac = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        val x = frac * size.width
        val zeroFrac = if (bipolar) ((0f - range.start) / (range.endInclusive - range.start)) else 0f
        val zx = zeroFrac * size.width
        val fill = (if (value < 0f) negative else primary).copy(alpha = 0.45f * alpha)
        if (abs(x - zx) > 0.5f) {
            drawRoundRect(fill, Offset(minOf(x, zx), cy - h / 2), Size(abs(x - zx), h), CornerRadius(h / 2))
        }
        if (bipolar) drawLine(tick, Offset(zx, cy - h / 2 + 3.dp.toPx()), Offset(zx, cy + h / 2 - 3.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        val tw = 6.dp.toPx()
        val th = 40.dp.toPx()
        val tx = x.coerceIn(tw / 2 + 4.dp.toPx(), size.width - tw / 2 - 4.dp.toPx())
        drawRoundRect(halo, Offset(tx - tw / 2 - 4.dp.toPx(), cy - th / 2 - 2.dp.toPx()), Size(tw + 8.dp.toPx(), th + 4.dp.toPx()), CornerRadius(7.dp.toPx()))
        drawRoundRect((if (value < 0f) negative else primary).copy(alpha = alpha), Offset(tx - tw / 2, cy - th / 2), Size(tw, th), CornerRadius(tw / 2))
    }
}

/** A labelled slider row: name on the left, value on the right (tap to reset). */
@Composable
private fun SliderHeader(name: String, value: String, onReset: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(
            value,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(CircleShape)
                .then(if (onReset != null) Modifier.clickable(onClickLabel = "Reset", onClick = onReset) else Modifier)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Round tool button with a ring that fills with the value: accent for positive, second colour for negative. */
@Composable
private fun ToolRing(icon: ImageVector, label: String, value: Float, selected: Boolean, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val negative = MaterialTheme.colorScheme.tertiary
    val ringTrack = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest
    val inner = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val content = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Box(
        Modifier
            .size(56.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = "$label ${formatSigned(value)}" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(56.dp)) {
            val sw = 3.dp.toPx()
            drawCircle(ringTrack, radius = size.minDimension / 2 - sw / 2, style = DrawStroke(sw))
            if (value != 0f) {
                drawArc(
                    color = if (value < 0f) negative else primary,
                    startAngle = -90f,
                    sweepAngle = abs(value) / 100f * 360f * (if (value < 0f) -1f else 1f),
                    useCenter = false,
                    topLeft = Offset(sw / 2, sw / 2),
                    size = Size(size.width - sw, size.height - sw),
                    style = DrawStroke(sw, cap = StrokeCap.Round),
                )
            }
        }
        Box(Modifier.size(48.dp).clip(CircleShape).background(inner), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
fun AdjustPanel(c: EditorController) {
    val tool = c.tool
    val v = c.state.value(tool)
    val listState = rememberLazyListState()
    LaunchedEffect(tool) { listState.animateScrollToItem((tool.ordinal - 2).coerceAtLeast(0)) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SliderHeader(tool.label, formatSigned(v), if (v != 0f) ({ c.apply(c.state.with(tool, 0f)) }) else null)
        LazyRow(state = listState, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Adjust.entries) { a -> ToolRing(a.icon(), a.label, c.state.value(a), a == tool) { c.tool = a } }
        }
        ThickSlider(
            value = v,
            range = -100f..100f,
            onStart = c::begin,
            onChange = { c.live(c.state.with(tool, it)) },
            onEnd = c::end,
            label = tool.label,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
}

@Composable
fun FiltersPanel(c: EditorController) {
    val preview = c.preview ?: return
    // The look without a filter, so each thumbnail shows that filter over the current adjustments.
    val base = c.state.copy(filter = FilterPreset.ORIGINAL)
    val thumbs by produceState<Map<FilterPreset, Bitmap>>(emptyMap(), preview, base.adjust) {
        value = withContext(Dispatchers.Default) {
            val small = EditRenderer.thumbnail(preview, EditState(), 180)
            FilterPreset.entries.associateWith { EditRenderer.thumbnail(small, base.copy(filter = it, filterStrength = 100f), 180) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(FilterPreset.entries) { f ->
                val selected = c.state.filter == f
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClickLabel = f.label) {
                            if (!selected) c.apply(c.state.copy(filter = f, filterStrength = if (c.state.filter == FilterPreset.ORIGINAL) 100f else c.state.filterStrength))
                        }
                        .padding(2.dp),
                ) {
                    Box(
                        Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier),
                    ) {
                        thumbs[f]?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(68.dp)) }
                    }
                    Text(
                        f.label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val active = c.state.filter != FilterPreset.ORIGINAL
        SliderHeader("Strength", if (active) c.state.filterStrength.roundToInt().toString() else "–", null)
        ThickSlider(
            value = if (active) c.state.filterStrength else 0f,
            range = 0f..100f,
            onStart = c::begin,
            onChange = { c.live(c.state.copy(filterStrength = it)) },
            onEnd = c::end,
            label = "Filter strength",
            enabled = active,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
}

/** A full-pill chip. */
@Composable
fun PillChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.height(36.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Pill segmented control. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable { onSelect(o) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(o),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun CircleAction(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true, selected: Boolean = false) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        ),
    ) { Icon(icon, contentDescription = label) }
}

@Composable
fun CropPanel(c: EditorController) {
    val bmp = c.preview ?: return
    val g = c.state.geometry
    val (fw, fh) = GeometryMaths.turnedSize(bmp.width.toDouble(), bmp.height.toDouble(), g.quarterTurns)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(AspectChoice.entries) { a ->
                PillChip(a.label, g.aspect == a, onClick = {
                    val ratio = GeometryMaths.aspectRatio(a, fw, fh)
                    val crop = if (ratio == null) g.crop else GeometryMaths.fitAspect(g.crop, ratio, fw, fh)
                    c.apply(c.state.copy(geometry = g.copy(aspect = a, crop = crop)))
                })
            }
            if (!g.isIdentity) item {
                PillChip("Reset", false, onClick = { c.apply(c.state.copy(geometry = Geometry())) })
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Segmented(CropAxis.entries, c.cropAxis, { it.label }, { c.cropAxis = it }, Modifier.weight(1f))
            CircleAction(Icons.Rounded.Rotate90DegreesCcw, "Rotate 90 degrees", { c.apply(c.state.copy(geometry = GeometryMaths.rotateAnticlockwise(g))) })
            CircleAction(Icons.Rounded.Flip, "Flip horizontally", { c.apply(c.state.copy(geometry = GeometryMaths.flip(g))) })
        }
        val axisValue = when (c.cropAxis) {
            CropAxis.STRAIGHTEN -> g.straighten
            CropAxis.VERTICAL -> g.vertical
            CropAxis.HORIZONTAL -> g.horizontal
        }
        fun withAxis(v: Float): EditState {
            val gg = c.state.geometry
            return c.state.copy(
                geometry = when (c.cropAxis) {
                    CropAxis.STRAIGHTEN -> gg.copy(straighten = v)
                    CropAxis.VERTICAL -> gg.copy(vertical = v)
                    CropAxis.HORIZONTAL -> gg.copy(horizontal = v)
                },
            )
        }
        SliderHeader(c.cropAxis.label, "${formatSigned(axisValue)}°", if (axisValue != 0f) ({ c.apply(withAxis(0f)) }) else null)
        ThickSlider(
            value = axisValue,
            range = -45f..45f,
            onStart = c::begin,
            onChange = { c.live(withAxis(it)) },
            onEnd = c::end,
            label = c.cropAxis.label,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
}

@Composable
fun MarkupPanel(c: EditorController) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Pen.entries) { p -> CircleAction(p.icon(), p.label, { c.pen = p }, selected = c.pen == p) }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MarkupColours.forEach { (argb, name) ->
                val on = c.colour == argb
                val ring = MaterialTheme.colorScheme.primary
                val edge = MaterialTheme.colorScheme.outlineVariant
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .border(if (on) 3.dp else 1.dp, if (on) ring else edge, CircleShape)
                        .padding(if (on) 5.dp else 1.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .clickable(onClickLabel = name) { c.colour = argb }
                        .semantics { contentDescription = name },
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MarkupWidths.forEachIndexed { i, (_, name) ->
                    val on = c.widthIndex == i
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .clickable(onClickLabel = name) { c.widthIndex = i }
                            .semantics { contentDescription = name },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size((4 + i * 4).dp)
                                .clip(CircleShape)
                                .background(if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant),
                        )
                    }
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    c.pen == Pen.TEXT -> "Tap the photo where the text should go."
                    c.pen.isShape -> "Drag on the photo to place the ${c.pen.label.lowercase()}."
                    else -> "Draw on the photo with your finger."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (c.state.strokes.isNotEmpty()) {
                TextButton(onClick = { c.apply(c.state.copy(strokes = emptyList())) }) { Text("Clear all") }
            }
        }
    }
}
