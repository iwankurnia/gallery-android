package com.iwankurnia.gallery.feature.editor

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Geometry maths: 3x3 projective matrices, perspective quads, the straighten auto-zoom and crop
 * rectangle handling. Pure Kotlin (doubles) so it is unit-tested; the renderer copies the final
 * matrix into an android.graphics.Matrix (same row-major layout).
 */

data class Pt(val x: Double, val y: Double)

/** Row-major 3x3 matrix: [a b c / d e f / g h i]. `a * b` applies b first, then a. */
class Mat3(val v: DoubleArray) {
    init { require(v.size == 9) }

    operator fun times(o: Mat3): Mat3 {
        val r = DoubleArray(9)
        for (i in 0 until 3) for (j in 0 until 3) {
            var s = 0.0
            for (k in 0 until 3) s += v[i * 3 + k] * o.v[k * 3 + j]
            r[i * 3 + j] = s
        }
        return Mat3(r)
    }

    fun map(p: Pt): Pt {
        val x = v[0] * p.x + v[1] * p.y + v[2]
        val y = v[3] * p.x + v[4] * p.y + v[5]
        val w = v[6] * p.x + v[7] * p.y + v[8]
        return Pt(x / w, y / w)
    }

    fun inverse(): Mat3? {
        val (a, b, c) = Triple(v[0], v[1], v[2])
        val (d, e, f) = Triple(v[3], v[4], v[5])
        val (g, h, i) = Triple(v[6], v[7], v[8])
        val A = e * i - f * h
        val B = -(d * i - f * g)
        val C = d * h - e * g
        val det = a * A + b * B + c * C
        if (abs(det) < 1e-12) return null
        val inv = doubleArrayOf(
            A, -(b * i - c * h), b * f - c * e,
            B, a * i - c * g, -(a * f - c * d),
            C, -(a * h - b * g), a * e - b * d,
        )
        return Mat3(DoubleArray(9) { inv[it] / det })
    }

    fun toFloatArray(): FloatArray = FloatArray(9) { v[it].toFloat() }

    companion object {
        val IDENTITY = Mat3(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))
        fun translate(x: Double, y: Double) = Mat3(doubleArrayOf(1.0, 0.0, x, 0.0, 1.0, y, 0.0, 0.0, 1.0))
        fun scale(sx: Double, sy: Double = sx) = Mat3(doubleArrayOf(sx, 0.0, 0.0, 0.0, sy, 0.0, 0.0, 0.0, 1.0))

        /** Clockwise on screen (y down) for positive degrees. */
        fun rotate(degrees: Double): Mat3 {
            val r = Math.toRadians(degrees)
            val c = cos(r)
            val s = sin(r)
            return Mat3(doubleArrayOf(c, -s, 0.0, s, c, 0.0, 0.0, 0.0, 1.0))
        }

        /** The projective map taking the four [src] points to the four [dst] points. */
        fun homography(src: List<Pt>, dst: List<Pt>): Mat3 {
            require(src.size == 4 && dst.size == 4)
            val a = Array(8) { DoubleArray(9) }
            for (k in 0 until 4) {
                val (x, y) = src[k]
                val (u, w) = dst[k]
                a[2 * k] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                a[2 * k + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -w * x, -w * y, w)
            }
            // Gaussian elimination with partial pivoting.
            for (col in 0 until 8) {
                var pivot = col
                for (r in col + 1 until 8) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
                val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
                val p = a[col][col]
                if (abs(p) < 1e-12) return IDENTITY
                for (j in col until 9) a[col][j] /= p
                for (r in 0 until 8) if (r != col) {
                    val f = a[r][col]
                    if (f != 0.0) for (j in col until 9) a[r][j] -= f * a[col][j]
                }
            }
            return Mat3(DoubleArray(9) { if (it < 8) a[it][8] else 1.0 })
        }
    }
}

object GeometryMaths {
    /** How far the perspective sliders bend an edge at ±45 (fraction of the edge length). */
    const val PERSPECTIVE_STRENGTH = 0.35

    fun turnedSize(w: Double, h: Double, quarterTurns: Int): Pair<Double, Double> =
        if (((quarterTurns % 4) + 4) % 4 % 2 == 1) h to w else w to h

