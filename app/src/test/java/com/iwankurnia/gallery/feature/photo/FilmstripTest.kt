package com.iwankurnia.gallery.feature.photo

import org.junit.Assert.assertEquals
import org.junit.Test

class FilmstripTest {
    private val current = 52f
    private val other = 30f
    private val gap = 3f

    private fun centre(i: Int, pos: Float) = filmstripCentre(i, pos, current, other, gap)

    @Test
    fun atRestMatchesTheOldFixedRow() {
        // Current photo in the middle, neighbours 44 then 33 apart, as the plain Row laid them out.
        assertEquals(0f, centre(10, 10f), 0.001f)
        assertEquals(44f, centre(11, 10f), 0.001f)
        assertEquals(77f, centre(12, 10f), 0.001f)
        assertEquals(110f, centre(13, 10f), 0.001f)
        assertEquals(-44f, centre(9, 10f), 0.001f)
        assertEquals(-110f, centre(7, 10f), 0.001f)
    }

    @Test
    fun slidesSmoothlyAcrossAPageChange() {
        for (i in 6..15) {
            assertEquals("thumb $i", centre(i, 11f), centre(i, 10.9999f), 0.01f)
        }
    }

    @Test
    fun halfWayTheTwoPhotosShareTheMiddle() {
        assertEquals(-22f, centre(10, 10.5f), 0.001f)
        assertEquals(22f, centre(11, 10.5f), 0.001f)
        assertEquals(41f, filmstripWidth(0.5f, current, other), 0.001f)
    }

    @Test
    fun movesTheWaySwipeGoes() {
        // Swiping towards the next photo slides every thumbnail left.
        for (i in 7..14) assertEquals(true, centre(i, 10.3f) < centre(i, 10f))
    }

    @Test
    fun fadesOutPastTheWindow() {
        assertEquals(1f, filmstripAlpha(0f), 0.001f)
        assertEquals(0.8f, filmstripAlpha(1f), 0.001f)
        assertEquals(0.8f, filmstripAlpha(3f), 0.001f)
        assertEquals(0.4f, filmstripAlpha(3.5f), 0.001f)
        assertEquals(0f, filmstripAlpha(4f), 0.001f)
    }
}
