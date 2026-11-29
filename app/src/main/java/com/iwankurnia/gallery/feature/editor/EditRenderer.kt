package com.iwankurnia.gallery.feature.editor

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What to draw: a source bitmap (the preview-sized photo, or a tile of the full-resolution one)
 * plus the edit. [srcW]/[srcH] are the size of the whole source the edit refers to; [bitmapX]/
 * [bitmapY] say where [bitmap] sits inside it (non-zero only for save tiles).
 */
class Scene(
    val bitmap: Bitmap,
    val state: EditState,
    val srcW: Int = bitmap.width,
    val srcH: Int = bitmap.height,
    val bitmapX: Int = 0,
    val bitmapY: Int = 0,
    /** The crop tab shows the whole straightened frame with the crop box over it. */
    val ignoreCrop: Boolean = false,
    val showColour: Boolean = true,
    val showMarkup: Boolean = true,
    /** The stroke being drawn right now, not yet in the history. */
    val liveStroke: Stroke? = null,
    /** Whole-source bitmap the blur-area mosaics are taken from ([bitmap] itself unless tiling). */
    val mosaicSource: Bitmap = bitmap,
)

/**
 * The one rendering pipeline. [draw] records the scene into any canvas: Compose's hardware
 * canvas for the live preview, or an offscreen [HardwareRenderer] for the full-resolution save
 * ([renderFull]). Geometry is a projective matrix, colour is a 4x5 matrix plus, on Android 13+,
 * an AGSL shader for the tone and neighbourhood controls, and markup is drawn last.
 */
object EditRenderer {
    val shaderSupported: Boolean = Build.VERSION.SDK_INT >= 33

    /** Output size in pixels when the whole source is [srcW] x [srcH]. */
    fun outputSize(state: EditState, srcW: Int, srcH: Int, ignoreCrop: Boolean = false): Pair<Int, Int> {
        val (w, h) = GeometryMaths.outputSize(state.geometry, srcW.toDouble(), srcH.toDouble(), ignoreCrop)
        return max(1, w.roundToInt()) to max(1, h.roundToInt())
    }

    fun matrix(scene: Scene, outW: Int, outH: Int): Mat3 =
        GeometryMaths.sourceToOutput(scene.state.geometry, scene.srcW.toDouble(), scene.srcH.toDouble(), outW.toDouble(), outH.toDouble(), scene.ignoreCrop)

    private fun Mat3.toAndroid(): Matrix = Matrix().apply { setValues(toFloatArray()) }

    /**
     * Draws [scene] as an [outW] x [outH] picture. For tiles, ([originX], [originY]) is where this
     * canvas starts inside the picture and [localW] x [localH] is its size. [node] carries the
     * colour shader on hardware canvases; a software canvas falls back to the colour matrix.
     */
    fun draw(
        canvas: Canvas,
        node: RenderNode?,
        scene: Scene,
        outW: Int,
        outH: Int,
        originX: Int = 0,
        originY: Int = 0,
        localW: Int = outW,
        localH: Int = outH,
    ) {
        val m = Mat3.translate(-originX.toDouble(), -originY.toDouble()) * matrix(scene, outW, outH)
        val bitmapMatrix = (m * Mat3.translate(scene.bitmapX.toDouble(), scene.bitmapY.toDouble())).toAndroid()
        val state = scene.state
        val tone = if (scene.showColour) ToneParams.of(state) else ToneParams()
        val shaderNode = node?.takeIf { shaderSupported && scene.showColour && !tone.isZero && canvas.isHardwareAccelerated }
        val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (scene.showColour && shaderNode == null && state.hasColour) {
            // Without the shader (Android 12, or a software canvas) the tone controls are approximated in the matrix.
            bitmapPaint.colorFilter = ColorMatrixColorFilter(ColourMaths.colourMatrix(state, fallback = true))
        }
        val allStrokes = if (scene.showMarkup) state.strokes + listOfNotNull(scene.liveStroke) else emptyList()
        val blurs = allStrokes.filter { it.pen == Pen.BLUR }
        if (shaderNode != null) {
            shaderNode.setPosition(0, 0, localW, localH)
            val c = shaderNode.beginRecording(localW, localH)
            c.drawBitmap(scene.bitmap, bitmapMatrix, bitmapPaint)
            drawMosaics(c, blurs, scene, m, bitmapPaint)
            shaderNode.endRecording()
            shaderNode.setRenderEffect(shaderEffect(state, tone, outW, outH, originX, originY, localW, localH))
            canvas.drawRenderNode(shaderNode)
        } else {
            canvas.save()
            canvas.clipRect(0, 0, localW, localH)
            canvas.drawBitmap(scene.bitmap, bitmapMatrix, bitmapPaint)
            drawMosaics(canvas, blurs, scene, m, bitmapPaint)
            canvas.restore()
        }
        val ink = allStrokes.filter { it.pen != Pen.BLUR }
        if (ink.isNotEmpty()) {
            canvas.save()
            canvas.clipRect(0, 0, localW, localH)
            canvas.concat(m.toAndroid())
            drawStrokes(canvas, ink, scene.srcW, scene.srcH)
            canvas.restore()
        }
    }