    /** Corners (TL, TR, BR, BL) of a centred w x h frame. */
    fun frameCorners(w: Double, h: Double): List<Pt> =
        listOf(Pt(-w / 2, -h / 2), Pt(w / 2, -h / 2), Pt(w / 2, h / 2), Pt(-w / 2, h / 2))

    /**
     * The keystone quad for the perspective sliders, centred on the origin. Positive [vertical]
     * widens the top edge (straightens buildings that lean back); positive [horizontal] widens
     * the left edge.
     */
    fun perspectiveQuad(w: Double, h: Double, vertical: Double, horizontal: Double): List<Pt> {
        val kv = vertical / 45.0 * PERSPECTIVE_STRENGTH
        val kh = horizontal / 45.0 * PERSPECTIVE_STRENGTH
        val top = 1 + kv
        val bottom = 1 - kv
        val left = 1 + kh
        val right = 1 - kh
        return listOf(
            Pt(-w / 2 * top, -h / 2 * left),
            Pt(w / 2 * top, -h / 2 * right),
            Pt(w / 2 * bottom, h / 2 * right),
            Pt(-w / 2 * bottom, h / 2 * left),
        )
    }

    /**
     * Smallest zoom (about the origin) at which the convex [quad] covers the centred w x h frame,
     * so no empty corners show. 1.0 when the quad is the frame itself.
     */
    fun coverScale(w: Double, h: Double, quad: List<Pt>): Double {
        var s = 0.0
        val corners = frameCorners(w, h)
        for (i in quad.indices) {
            val a = quad[i]
            val b = quad[(i + 1) % quad.size]
            var nx = b.y - a.y
            var ny = -(b.x - a.x)
            val len = sqrt(nx * nx + ny * ny)
            if (len < 1e-12) continue
            nx /= len; ny /= len
            var d = nx * a.x + ny * a.y
            if (d < 0) { nx = -nx; ny = -ny; d = -d }
            if (d < 1e-12) continue
            for (c in corners) s = max(s, (nx * c.x + ny * c.y) / d)
        }
        return max(s, 1e-3)
    }

    /** Quarter turns and flip: source pixels to turned-frame pixels. */
    fun orientMatrix(srcW: Double, srcH: Double, quarterTurns: Int, flipH: Boolean): Mat3 {
        var m = Mat3.IDENTITY
        var w = srcW
        var h = srcH
        repeat(((quarterTurns % 4) + 4) % 4) {
            // Clockwise: (x, y) -> (h - y, x); the frame becomes h x w.
            m = Mat3(doubleArrayOf(0.0, -1.0, h, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)) * m
            val t = w; w = h; h = t
        }
        if (flipH) m = Mat3(doubleArrayOf(-1.0, 0.0, w, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)) * m
        return m
    }

    /** Perspective + straighten + auto-zoom inside the turned frame (frame pixels to frame pixels). */
    fun frameMatrix(w: Double, h: Double, straighten: Double, vertical: Double, horizontal: Double): Mat3 {
        if (straighten == 0.0 && vertical == 0.0 && horizontal == 0.0) return Mat3.IDENTITY
        val p = if (vertical == 0.0 && horizontal == 0.0) Mat3.IDENTITY
        else Mat3.homography(frameCorners(w, h), perspectiveQuad(w, h, vertical, horizontal))
        val rp = Mat3.rotate(straighten) * p
        val s = coverScale(w, h, frameCorners(w, h).map { rp.map(it) })
        return Mat3.translate(w / 2, h / 2) * Mat3.scale(s) * rp * Mat3.translate(-w / 2, -h / 2)
    }

    /** Zoom the straighten/perspective needs (for display). */
    fun autoZoom(w: Double, h: Double, straighten: Double, vertical: Double, horizontal: Double): Double {
        val p = if (vertical == 0.0 && horizontal == 0.0) Mat3.IDENTITY
        else Mat3.homography(frameCorners(w, h), perspectiveQuad(w, h, vertical, horizontal))
        val rp = Mat3.rotate(straighten) * p
        return coverScale(w, h, frameCorners(w, h).map { rp.map(it) })
    }

