package com.iwankurnia.gallery.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class GeometryMathsTest {
    private val eps = 1e-6

    private fun assertPt(expected: Pt, actual: Pt, tol: Double = 1e-6) {
        assertEquals("x", expected.x, actual.x, tol)
        assertEquals("y", expected.y, actual.y, tol)
    }

    private fun assertRect(expected: NormRect, actual: NormRect, tol: Float = 1e-4f) {
        assertEquals("left", expected.left, actual.left, tol)
        assertEquals("top", expected.top, actual.top, tol)
        assertEquals("right", expected.right, actual.right, tol)
        assertEquals("bottom", expected.bottom, actual.bottom, tol)
    }

    @Test fun matrixInverse() {
        val m = Mat3.translate(10.0, -4.0) * Mat3.rotate(30.0) * Mat3.scale(2.0, 0.5)
        val inv = m.inverse()!!
        val p = Pt(3.0, 7.0)
        assertPt(p, inv.map(m.map(p)))
    }

    @Test fun homographyMapsCorners() {
        val src = listOf(Pt(0.0, 0.0), Pt(4.0, 0.0), Pt(4.0, 3.0), Pt(0.0, 3.0))
        val dst = listOf(Pt(1.0, 0.5), Pt(3.0, 0.0), Pt(4.5, 3.0), Pt(-0.5, 2.5))
        val h = Mat3.homography(src, dst)
        for (i in 0 until 4) assertPt(dst[i], h.map(src[i]), 1e-9)
    }

    @Test fun identityGeometryIsIdentity() {
        assertEquals(1.0, GeometryMaths.autoZoom(4000.0, 3000.0, 0.0, 0.0, 0.0), eps)
        val m = GeometryMaths.sourceToOutput(Geometry(), 4000.0, 3000.0, 4000.0, 3000.0)
        assertPt(Pt(123.0, 456.0), m.map(Pt(123.0, 456.0)))
    }

    @Test fun straightenZoomMatchesClosedForm() {
        // Covering a w x h frame with a copy rotated by t needs cos t + sin t * max(w/h, h/w).
        for (deg in listOf(5.0, 10.0, 30.0, -20.0, 45.0)) {
            val t = Math.toRadians(kotlin.math.abs(deg))
            val expected = cos(t) + sin(t) * (4000.0 / 3000.0)
            assertEquals("deg $deg", expected, GeometryMaths.autoZoom(4000.0, 3000.0, deg, 0.0, 0.0), 1e-9)
        }
        assertEquals(sqrt(2.0), GeometryMaths.autoZoom(1000.0, 1000.0, 45.0, 0.0, 0.0), 1e-9)
    }

    @Test fun straightenLeavesNoEmptyCorners() {
        // Every output corner must map back inside the source.
        val g = Geometry(straighten = 12f, vertical = 20f, horizontal = -15f)
        val m = GeometryMaths.sourceToOutput(g, 4000.0, 3000.0, 4000.0, 3000.0)
        val inv = m.inverse()!!
        for (c in listOf(Pt(0.0, 0.0), Pt(4000.0, 0.0), Pt(4000.0, 3000.0), Pt(0.0, 3000.0))) {
            val s = inv.map(c)
            assertTrue("$s", s.x >= -1e-6 && s.x <= 4000 + 1e-6 && s.y >= -1e-6 && s.y <= 3000 + 1e-6)
        }
    }

    @Test fun perspectiveQuadShape() {
        val q = GeometryMaths.perspectiveQuad(400.0, 300.0, 45.0, 0.0)
        val top = q[1].x - q[0].x
        val bottom = q[2].x - q[3].x
        assertEquals(400.0 * 1.35, top, eps)
        assertEquals(400.0 * 0.65, bottom, eps)
        // The slanted sides decide the zoom: at y = h/2 the scaled side must reach x = -w/2,
        // -0.5 w s + 0.175 w <= -0.5 w, so s = 1.35.
        assertEquals(1.35, GeometryMaths.autoZoom(400.0, 300.0, 0.0, 45.0, 0.0), 1e-6)
        assertEquals(GeometryMaths.frameCorners(400.0, 300.0), GeometryMaths.perspectiveQuad(400.0, 300.0, 0.0, 0.0))
    }

    @Test fun quarterTurnsSwapSizeAndMapCorners() {
        assertEquals(3000.0 to 4000.0, GeometryMaths.turnedSize(4000.0, 3000.0, 1))
        assertEquals(4000.0 to 3000.0, GeometryMaths.turnedSize(4000.0, 3000.0, 2))
        val cw = GeometryMaths.orientMatrix(4000.0, 3000.0, 1, false)
        // Clockwise: the top-left corner ends top-right.
        assertPt(Pt(3000.0, 0.0), cw.map(Pt(0.0, 0.0)))
        assertPt(Pt(0.0, 4000.0), cw.map(Pt(4000.0, 3000.0)))
        val full = GeometryMaths.orientMatrix(4000.0, 3000.0, 4, false)
        assertPt(Pt(17.0, 29.0), full.map(Pt(17.0, 29.0)))
        val flip = GeometryMaths.orientMatrix(4000.0, 3000.0, 0, true)
        assertPt(Pt(3990.0, 5.0), flip.map(Pt(10.0, 5.0)))
    }

    @Test fun cropMapsToOutput() {
        val g = Geometry(crop = NormRect(0.25f, 0.5f, 0.75f, 1f))
        assertEquals(2000.0 to 1500.0, GeometryMaths.outputSize(g, 4000.0, 3000.0))
        val m = GeometryMaths.sourceToOutput(g, 4000.0, 3000.0, 200.0, 150.0)
        assertPt(Pt(0.0, 0.0), m.map(Pt(1000.0, 1500.0)))
        assertPt(Pt(200.0, 150.0), m.map(Pt(3000.0, 3000.0)))
        assertEquals(4000.0 to 3000.0, GeometryMaths.outputSize(g, 4000.0, 3000.0, ignoreCrop = true))
    }

    @Test fun fitAspectSquare() {
        val r = GeometryMaths.fitAspect(NormRect(), 1.0, 4000.0, 3000.0)
        assertRect(NormRect(0.125f, 0f, 0.875f, 1f), r)
        // Centred where the old crop was, but kept inside.
        val shifted = GeometryMaths.fitAspect(NormRect(0.8f, 0f, 1f, 1f), 1.0, 4000.0, 3000.0)
        assertRect(NormRect(0.25f, 0f, 1f, 1f), shifted)
    }

    @Test fun fitAspectPortraitInLandscape() {
        val r = GeometryMaths.fitAspect(NormRect(), 9.0 / 16.0, 4000.0, 3000.0)
        val wPx = r.width * 4000
        val hPx = r.height * 3000
        assertEquals(9.0 / 16.0, (wPx / hPx).toDouble(), 1e-4)
        assertEquals(1f, r.height, 1e-5f)
    }

    @Test fun freeDragStaysInsideAndAboveMinimum() {
        val start = NormRect(0.2f, 0.2f, 0.8f, 0.8f)
        val r = GeometryMaths.drag(start, GeometryMaths.Handle.TOP_LEFT, -10000.0, -10000.0, null, 1000.0, 1000.0, 50.0)
        assertRect(NormRect(0f, 0f, 0.8f, 0.8f), r)
        val small = GeometryMaths.drag(start, GeometryMaths.Handle.RIGHT, -10000.0, 0.0, null, 1000.0, 1000.0, 50.0)
        assertEquals(0.05f, small.width, 1e-4f)
        val moved = GeometryMaths.drag(start, GeometryMaths.Handle.MOVE, 500.0, -500.0, null, 1000.0, 1000.0, 50.0)
        assertRect(NormRect(0.4f, 0f, 1f, 0.6f), moved)
    }

    @Test fun ratioDragKeepsShape() {
        val fw = 4000.0
        val fh = 3000.0
        val start = GeometryMaths.fitAspect(NormRect(0.3f, 0.3f, 0.6f, 0.6f), 1.0, fw, fh).let {
            GeometryMaths.drag(it, GeometryMaths.Handle.BOTTOM_RIGHT, -1500.0, -1500.0, 1.0, fw, fh, 100.0)
        }
        fun ratioOf(r: NormRect) = (r.width * fw) / (r.height * fh)
        assertEquals(1.0, ratioOf(start), 1e-3)
        for (h in GeometryMaths.Handle.entries) {
            val r = GeometryMaths.drag(start, h, 700.0, 300.0, 1.0, fw, fh, 100.0)
            assertEquals("handle $h", 1.0, ratioOf(r), 1e-3)
            assertTrue("$h inside", r.left >= 0f && r.top >= 0f && r.right <= 1f && r.bottom <= 1f)
        }
        // Dragging far out is clamped to the frame with the ratio intact.
        val big = GeometryMaths.drag(start, GeometryMaths.Handle.BOTTOM_RIGHT, 9000.0, 9000.0, 1.0, fw, fh, 100.0)
        assertEquals(1.0, ratioOf(big), 1e-3)
        assertTrue(big.right <= 1f && big.bottom <= 1f)
    }

    @Test fun rotatingFourTimesIsIdentity() {
        val g = Geometry(crop = NormRect(0.1f, 0.2f, 0.7f, 0.9f), vertical = 10f, horizontal = -5f, straighten = 3f)
        var r = g
        repeat(4) { r = GeometryMaths.rotateAnticlockwise(r) }
        assertRect(g.crop, r.crop)
        assertEquals(0, r.quarterTurns)
        assertEquals(g.vertical, r.vertical, 1e-6f)
        assertEquals(g.horizontal, r.horizontal, 1e-6f)
        assertEquals(g.straighten, r.straighten, 1e-6f)
    }

    @Test fun rotateKeepsTheSamePicture() {
        // After Rotate, every source point lands where the old picture's point would land rotated anticlockwise.
        val sw = 4000.0
        val sh = 3000.0
        val g = Geometry(crop = NormRect(0.1f, 0.2f, 0.7f, 0.9f), vertical = 12f, horizontal = -8f, straighten = 6f)
        val r = GeometryMaths.rotateAnticlockwise(g)
        val (ow, oh) = GeometryMaths.outputSize(g, sw, sh)
        val (rw, rh) = GeometryMaths.outputSize(r, sw, sh)
        assertEquals(ow, rh, 1e-3)
        assertEquals(oh, rw, 1e-3)
        val before = GeometryMaths.sourceToOutput(g, sw, sh, ow, oh)
        val after = GeometryMaths.sourceToOutput(r, sw, sh, rw, rh)
        for (p in listOf(Pt(1500.0, 1400.0), Pt(2200.0, 1800.0), Pt(1900.0, 1200.0))) {
            val b = before.map(p)
            val expected = Pt(b.y, ow - b.x) // anticlockwise in a ow x oh picture
            assertPt(expected, after.map(p), 1e-2)
        }
    }

    @Test fun flipMirrorsThePicture() {
        val sw = 4000.0
        val sh = 3000.0
        val g = Geometry(crop = NormRect(0.1f, 0.2f, 0.7f, 0.9f), horizontal = 9f, vertical = 4f, straighten = 7f)
        val f = GeometryMaths.flip(g)
        val (ow, oh) = GeometryMaths.outputSize(g, sw, sh)
        val before = GeometryMaths.sourceToOutput(g, sw, sh, ow, oh)
        val after = GeometryMaths.sourceToOutput(f, sw, sh, ow, oh)
        for (p in listOf(Pt(1500.0, 1400.0), Pt(2200.0, 1800.0))) {
            // The flipped picture shows each source point at the mirrored place.
            val b = before.map(p)
            assertPt(Pt(ow - b.x, b.y), after.map(p), 1e-2)
        }
        val back = GeometryMaths.flip(f)
        assertEquals(false, back.flipH)
        assertEquals(g.straighten, back.straighten, 1e-6f)
        assertRect(g.crop, back.crop)
    }

    @Test fun aspectChoices() {
        assertEquals(null, GeometryMaths.aspectRatio(AspectChoice.FREEFORM, 4.0, 3.0))
        assertEquals(4.0 / 3.0, GeometryMaths.aspectRatio(AspectChoice.ORIGINAL, 4.0, 3.0)!!, eps)
        assertEquals(16.0 / 9.0, GeometryMaths.aspectRatio(AspectChoice.R16_9, 4.0, 3.0)!!, 1e-6)
    }
}