    // ---- Blur areas (mosaic) ----------------------------------------------------------------

    /** Mosaic cell size as a fraction of the photo's shorter side, so preview and save match. */
    private const val MOSAIC_CELL = 0.022f

    private val mosaicCache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 24
    }

    /** The blur area as a tiny bitmap (one pixel per mosaic cell) and where it goes, or null when too small. */
    private fun mosaicFor(src: Bitmap, s: Stroke): Pair<Bitmap, RectF>? {
        if (s.points.size < 4) return null
        val w = src.width
        val h = src.height
        val x0 = s.points[0] * w
        val y0 = s.points[1] * h
        val x1 = s.points[s.points.size - 2] * w
        val y1 = s.points[s.points.size - 1] * h
        val l = min(x0, x1).coerceIn(0f, w.toFloat())
        val t = min(y0, y1).coerceIn(0f, h.toFloat())
        val r = max(x0, x1).coerceIn(0f, w.toFloat())
        val b = max(y0, y1).coerceIn(0f, h.toFloat())
        val cell = max(1f, min(w, h) * MOSAIC_CELL)
        // Snap to the cell grid so the cells line up however the area was drawn.
        val gl = (floor(l / cell) * cell).roundToInt().coerceIn(0, w - 1)
        val gt = (floor(t / cell) * cell).roundToInt().coerceIn(0, h - 1)
        val gr = min(w, (ceil(r / cell) * cell).roundToInt())
        val gb = min(h, (ceil(b / cell) * cell).roundToInt())
        val pw = gr - gl
        val ph = gb - gt
        if (pw < 2 || ph < 2) return null
        val cols = max(1, (pw / cell).roundToInt()).coerceAtMost(512)
        val rows = max(1, (ph / cell).roundToInt()).coerceAtMost(512)
        val key = "${System.identityHashCode(src)}:${w}x$h:$gl,$gt,$pw,$ph"
        val small = synchronized(mosaicCache) { mosaicCache[key] } ?: run {
            val sub = Bitmap.createBitmap(src, gl, gt, pw, ph)
            // Two steps so each cell is close to the average of its pixels.
            val mid = Bitmap.createScaledBitmap(sub, min(sub.width, cols * 4), min(sub.height, rows * 4), true)
            val out = Bitmap.createScaledBitmap(mid, cols, rows, true)
            if (mid !== sub && mid !== out) mid.recycle()
            if (sub !== src && sub !== out) sub.recycle()
            synchronized(mosaicCache) { mosaicCache[key] = out }
            out
        }
        return small to RectF(gl.toFloat(), gt.toFloat(), gr.toFloat(), gb.toFloat())
    }

    private fun drawMosaics(canvas: Canvas, blurs: List<Stroke>, scene: Scene, m: Mat3, base: Paint) {
        if (blurs.isEmpty()) return
        val paint = Paint(base).apply { isFilterBitmap = false; isAntiAlias = false }
        canvas.save()
        canvas.concat(m.toAndroid())
        // The mosaic source may be a different size than the source the matrix refers to.
        val sx = scene.srcW.toFloat() / scene.mosaicSource.width
        val sy = scene.srcH.toFloat() / scene.mosaicSource.height
        for (s in blurs) {
            val (small, rect) = mosaicFor(scene.mosaicSource, s) ?: continue
            canvas.drawBitmap(small, null, RectF(rect.left * sx, rect.top * sy, rect.right * sx, rect.bottom * sy), paint)
        }
        canvas.restore()
    }

    // ---- Colour shader -------------------------------------------------------------------

    private const val AGSL = """
uniform shader image;
uniform float2 fullSize;
uniform float2 origin;
uniform float2 nodeSize;
uniform float4 mR;
uniform float4 mG;
uniform float4 mB;
uniform float4 mO;
uniform float highlights;
uniform float shadows;
uniform float brilliance;
uniform float vibrance;
uniform float definition;
uniform float vignette;
uniform float sharpness;
uniform float nr;
uniform float radius;

float4 px(float2 p) {
    p = clamp(p, float2(0.5), nodeSize - float2(0.5));
    float4 c = float4(image.eval(p));
    return c.a > 0.0 ? float4(c.rgb / c.a, c.a) : float4(0.0);
}

float luma(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }

half4 main(float2 p) {
    float4 c0 = px(p);
    float3 c = c0.rgb;
    if (sharpness != 0.0 || nr != 0.0) {
        float r = radius;
        float3 blur = c
            + px(p + float2(r, 0.0)).rgb + px(p - float2(r, 0.0)).rgb
            + px(p + float2(0.0, r)).rgb + px(p - float2(0.0, r)).rgb
            + px(p + float2(r, r)).rgb + px(p - float2(r, r)).rgb
            + px(p + float2(r, -r)).rgb + px(p + float2(-r, r)).rgb;
        blur = blur / 9.0;
        if (nr > 0.0) {
            float diff = length(blur - c);
            c = mix(c, blur, nr * (1.0 - smoothstep(0.03, 0.22, diff)));
        } else if (nr < 0.0) {
            c = c + (c - blur) * (-nr) * 0.5;
        }
        if (sharpness != 0.0) {
            c = c + (c - blur) * sharpness * 1.6;
        }
    }
    if (definition != 0.0) {
        float r = radius * 8.0;
        float d = r * 0.7071;
        float3 big = (px(p + float2(r, 0.0)).rgb + px(p - float2(r, 0.0)).rgb
            + px(p + float2(0.0, r)).rgb + px(p - float2(0.0, r)).rgb
            + px(p + float2(d, d)).rgb + px(p - float2(d, d)).rgb
            + px(p + float2(d, -d)).rgb + px(p + float2(-d, d)).rgb) / 8.0;
        c = c + float3((luma(c) - luma(big)) * definition * 0.8);
    }
    float4 v = float4(c, c0.a);
    c = max(float3(dot(mR, v), dot(mG, v), dot(mB, v)) + mO.rgb, float3(0.0));

    float l = luma(c);
    float sh = shadows + brilliance * 0.6;
    float hi = highlights - brilliance * 0.5;
    if (sh != 0.0) {
        float w = 1.0 - smoothstep(0.0, 0.6, l);
        float delta = sh > 0.0 ? sh * 0.35 * w * (1.0 - min(l, 1.0)) : sh * 0.5 * w * l;
        c = max(c + float3(delta), float3(0.0));
        l = luma(c);
    }
    if (hi != 0.0) {
        float w = smoothstep(0.4, 1.0, l);
        float delta = hi < 0.0 ? hi * 0.45 * w * l : hi * 0.3 * w * max(1.0 - l, 0.0);
        c = max(c + float3(delta), float3(0.0));
        l = luma(c);
    }
    float vib = vibrance + brilliance * 0.15;
    if (vib != 0.0) {
        float mx = max(c.r, max(c.g, c.b));
        float mn = min(c.r, min(c.g, c.b));
        float amt = vib > 0.0 ? vib * (1.0 - smoothstep(0.0, 0.7, mx - mn)) : vib;
        c = max(mix(float3(l), c, 1.0 + amt), float3(0.0));
    }
    if (vignette != 0.0) {
        float2 uv = (p + origin) / fullSize - float2(0.5);
        float f = smoothstep(0.35, 1.0, length(uv) * 1.4142);
        c = vignette > 0.0 ? c * (1.0 - vignette * 0.75 * f) : mix(c, float3(1.0), -vignette * 0.6 * f);
    }
    c = clamp(c, 0.0, 1.0);
    return half4(half3(c * c0.a), half(c0.a));
}
"""

    /**
     * One compiled shader per thread (UI thread for the preview, a worker for saves). The effect
     * snapshots the uniforms when it is created, so reusing the shader is safe and saves a
     * compile on every slider frame.
     */
    private val shaders = object : ThreadLocal<RuntimeShader>() {
        @RequiresApi(33)
        override fun initialValue(): RuntimeShader = RuntimeShader(AGSL)
    }

    @RequiresApi(33)
    private fun shaderEffect(state: EditState, tone: ToneParams, outW: Int, outH: Int, originX: Int, originY: Int, localW: Int, localH: Int): RenderEffect {
        val m = ColourMaths.colourMatrix(state, fallback = false)
        val s = shaders.get()!!
        s.setFloatUniform("fullSize", outW.toFloat(), outH.toFloat())
        s.setFloatUniform("origin", originX.toFloat(), originY.toFloat())
        s.setFloatUniform("nodeSize", localW.toFloat(), localH.toFloat())
        s.setFloatUniform("mR", m[0], m[1], m[2], m[3])
        s.setFloatUniform("mG", m[5], m[6], m[7], m[8])
        s.setFloatUniform("mB", m[10], m[11], m[12], m[13])
        s.setFloatUniform("mO", m[4] / 255f, m[9] / 255f, m[14] / 255f, m[19] / 255f)
        s.setFloatUniform("highlights", tone.highlights)
        s.setFloatUniform("shadows", tone.shadows)
        s.setFloatUniform("brilliance", tone.brilliance)
        s.setFloatUniform("vibrance", tone.vibrance)
        s.setFloatUniform("definition", tone.definition)
        s.setFloatUniform("vignette", tone.vignette)
        s.setFloatUniform("sharpness", tone.sharpness)
        s.setFloatUniform("nr", tone.noise)
        s.setFloatUniform("radius", neighbourRadius(outW, outH))
        return RenderEffect.createRuntimeShaderEffect(s, "image")
    }

    /** The sharpen / noise radius scales with the picture so preview and save look alike. */
    fun neighbourRadius(outW: Int, outH: Int): Float = max(1f, min(outW, outH) / 1200f)

    // ---- Markup ---------------------------------------------------------------------------

    /** Draws strokes in source pixel coordinates (the canvas already carries the geometry). */
    fun drawStrokes(canvas: Canvas, strokes: List<Stroke>, srcW: Int, srcH: Int) {
        if (strokes.isEmpty()) return
        val base = min(srcW, srcH).toFloat()
        canvas.saveLayer(null, null)
        for (s in strokes) {
            if (s.points.size < 2) continue
            val width = s.width * base
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = width
                color = s.colour
            }
            when (s.pen) {
                Pen.HIGHLIGHTER -> { paint.alpha = (paint.alpha * 0.42f).roundToInt(); paint.strokeCap = Paint.Cap.SQUARE }
                Pen.PENCIL -> paint.alpha = (paint.alpha * 0.82f).roundToInt()
                Pen.ERASER -> { paint.blendMode = BlendMode.CLEAR; paint.color = android.graphics.Color.BLACK }
                else -> {}
            }
            val xs = FloatArray(s.points.size / 2) { s.points[it * 2] * srcW }
            val ys = FloatArray(s.points.size / 2) { s.points[it * 2 + 1] * srcH }
            if (s.pen == Pen.TEXT) {
                drawText(canvas, s.text.orEmpty(), xs[0], ys[0], width, s.colour)
                continue
            }
            when (s.pen) {
                Pen.ARROW -> drawArrow(canvas, xs.first(), ys.first(), xs.last(), ys.last(), paint)
                Pen.RECTANGLE -> canvas.drawRect(RectF(min(xs.first(), xs.last()), min(ys.first(), ys.last()), max(xs.first(), xs.last()), max(ys.first(), ys.last())), paint)
                Pen.ELLIPSE -> canvas.drawOval(RectF(min(xs.first(), xs.last()), min(ys.first(), ys.last()), max(xs.first(), xs.last()), max(ys.first(), ys.last())), paint)
                else -> {
                    if (xs.size == 1 || (xs.size == 2 && xs[0] == xs[1] && ys[0] == ys[1])) {
                        paint.style = Paint.Style.FILL
                        canvas.drawCircle(xs[0], ys[0], width / 2, paint)
                    } else {
                        canvas.drawPath(smoothPath(xs, ys), paint)
                    }
                }
            }
        }
        canvas.restore()
    }

    /** Bold text centred on (x, y), [size] px tall, with a soft shadow so it reads on any photo. */
    private fun drawText(canvas: Canvas, text: String, x: Float, y: Float, size: Float, colour: Int) {
        if (text.isBlank()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = colour
            textSize = size
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val light = android.graphics.Color.luminance(colour) > 0.5f
            setShadowLayer(size * 0.12f, 0f, size * 0.04f, if (light) 0x73000000 else 0x59FFFFFF)
        }
        val lines = text.lines()
        val lineHeight = size * 1.2f
        val fm = paint.fontMetrics
        var baseline = y - lineHeight * (lines.size - 1) / 2f - (fm.ascent + fm.descent) / 2f
        for (line in lines) {
            canvas.drawText(line, x, baseline, paint)
            baseline += lineHeight
        }
    }

    private fun smoothPath(xs: FloatArray, ys: FloatArray): Path {
        val p = Path()
        p.moveTo(xs[0], ys[0])
        if (xs.size == 2) { p.lineTo(xs[1], ys[1]); return p }
        for (i in 1 until xs.size - 1) {
            val mx = (xs[i] + xs[i + 1]) / 2
            val my = (ys[i] + ys[i + 1]) / 2
            p.quadTo(xs[i], ys[i], mx, my)
        }
        p.lineTo(xs.last(), ys.last())
        return p
    }

    private fun drawArrow(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, paint: Paint) {
        canvas.drawLine(x0, y0, x1, y1, paint)
        val angle = atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())
        val head = paint.strokeWidth * 4f
        val spread = Math.toRadians(28.0)
        val p = Path()
        p.moveTo((x1 - head * cos(angle - spread)).toFloat(), (y1 - head * sin(angle - spread)).toFloat())
        p.lineTo(x1, y1)
        p.lineTo((x1 - head * cos(angle + spread)).toFloat(), (y1 - head * sin(angle + spread)).toFloat())
        canvas.drawPath(p, paint)
    }

    // ---- Full-resolution render -----------------------------------------------------------

    private const val TILE = 2048

    /**
     * Renders the edit of [source] at full resolution. Large pictures are rendered in tiles (with
     * a margin for the shader's neighbourhood), each through an offscreen hardware renderer so
     * the AGSL shader runs exactly as in the preview. Falls back to a software canvas (colour
     * matrix only) if the hardware path fails.
     */
    fun renderFull(source: Bitmap, state: EditState): Bitmap {
        val (outW, outH) = outputSize(state, source.width, source.height)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(out)
        val tone = ToneParams.of(state)
        val needsHardware = shaderSupported && !tone.isZero
        val margin = if (needsHardware) (neighbourRadius(outW, outH) * 10f).roundToInt() + 8 else 0
        val full = GeometryMaths.sourceToOutput(state.geometry, source.width.toDouble(), source.height.toDouble(), outW.toDouble(), outH.toDouble())
        val inverse = full.inverse()
        var ty = 0
        while (ty < outH) {
            var tx = 0
            val th = min(TILE, outH - ty)
            while (tx < outW) {
                val tw = min(TILE, outW - tx)
                val x0 = max(0, tx - margin)
                val y0 = max(0, ty - margin)
                val x1 = min(outW, tx + tw + margin)
                val y1 = min(outH, ty + th + margin)
                val nodeW = x1 - x0
                val nodeH = y1 - y0
                // Only the part of the source this tile can see, so huge photos never become one texture.
                val region = sourceRegion(inverse, x0, y0, x1, y1, source.width, source.height)
                if (region != null) {
                    val sub = if (region.width() == source.width && region.height() == source.height) source
                    else Bitmap.createBitmap(source, region.left, region.top, region.width(), region.height())
                    val scene = Scene(sub, state, source.width, source.height, region.left, region.top, mosaicSource = source)
                    val tile = if (needsHardware) runCatching {
                        renderHardware(nodeW, nodeH) { c, node -> draw(c, node, scene, outW, outH, x0, y0, nodeW, nodeH) }
                    }.getOrNull() else null
                    if (tile != null) {
                        outCanvas.drawBitmap(tile, Rect(tx - x0, ty - y0, tx - x0 + tw, ty - y0 + th), Rect(tx, ty, tx + tw, ty + th), null)
                        tile.recycle()
                    } else {
                        outCanvas.save()
                        outCanvas.translate(tx.toFloat(), ty.toFloat())
                        draw(outCanvas, null, scene, outW, outH, tx, ty, tw, th)
                        outCanvas.restore()
                    }
                    if (sub !== source) sub.recycle()
                }
                tx += TILE
            }
            ty += TILE
        }
        return out
    }

    private fun sourceRegion(inverse: Mat3?, x0: Int, y0: Int, x1: Int, y1: Int, srcW: Int, srcH: Int): Rect? {
        if (inverse == null) return Rect(0, 0, srcW, srcH)
        val pts = listOf(Pt(x0.toDouble(), y0.toDouble()), Pt(x1.toDouble(), y0.toDouble()), Pt(x1.toDouble(), y1.toDouble()), Pt(x0.toDouble(), y1.toDouble()))
            .map { inverse.map(it) }
        if (pts.any { it.x.isNaN() || it.y.isNaN() || it.x.isInfinite() || it.y.isInfinite() }) return Rect(0, 0, srcW, srcH)
        val l = max(0, floor(pts.minOf { it.x }).toInt() - 2)
        val t = max(0, floor(pts.minOf { it.y }).toInt() - 2)
        val r = min(srcW, ceil(pts.maxOf { it.x }).toInt() + 2)
        val b = min(srcH, ceil(pts.maxOf { it.y }).toInt() + 2)
        return if (r <= l || b <= t) null else Rect(l, t, r, b)
    }

    /** Renders through an offscreen hardware renderer and copies the result to a software bitmap. */
    private fun renderHardware(w: Int, h: Int, record: (Canvas, RenderNode) -> Unit): Bitmap? {
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        val root = RenderNode("editor-save")
        val content = RenderNode("editor-content")
        val renderer = HardwareRenderer()
        try {
            root.setPosition(0, 0, w, h)
            val c = root.beginRecording(w, h)
            c.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            record(c, content)
            root.endRecording()
            renderer.isOpaque = false
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(root)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            val image = reader.acquireNextImage() ?: return null
            image.use {
                val buffer = image.hardwareBuffer ?: return null
                buffer.use {
                    val hw = Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB)) ?: return null
                    val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                    hw.recycle()
                    return soft
                }
            }
        } finally {
            content.discardDisplayList()
            root.discardDisplayList()
            renderer.destroy()
            reader.close()
        }
    }

    /** Small software render (filter thumbnails): colour matrix only, centre-cropped square. */
    fun thumbnail(source: Bitmap, state: EditState, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val s = max(size.toFloat() / source.width, size.toFloat() / source.height)
        val m = Matrix().apply {
            postScale(s, s)
            postTranslate((size - source.width * s) / 2f, (size - source.height * s) / 2f)
        }
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            if (state.hasColour) colorFilter = ColorMatrixColorFilter(ColourMaths.colourMatrix(state, fallback = true))
        }
        c.drawBitmap(source, m, p)
        return out
    }
}