    /** Source pixels to frame pixels (before the crop). */
    fun sourceToFrame(g: Geometry, srcW: Double, srcH: Double): Mat3 {
        val (w, h) = turnedSize(srcW, srcH, g.quarterTurns)
        return frameMatrix(w, h, g.straighten.toDouble(), g.vertical.toDouble(), g.horizontal.toDouble()) *
            orientMatrix(srcW, srcH, g.quarterTurns, g.flipH)
    }

    /** Size in source pixels of what the edit produces (the crop of the turned frame). */
    fun outputSize(g: Geometry, srcW: Double, srcH: Double, ignoreCrop: Boolean = false): Pair<Double, Double> {
        val (w, h) = turnedSize(srcW, srcH, g.quarterTurns)
        val c = if (ignoreCrop) NormRect() else g.crop
        return (c.width * w).coerceAtLeast(1.0) to (c.height * h).coerceAtLeast(1.0)
    }

    /** Source pixels to output pixels, where the output is [outW] x [outH]. */
    fun sourceToOutput(g: Geometry, srcW: Double, srcH: Double, outW: Double, outH: Double, ignoreCrop: Boolean = false): Mat3 {
        val (w, h) = turnedSize(srcW, srcH, g.quarterTurns)
        val c = if (ignoreCrop) NormRect() else g.crop
        val crop = Mat3.scale(outW / (c.width * w), outH / (c.height * h)) * Mat3.translate(-c.left * w, -c.top * h)
        return crop * sourceToFrame(g, srcW, srcH)
    }

    // ---- Crop rectangle ---------------------------------------------------------------------

    /** Width / height in pixels for an aspect choice in a [fw] x [fh] frame; null = free. */
    fun aspectRatio(choice: AspectChoice, fw: Double, fh: Double): Double? = when (choice) {
        AspectChoice.FREEFORM -> null
        AspectChoice.ORIGINAL -> fw / fh
        else -> choice.ratio!!.toDouble()
    }

    /** The largest rectangle of [ratio] that fits the frame, centred where [rect] was. */
    fun fitAspect(rect: NormRect, ratio: Double, fw: Double, fh: Double): NormRect {
        val w = min(fw, fh * ratio)
        val h = w / ratio
        var cx = rect.centreX * fw
        var cy = rect.centreY * fh
        cx = cx.coerceIn(w / 2, fw - w / 2)
        cy = cy.coerceIn(h / 2, fh - h / 2)
        return NormRect(((cx - w / 2) / fw).toFloat(), ((cy - h / 2) / fh).toFloat(), ((cx + w / 2) / fw).toFloat(), ((cy + h / 2) / fh).toFloat()).clampUnit()
    }

