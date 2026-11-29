package com.iwankurnia.gallery.feature.editor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColourMathsTest {
    private fun rgb(m: FloatArray, r: Int, g: Int, b: Int) = ColourMaths.applyTo(m, r.toFloat(), g.toFloat(), b.toFloat())

    @Test fun noEditIsIdentity() {
        assertTrue(ColourMaths.isIdentity(ColourMaths.colourMatrix(EditState(), fallback = false)))
        assertTrue(ColourMaths.isIdentity(ColourMaths.colourMatrix(EditState(), fallback = true)))
        assertTrue(ColourMaths.isIdentity(ColourMaths.filterMatrix(FilterPreset.ORIGINAL)))
    }

    @Test fun concatWithIdentity() {
        val m = ColourMaths.saturation(0.3f)
        assertArrayEquals(m, ColourMaths.concat(ColourMaths.identity(), m), 1e-6f)
        assertArrayEquals(m, ColourMaths.concat(m, ColourMaths.identity()), 1e-6f)
    }

    @Test fun concatAppliesInOrder() {
        // Add 10 then double = 2x + 20; double then add 10 = 2x + 10.
        val add = ColourMaths.scale(1f, 1f, 1f, 10f)
        val dbl = ColourMaths.gain(2f)
        assertEquals(120f, rgb(ColourMaths.concat(add, dbl), 50, 50, 50)[0], 1e-3f)
        assertEquals(110f, rgb(ColourMaths.concat(dbl, add), 50, 50, 50)[0], 1e-3f)
    }

    @Test fun zeroSaturationIsGrey() {
        val out = rgb(ColourMaths.saturation(0f), 200, 40, 90)
        assertEquals(out[0], out[1], 1e-3f)
        assertEquals(out[1], out[2], 1e-3f)
    }

    @Test fun saturationKeepsGreys() {
        val out = rgb(ColourMaths.saturation(1.8f), 120, 120, 120)
        assertArrayEquals(floatArrayOf(120f, 120f, 120f), out, 1e-3f)
    }

    @Test fun contrastPivotsAroundMidGrey() {
        val m = ColourMaths.contrast(1.5f)
        assertEquals(127.5f, rgb(m, 127, 127, 127)[0], 1f)
        assertTrue(rgb(m, 200, 200, 200)[0] > 200f)
        assertTrue(rgb(m, 50, 50, 50)[0] < 50f)
    }

    @Test fun exposureDirection() {
        val up = ColourMaths.colourMatrix(EditState().with(Adjust.EXPOSURE, 100f), false)
        val down = ColourMaths.colourMatrix(EditState().with(Adjust.EXPOSURE, -100f), false)
        assertEquals(200f, rgb(up, 100, 100, 100)[0], 1e-3f)
        assertEquals(50f, rgb(down, 100, 100, 100)[0], 1e-3f)
    }

    @Test fun warmthMovesRedAgainstBlue() {
        val warm = rgb(ColourMaths.colourMatrix(EditState().with(Adjust.WARMTH, 60f), false), 100, 100, 100)
        assertTrue(warm[0] > 100f && warm[2] < 100f)
        val cool = rgb(ColourMaths.colourMatrix(EditState().with(Adjust.WARMTH, -60f), false), 100, 100, 100)
        assertTrue(cool[0] < 100f && cool[2] > 100f)
    }

    @Test fun blackPointCrushesAndLifts() {
        val crush = ColourMaths.colourMatrix(EditState().with(Adjust.BLACK_POINT, 100f), false)
        assertEquals(0f, rgb(crush, 20, 20, 20)[0], 1e-3f)
        assertEquals(255f, rgb(crush, 255, 255, 255)[0], 1e-2f)
        val lift = ColourMaths.colourMatrix(EditState().with(Adjust.BLACK_POINT, -100f), false)
        assertTrue(rgb(lift, 0, 0, 0)[0] > 20f)
    }

    @Test fun filterStrengthBlends() {
        val full = ColourMaths.colourMatrix(EditState(filter = FilterPreset.MONO, filterStrength = 100f), false)
        val none = ColourMaths.colourMatrix(EditState(filter = FilterPreset.MONO, filterStrength = 0f), false)
        val half = ColourMaths.colourMatrix(EditState(filter = FilterPreset.MONO, filterStrength = 50f), false)
        assertTrue(ColourMaths.isIdentity(none))
        val c = rgb(full, 200, 40, 90)
        assertEquals(c[0], c[2], 1e-3f)
        val h = rgb(half, 200, 40, 90)
        assertEquals((200f + c[0]) / 2f, h[0], 1e-2f)
    }

    @Test fun monoFiltersAreGrey() {
        for (f in listOf(FilterPreset.MONO, FilterPreset.SILVER, FilterPreset.INK)) {
            val out = rgb(ColourMaths.filterMatrix(f), 30, 160, 220)
            assertEquals(f.name, out[0], out[1], 1e-3f)
            assertEquals(f.name, out[1], out[2], 1e-3f)
        }
    }

    @Test fun fallbackApproximatesShaderControls() {
        val s = EditState().with(Adjust.SHADOWS, 80f)
        assertTrue(ColourMaths.isIdentity(ColourMaths.colourMatrix(s, fallback = false)))
        assertTrue(rgb(ColourMaths.colourMatrix(s, fallback = true), 10, 10, 10)[0] > 10f)
    }

    @Test fun toneParams() {
        val t = ToneParams.of(EditState().with(Adjust.VIGNETTE, 50f).with(Adjust.SHARPNESS, -20f))
        assertEquals(0.5f, t.vignette, 1e-6f)
        assertEquals(-0.2f, t.sharpness, 1e-6f)
        assertTrue(ToneParams.of(EditState().with(Adjust.EXPOSURE, 50f)).isZero)
    }
}
