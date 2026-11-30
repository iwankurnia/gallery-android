package com.iwankurnia.gallery.feature.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pinch levels, swipe-to-close thresholds and the long-press preview layout. */
class GestureMathsTest {
    // Library levels: Years 0, Months 1, Days 2, All 3.
    @Test fun smallPinchesChangeNothing() {
        assertEquals(2, pinchStep(2, 1.0f, 4))
        assertEquals(2, pinchStep(2, 1.15f, 4))
        assertEquals(2, pinchStep(2, 0.87f, 4))
    }

    @Test fun spreadMovesToBiggerTiles() {
        assertEquals(1, pinchStep(2, 1.2f, 4))
        assertEquals(1, pinchStep(2, 2.0f, 4))
        assertEquals(0, pinchStep(2, 2.2f, 4)) // 1.2 * 1.8 = 2.16: two steps
        assertEquals(0, pinchStep(1, 9f, 4)) // clamped at Years
    }

    @Test fun pinchMovesToMoreTiles() {
        assertEquals(3, pinchStep(2, 0.8f, 4))
        assertEquals(3, pinchStep(3, 0.2f, 4)) // clamped at All
        assertEquals(2, pinchStep(0, 0.45f, 4)) // two steps
    }

    @Test fun badScalesAreIgnored() {
        assertEquals(1, pinchStep(1, Float.NaN, 4))
        assertEquals(1, pinchStep(1, 0f, 4))
        assertEquals(0, pinchStep(5, 1f, 0))
    }

    @Test fun livePinchStepsSooner() {
        assertEquals(2, pinchStep(2, 1.1f, 4, LIVE_PINCH_THRESHOLD, LIVE_PINCH_STEP))
        assertEquals(1, pinchStep(2, 1.2f, 4, LIVE_PINCH_THRESHOLD, LIVE_PINCH_STEP))
        assertEquals(0, pinchStep(2, 1.7f, 4, LIVE_PINCH_THRESHOLD, LIVE_PINCH_STEP)) // 1.15 * 1.4 = 1.61: two steps
        assertEquals(3, pinchStep(2, 0.85f, 4, LIVE_PINCH_THRESHOLD, LIVE_PINCH_STEP))
    }

    @Test fun listColumnsUseTheSameStepping() {
        // Lists: 2, 3, 4, 5 columns; default 3 is level 1.
        assertEquals(1, columnLevel(3))
        assertEquals(3, columnLevel(9)) // nearest
        assertEquals(0, columnLevel(1))
        assertEquals(2, LIST_COLUMNS[pinchStep(columnLevel(3), 1.3f, LIST_COLUMNS.size)])
        assertEquals(4, LIST_COLUMNS[pinchStep(columnLevel(3), 0.8f, LIST_COLUMNS.size)])
        assertEquals(5, LIST_COLUMNS[pinchStep(columnLevel(3), 0.4f, LIST_COLUMNS.size)])
        assertEquals(2, LIST_COLUMNS[pinchStep(columnLevel(2), 3f, LIST_COLUMNS.size)])
    }

    @Test fun columnChoicesAreRememberedPerKind() {
        assertEquals("album", listKind(com.iwankurnia.gallery.core.model.MediaSource.InAlbum("a")))
        assertEquals("folder", listKind(com.iwankurnia.gallery.core.model.MediaSource.InBucket(1, "Camera")))
        assertEquals("favourites", listKind(com.iwankurnia.gallery.core.model.MediaSource.Favourites))
        SessionColumns.set("test-kind", 5)
        assertEquals(5, SessionColumns.get("test-kind"))
        assertEquals(DEFAULT_LIST_COLUMNS, SessionColumns.get("never-set"))
    }

    @Test fun swipeClosesPastAQuarterOrOnAFling() {
        val h = 2000f
        val fling = 3000f
        assertFalse(swipeShouldClose(0f, h, 9000f, fling)) // no pull, no close
        assertFalse(swipeShouldClose(400f, h, 0f, fling))
        assertTrue(swipeShouldClose(500f, h, 0f, fling))
        assertTrue(swipeShouldClose(60f, h, 3200f, fling))
        assertFalse(swipeShouldClose(60f, h, -5000f, fling)) // flicked back up
        assertFalse(swipeShouldClose(600f, 0f, 0f, fling))
    }

    @Test fun swipeVisualsFollowTheFinger() {
        val none = swipeVisuals(0f, 2000f)
        assertEquals(SwipeVisuals(0f, 1f, 0f, 0f), none)
        val half = swipeVisuals(1000f, 2000f)
        assertEquals(1000f, half.translationY, 1e-6f)
        assertEquals(0.92f, half.scale, 1e-6f)
        assertEquals(32f, half.cornerDp, 1e-6f)
        assertEquals(0.5f, half.dim, 1e-6f)
        val small = swipeVisuals(100f, 2000f)
        assertTrue(small.scale < 1f && small.scale > 0.98f)
        assertTrue(small.cornerDp in 1f..32f)
    }

    @Test fun previewCardFitsWithItsMenu() {
        // Portrait phone 1080 x 2400, landscape photo: card is 85% wide and keeps 3:2.
        val l = previewLayout(1080f, 2400f, 1.5f, menuHeight = 900f, insetTop = 100f, insetBottom = 60f, gap = 40f)
        assertEquals(918f, l.cardWidth, 0.5f)
        assertEquals(612f, l.cardHeight, 0.5f)
        assertEquals((1080f - 918f) / 2f, l.cardLeft, 0.5f)
        assertEquals(l.cardTop + l.cardHeight + 40f, l.menuTop, 0.01f)
        assertTrue(l.menuTop + 900f <= 2400f - 60f)
    }

    @Test fun tallPhotosShrinkToFit() {
        val l = previewLayout(1080f, 2400f, 0.5f, menuHeight = 900f, insetTop = 100f, insetBottom = 60f, gap = 40f)
        val avail = 2400f - 100f - 60f - 120f - 900f
        assertEquals(avail, l.cardHeight, 0.5f)
        assertEquals(avail * 0.5f, l.cardWidth, 0.5f)
        assertTrue(l.cardTop >= 140f)
    }

    @Test fun displayAspectHonoursRotation() {
        assertEquals(1.5f, displayAspect(3000, 2000, 0), 1e-6f)
        assertEquals(2f / 3f, displayAspect(3000, 2000, 90), 1e-6f)
        assertEquals(1f, displayAspect(0, 0, 0), 1e-6f)
    }
}