    private fun NormRect.clampUnit() = NormRect(left.coerceIn(0f, 1f), top.coerceIn(0f, 1f), right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f))

    enum class Handle { TOP_LEFT, TOP, TOP_RIGHT, RIGHT, BOTTOM_RIGHT, BOTTOM, BOTTOM_LEFT, LEFT, MOVE }

    /**
     * Drags a crop [handle] from [start] by ([dx], [dy]) frame pixels. With a [ratio] the
     * rectangle keeps its shape. The result always stays inside the frame and at least [minPx].
     */
    fun drag(start: NormRect, handle: Handle, dx: Double, dy: Double, ratio: Double?, fw: Double, fh: Double, minPx: Double): NormRect {
        var l = start.left * fw
        var t = start.top * fh
        var r = start.right * fw
        var b = start.bottom * fh
        val minW = min(minPx, fw)
        val minH = min(minPx, fh)
        if (handle == Handle.MOVE) {
            val ddx = dx.coerceIn(-l, fw - r)
            val ddy = dy.coerceIn(-t, fh - b)
            return norm(l + ddx, t + ddy, r + ddx, b + ddy, fw, fh)
        }
        if (ratio == null) {
            when (handle) {
                Handle.LEFT, Handle.TOP_LEFT, Handle.BOTTOM_LEFT -> l = (l + dx).coerceIn(0.0, r - minW)
                Handle.RIGHT, Handle.TOP_RIGHT, Handle.BOTTOM_RIGHT -> r = (r + dx).coerceIn(l + minW, fw)
                else -> {}
            }
            when (handle) {
                Handle.TOP, Handle.TOP_LEFT, Handle.TOP_RIGHT -> t = (t + dy).coerceIn(0.0, b - minH)
                Handle.BOTTOM, Handle.BOTTOM_LEFT, Handle.BOTTOM_RIGHT -> b = (b + dy).coerceIn(t + minH, fh)
                else -> {}
            }
            return norm(l, t, r, b, fw, fh)
        }
        val a = ratio
        val minWa = max(minW, minH * a)
        when (handle) {
            Handle.TOP_LEFT, Handle.TOP_RIGHT, Handle.BOTTOM_LEFT, Handle.BOTTOM_RIGHT -> {
                val right = handle == Handle.TOP_RIGHT || handle == Handle.BOTTOM_RIGHT
                val bottom = handle == Handle.BOTTOM_LEFT || handle == Handle.BOTTOM_RIGHT
                val ax = if (right) l else r
                val ay = if (bottom) t else b
                val mx = (if (right) r else l) + dx
                val my = (if (bottom) b else t) + dy
                val w0 = if (right) mx - ax else ax - mx
                val h0 = if (bottom) my - ay else ay - my
                val maxW = min(if (right) fw - ax else ax, (if (bottom) fh - ay else ay) * a)
                val w = max(w0, h0 * a).coerceIn(min(minWa, maxW), maxW)
                val h = w / a
                if (right) { l = ax; r = ax + w } else { r = ax; l = ax - w }
                if (bottom) { t = ay; b = ay + h } else { b = ay; t = ay - h }
            }
            Handle.LEFT, Handle.RIGHT -> {
                val cy = (t + b) / 2
                val w0 = if (handle == Handle.RIGHT) r + dx - l else r - (l + dx)
                val maxW = min(if (handle == Handle.RIGHT) fw - l else r, 2 * min(cy, fh - cy) * a)
                val w = w0.coerceIn(min(minWa, maxW), maxW)
                val h = w / a
                if (handle == Handle.RIGHT) r = l + w else l = r - w
                t = cy - h / 2; b = cy + h / 2
            }
            Handle.TOP, Handle.BOTTOM -> {
                val cx = (l + r) / 2
                val h0 = if (handle == Handle.BOTTOM) b + dy - t else b - (t + dy)
                val maxH = min(if (handle == Handle.BOTTOM) fh - t else b, 2 * min(cx, fw - cx) / a)
                val h = h0.coerceIn(min(minWa / a, maxH), maxH)
                val w = h * a
                if (handle == Handle.BOTTOM) b = t + h else t = b - h
                l = cx - w / 2; r = cx + w / 2
            }
            Handle.MOVE -> {}
        }
        return norm(l, t, r, b, fw, fh)
    }

    private fun norm(l: Double, t: Double, r: Double, b: Double, fw: Double, fh: Double) =
        NormRect((l / fw).toFloat(), (t / fh).toFloat(), (r / fw).toFloat(), (b / fh).toFloat()).clampUnit()

    /** The crop after turning the photo 90° anticlockwise. */
    fun rotateRectAnticlockwise(r: NormRect): NormRect = NormRect(r.top, 1f - r.right, r.bottom, 1f - r.left)

    fun flipRect(r: NormRect): NormRect = NormRect(1f - r.right, r.top, 1f - r.left, r.bottom)

    /** Turn the whole geometry 90° anticlockwise (the Rotate button), keeping the crop on the same content. */
    fun rotateAnticlockwise(g: Geometry): Geometry = g.copy(
        quarterTurns = (g.quarterTurns + 3) % 4,
        crop = rotateRectAnticlockwise(g.crop),
        // The old top edge becomes the left edge and the old left edge the bottom.
        vertical = if (g.horizontal == 0f) 0f else -g.horizontal,
        horizontal = g.vertical,
        aspect = when (g.aspect) {
            AspectChoice.R9_16 -> AspectChoice.R16_9
            AspectChoice.R16_9 -> AspectChoice.R9_16
            AspectChoice.R4_5, AspectChoice.R3_2 -> AspectChoice.FREEFORM
            else -> g.aspect
        },
    )

    /**
     * Flip horizontally in the turned frame. The straighten and horizontal-perspective
     * directions mirror too, so the picture stays as it looked, only mirrored.
     */
    fun flip(g: Geometry): Geometry = g.copy(
        flipH = !g.flipH,
        crop = flipRect(g.crop),
        straighten = -g.straighten,
        horizontal = -g.horizontal,
    )
}
