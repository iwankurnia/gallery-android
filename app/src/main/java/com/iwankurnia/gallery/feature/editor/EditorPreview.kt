package com.iwankurnia.gallery.feature.editor

import android.graphics.RenderNode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The photo in the middle of the editor: the edit drawn live through [EditRenderer], the crop
 * frame in the Crop tab, finger drawing in the Markup tab, and the original while Compare is held.
 */
@Composable
fun EditorPreview(c: EditorController, modifier: Modifier = Modifier) {
    val bmp = c.preview
    if (bmp == null) {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (c.loadFailed) Text("This photo can't be opened.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else CircularProgressIndicator()
        }
        return
    }
    val comparing = c.comparing
    val cropMode = c.tab == EditorTab.CROP && !comparing
    val state = if (comparing) EditState() else c.state
    val (ow, oh) = EditRenderer.outputSize(state, bmp.width, bmp.height, ignoreCrop = cropMode)
    val density = LocalDensity.current
    val node = remember { RenderNode("editor-preview") }

    BoxWithConstraints(modifier) {
        val pad = with(density) { (if (cropMode) 28.dp else 12.dp).toPx() }
        val boxW = constraints.maxWidth - 2 * pad
        val boxH = constraints.maxHeight - 2 * pad
        val scale = min(boxW / ow, boxH / oh).coerceAtLeast(0.01f)
        val dw = (ow * scale).roundToInt().coerceAtLeast(1)
        val dh = (oh * scale).roundToInt().coerceAtLeast(1)
        val left = ((constraints.maxWidth - dw) / 2f).roundToInt()
        val top = ((constraints.maxHeight - dh) / 2f).roundToInt()
        val dwDp = with(density) { dw.toDp() }
        val dhDp = with(density) { dh.toDp() }
        val scene = Scene(bmp, state, ignoreCrop = cropMode, liveStroke = if (comparing) null else c.liveStroke)

        Box(
            Modifier
                .offset { IntOffset(left, top) }
                .size(dwDp, dhDp)
                .clip(if (cropMode) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp))
                .then(if (c.tab == EditorTab.MARKUP && !comparing) Modifier.markupInput(c, dw, dh) else Modifier),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas { canvas -> EditRenderer.draw(canvas.nativeCanvas, node, scene, dw, dh) }
            }
        }
        if (cropMode) {
            CropOverlay(
                c = c,
                left = left.toFloat(),
                top = top.toFloat(),
                fw = dw.toFloat(),
                fh = dh.toFloat(),
                frameAspect = GeometryMaths.turnedSize(bmp.width.toDouble(), bmp.height.toDouble(), state.geometry.quarterTurns)
                    .let { it.first / it.second },
            )
        }
        if (comparing) {
            Text(
                "ORIGINAL",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                modifier = Modifier
                    .offset { IntOffset(left, top) }
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** Finger drawing: maps touches back through the geometry into the photo's own coordinates. */
private fun Modifier.markupInput(c: EditorController, dw: Int, dh: Int): Modifier = pointerInput(c.pen, c.colour, c.widthIndex, dw, dh, c.state.geometry) {
    val bmp = c.preview ?: return@pointerInput
    val inverse = GeometryMaths.sourceToOutput(c.state.geometry, bmp.width.toDouble(), bmp.height.toDouble(), dw.toDouble(), dh.toDouble()).inverse()
        ?: return@pointerInput
    fun toSource(o: Offset): Pair<Float, Float> {
        val p = inverse.map(Pt(o.x.toDouble(), o.y.toDouble()))
        return (p.x / bmp.width).toFloat() to (p.y / bmp.height).toFloat()
    }
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        val (x0, y0) = toSource(down.position)
        val points = arrayListOf(x0, y0)
        val pen = c.pen
        fun current() = Stroke(pen, c.colour, c.strokeWidth(), if (pen.isShape && points.size > 4) points.take(2) + points.takeLast(2) else points.toList())
        if (pen != Pen.TEXT) c.liveStroke = current()
        drag(down.id) { change ->
            if (pen == Pen.TEXT) return@drag
            change.consume()
            val (x, y) = toSource(change.position)
            if (pen.isShape) {
                if (points.size > 2) { points[points.size - 2] = x; points[points.size - 1] = y } else { points += x; points += y }
            } else {
                points += x; points += y
            }
            c.liveStroke = current()
        }
        if (pen == Pen.TEXT) {
            c.liveStroke = null
            c.pendingText = x0 to y0
            return@awaitEachGesture
        }
        if (points.size == 2) { points += x0; points += y0 }
        val stroke = current()
        c.liveStroke = null
        c.apply(c.state.copy(strokes = c.state.strokes + stroke))
    }
}

/** The crop box over the whole straightened frame: drag corners, edges, or the inside to move it. */
@Composable
private fun CropOverlay(c: EditorController, left: Float, top: Float, fw: Float, fh: Float, frameAspect: Double) {
    val density = LocalDensity.current
    val touch = with(density) { 28.dp.toPx() }
    val minPx = with(density) { 64.dp.toPx() }.toDouble()
    val latest by rememberUpdatedState(c.state)
    val crop = c.state.geometry.crop
    val ratio = GeometryMaths.aspectRatio(c.state.geometry.aspect, frameAspect, 1.0)
    // Ratio is width/height in frame pixels; the overlay frame has the same aspect as the real frame.
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(left, top, fw, fh, ratio) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = latest.geometry.crop
                    val l = left + start.left * fw
                    val t = top + start.top * fh
                    val r = left + start.right * fw
                    val b = top + start.bottom * fh
                    val p = down.position
                    val nearL = abs(p.x - l) < touch
                    val nearR = abs(p.x - r) < touch
                    val nearT = abs(p.y - t) < touch
                    val nearB = abs(p.y - b) < touch
                    val inX = p.x > l - touch && p.x < r + touch
                    val inY = p.y > t - touch && p.y < b + touch
                    val handle = when {
                        nearL && nearT -> GeometryMaths.Handle.TOP_LEFT
                        nearR && nearT -> GeometryMaths.Handle.TOP_RIGHT
                        nearL && nearB -> GeometryMaths.Handle.BOTTOM_LEFT
                        nearR && nearB -> GeometryMaths.Handle.BOTTOM_RIGHT
                        nearL && inY -> GeometryMaths.Handle.LEFT
                        nearR && inY -> GeometryMaths.Handle.RIGHT
                        nearT && inX -> GeometryMaths.Handle.TOP
                        nearB && inX -> GeometryMaths.Handle.BOTTOM
                        p.x in l..r && p.y in t..b -> GeometryMaths.Handle.MOVE
                        else -> null
                    } ?: return@awaitEachGesture
                    down.consume()
                    c.begin()
                    var dx = 0.0
                    var dy = 0.0
                    drag(down.id) { change ->
                        val d = change.positionChange()
                        change.consume()
                        dx += d.x; dy += d.y
                        val rect = GeometryMaths.drag(start, handle, dx, dy, ratio, fw.toDouble(), fh.toDouble(), minPx)
                        c.live(latest.copy(geometry = latest.geometry.copy(crop = rect)))
                    }
                    c.end()
                }
            },
    ) {
        val l = left + crop.left * fw
        val t = top + crop.top * fh
        val r = left + crop.right * fw
        val b = top + crop.bottom * fh
        val shade = Color.Black.copy(alpha = 0.55f)
        // Shade outside the crop (over the photo only).
        drawRect(shade, Offset(left, top), Size(fw, t - top))
        drawRect(shade, Offset(left, b), Size(fw, top + fh - b))
        drawRect(shade, Offset(left, t), Size(l - left, b - t))
        drawRect(shade, Offset(r, t), Size(left + fw - r, b - t))
        val white = Color.White
        // A soft dark halo under every white line keeps the frame and handles visible on bright photos.
        val halo = Color.Black.copy(alpha = 0.45f)
        drawRect(halo, Offset(l, t), Size(r - l, b - t), style = DrawStroke(width = 3.5.dp.toPx()))
        drawRect(white, Offset(l, t), Size(r - l, b - t), style = DrawStroke(width = 1.5.dp.toPx()))
        val grid = white.copy(alpha = 0.45f)
        for (i in 1..2) {
            val x = l + (r - l) * i / 3f
            val y = t + (b - t) * i / 3f
            drawLine(grid, Offset(x, t), Offset(x, b), 1.dp.toPx())
            drawLine(grid, Offset(l, y), Offset(r, y), 1.dp.toPx())
        }
        val arm = 22.dp.toPx()
        val w = 4.dp.toPx()
        val o = w / 2
        val haloW = w + 3.dp.toPx()
        fun handle(from: Offset, to: Offset) {
            drawLine(halo, from, to, haloW, cap = StrokeCap.Round)
            drawLine(white, from, to, w, cap = StrokeCap.Round)
        }
        fun corner(x: Float, y: Float, sx: Float, sy: Float) {
            handle(Offset(x - sx * o, y - sy * o), Offset(x + sx * arm, y - sy * o))
            handle(Offset(x - sx * o, y - sy * o), Offset(x - sx * o, y + sy * arm))
        }
        corner(l, t, 1f, 1f)
        corner(r, t, -1f, 1f)
        corner(l, b, 1f, -1f)
        corner(r, b, -1f, -1f)
        // Edge handles: short bars in the middle of each side.
        val bar = 18.dp.toPx()
        val mx = (l + r) / 2
        val my = (t + b) / 2
        if (hypot(r - l, 0f) > bar * 3) {
            handle(Offset(mx - bar, t - o), Offset(mx + bar, t - o))
            handle(Offset(mx - bar, b + o), Offset(mx + bar, b + o))
        }
        if (b - t > bar * 3) {
            handle(Offset(l - o, my - bar), Offset(l - o, my + bar))
            handle(Offset(r + o, my - bar), Offset(r + o, my + bar))
        }
    }
}
