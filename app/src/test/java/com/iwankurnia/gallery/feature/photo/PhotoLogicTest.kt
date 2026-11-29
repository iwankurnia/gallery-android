package com.iwankurnia.gallery.feature.photo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PhotoTextTest {
    private val zone = ZoneId.of("Asia/Jakarta")
    private fun at(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private val now = at(2026, 11, 29, 18, 0) // a Sunday

    @Test fun todayAndYesterday() {
        assertEquals("Today", PhotoText.dayLabel(at(2026, 11, 29, 0, 5), now, zone))
        assertEquals("Yesterday", PhotoText.dayLabel(at(2026, 11, 28, 23, 59), now, zone))
    }

    @Test fun weekdayWithinAWeekThenFullDate() {
        assertEquals("Thursday", PhotoText.dayLabel(at(2026, 11, 26), now, zone))
        assertEquals("Monday", PhotoText.dayLabel(at(2026, 11, 23), now, zone))
        assertEquals("22 Nov 2026", PhotoText.dayLabel(at(2026, 11, 22), now, zone))
        assertEquals("27 Nov 2025", PhotoText.dayLabel(at(2025, 11, 27), now, zone))
    }

    @Test fun futureDatesGetTheFullDate() {
        assertEquals("1 Dec 2026", PhotoText.dayLabel(at(2026, 12, 1), now, zone))
    }

    @Test fun timeIn24And12Hour() {
        assertEquals("17:42", PhotoText.time(at(2026, 11, 29, 17, 42), zone, use24h = true))
        assertEquals("09:05", PhotoText.time(at(2026, 11, 29, 9, 5), zone, use24h = true))
        assertEquals("5:42 pm", PhotoText.time(at(2026, 11, 29, 17, 42), zone, use24h = false))
    }

    @Test fun fullDate() {
        assertEquals("Saturday 28 November 2026", PhotoText.fullDate(at(2026, 11, 28), zone))
        assertEquals("Sunday 29 November 2026", PhotoText.fullDate(at(2026, 11, 29), zone))
    }

    @Test fun utcOffsets() {
        assertEquals("UTC+7", PhotoText.utcOffset(7 * 3600))
        assertEquals("UTC+5:30", PhotoText.utcOffset(5 * 3600 + 1800))
        assertEquals("UTC-3", PhotoText.utcOffset(-3 * 3600))
        assertEquals("UTC", PhotoText.utcOffset(0))
        assertEquals("UTC+7", PhotoText.utcOffset(now, zone))
    }

    @Test fun exposureTimes() {
        assertEquals("1/120 s", PhotoText.exposure(1.0 / 120))
        assertEquals("1/120 s", PhotoText.exposure(0.008333))
        assertEquals("1/4000 s", PhotoText.exposure(0.00025))
        assertEquals("1/2 s", PhotoText.exposure(0.5))
        assertEquals("0.4 s", PhotoText.exposure(0.4))
        assertEquals("1 s", PhotoText.exposure(1.0))
        assertEquals("2.5 s", PhotoText.exposure(2.5))
        assertEquals("30 s", PhotoText.exposure(30.0))
        assertEquals("", PhotoText.exposure(0.0))
    }

    @Test fun cameraChips() {
        assertEquals("f/1.7", PhotoText.aperture(1.7))
        assertEquals("f/2", PhotoText.aperture(2.0))
        assertEquals("f/1.8", PhotoText.aperture(1.79))
        assertEquals("24 mm", PhotoText.focalLength(24.0))
        assertEquals("6.9 mm", PhotoText.focalLength(6.9))
        assertEquals("ISO 64", PhotoText.iso(64))
        assertEquals("0 EV", PhotoText.exposureBias(0.0))
        assertEquals("0 EV", PhotoText.exposureBias(0.01))
        assertEquals("+0.3 EV", PhotoText.exposureBias(1.0 / 3))
        assertEquals("-0.7 EV", PhotoText.exposureBias(-2.0 / 3))
        assertEquals("-1 EV", PhotoText.exposureBias(-1.0))
    }

    @Test fun coordinatesAndResolution() {
        assertEquals("-6.13520, 106.81330", PhotoText.coordinates(-6.1352, 106.8133))
        assertEquals("4080 × 3072", PhotoText.resolution(4080, 3072, 0))
        assertEquals("3072 × 4080", PhotoText.resolution(4080, 3072, 90))
        assertEquals("", PhotoText.resolution(0, 0, 0))
    }

    @Test fun fileNames() {
        assertEquals("IMG_1" to ".jpg", PhotoText.splitName("IMG_1.jpg"))
        assertEquals("archive.tar" to ".gz", PhotoText.splitName("archive.tar.gz"))
        assertEquals("README" to "", PhotoText.splitName("README"))
        assertEquals(".hidden" to "", PhotoText.splitName(".hidden"))
        assertEquals("Beachday", PhotoText.cleanFileName("Beach/day"))
        assertEquals("a b", PhotoText.cleanFileName(" a b "))
        assertNull(PhotoText.cleanFileName(" ... "))
        assertNull(PhotoText.cleanFileName("///"))
    }
}

class CopyRulesTest {
    @Test fun photosOnlyIntoDcimAndPictures() {
        assertTrue(canCopyInto("DCIM/Camera/", isVideo = false))
        assertTrue(canCopyInto("Pictures/Screenshots/", isVideo = false))
        assertFalse(canCopyInto("Movies/", isVideo = false))
        assertFalse(canCopyInto("Download/", isVideo = false))
        assertFalse(canCopyInto("WhatsApp/Media/WhatsApp Images/", isVideo = false))
    }

    @Test fun videosAlsoIntoMovies() {
        assertTrue(canCopyInto("Movies/Clips/", isVideo = true))
        assertTrue(canCopyInto("DCIM/Camera/", isVideo = true))
        assertFalse(canCopyInto("Music/", isVideo = true))
    }
}

class ResolveIndexTest {
    @Test fun keepsTheSameItemWhenOthersMove() {
        assertEquals(3, resolveIndex(listOf(9L, 1, 2, 5, 7), currentId = 5, previousIndex = 2))
    }

    @Test fun showsTheNeighbourWhenTheItemGoes() {
        // 5 was at index 2 and was trashed: 7 slid into its place.
        assertEquals(2, resolveIndex(listOf(1L, 2, 7), currentId = 5, previousIndex = 2))
    }

    @Test fun lastItemGoneShowsTheNewLast() {
        assertEquals(1, resolveIndex(listOf(1L, 2), currentId = 7, previousIndex = 2))
    }

    @Test fun emptyListMeansClose() {
        assertNull(resolveIndex(emptyList(), currentId = 7, previousIndex = 0))
    }
}

class DragRulesTest {
    private val h = 2400f
    private val fling = 3000f

    @Test fun slowDragMustPassFifteenPercent() {
        assertFalse(DragRules.shouldDismiss(300f, 0f, h, fling))
        assertTrue(DragRules.shouldDismiss(400f, 0f, h, fling))
    }

    @Test fun quickFlickClosesEarly() {
        assertTrue(DragRules.shouldDismiss(100f, 3500f, h, fling))
        // ...but not a twitch.
        assertFalse(DragRules.shouldDismiss(20f, 3500f, h, fling))
        assertFalse(DragRules.shouldDismiss(-100f, 3500f, h, fling))
    }

    @Test fun progressAndScale() {
        assertEquals(0f, DragRules.dismissProgress(0f, h), 0.001f)
        assertEquals(0.5f, DragRules.dismissProgress(600f, h), 0.001f)
        assertEquals(1f, DragRules.dismissProgress(5000f, h), 0.001f)
        assertEquals(1f, DragRules.dismissScale(0f), 0.001f)
        assertEquals(0.75f, DragRules.dismissScale(1f), 0.001f)
    }

    @Test fun swipeUpOpensDetails() {
        assertTrue(DragRules.shouldOpenInfo(200f, 0f, 180f, fling))
        assertFalse(DragRules.shouldOpenInfo(100f, 0f, 180f, fling))
        assertTrue(DragRules.shouldOpenInfo(60f, 4000f, 180f, fling))
    }

    @Test fun rubberBandNeverPassesTheLimit() {
        assertEquals(0f, DragRules.rubberBand(0f, 300f), 0.001f)
        assertTrue(DragRules.rubberBand(-10_000f, 300f) > -300f)
        assertTrue(DragRules.rubberBand(-100f, 300f) in -100f..0f)
    }

    @Test fun peekCommitsPastFortyPercent() {
        assertFalse(DragRules.peekCommits(400f, 1080f))
        assertTrue(DragRules.peekCommits(450f, 1080f))
    }
}

class ZoomMathTest {
    @Test fun fitLandscapeInPortrait() {
        val (w, h) = ZoomMath.fit(1080f, 2400f, 4000f, 3000f)
        assertEquals(1080f, w, 0.01f)
        assertEquals(810f, h, 0.01f)
    }

    @Test fun noPanAtOneTimes() {
        val (x, y) = ZoomMath.clamp(200f, 300f, 1f, 1080f, 2400f, 1080f, 810f)
        assertEquals(0f, x, 0.01f)
        assertEquals(0f, y, 0.01f)
    }

    @Test fun panLimitsWhenZoomed() {
        // At 4x the photo is 4320 x 3240: 1620 spare each side horizontally, 420 vertically.
        val (mx, my) = ZoomMath.maxOffset(4f, 1080f, 2400f, 1080f, 810f)
        assertEquals(1620f, mx, 0.01f)
        assertEquals(420f, my, 0.01f)
    }

    @Test fun zoomKeepsTheFocusPointStill() {
        val cx = 540f
        val cy = 1200f
        val fx = 800f
        val fy = 900f
        val (ox, oy) = ZoomMath.zoomAbout(1f, 0f, 0f, 2.5f, fx, fy, cx, cy)
        // The content point under the finger maps back to the same screen point.
        val qx = (fx - cx) / 1f
        val qy = (fy - cy) / 1f
        assertEquals(fx, cx + qx * 2.5f + ox, 0.01f)
        assertEquals(fy, cy + qy * 2.5f + oy, 0.01f)
    }

    @Test fun panMovesWithTheFingers() {
        val (ox, oy) = ZoomMath.zoomAbout(2f, 10f, 20f, 2f, 500f, 500f, 540f, 1200f, panX = 30f, panY = -15f)
        assertEquals(40f, ox, 0.01f)
        assertEquals(5f, oy, 0.01f)
    }
}

class SlideshowRulesTest {
    @Test fun secondsCycle() {
        assertEquals(5, SlideshowRules.nextSeconds(3))
        assertEquals(8, SlideshowRules.nextSeconds(5))
        assertEquals(3, SlideshowRules.nextSeconds(8))
        assertEquals(3, SlideshowRules.nextSeconds(7))
    }

    @Test fun nextAndPreviousWithAndWithoutLoop() {
        assertEquals(1, SlideshowRules.next(0, 3, loop = false))
        assertNull(SlideshowRules.next(2, 3, loop = false))
        assertEquals(0, SlideshowRules.next(2, 3, loop = true))
        assertNull(SlideshowRules.previous(0, 3, loop = false))
        assertEquals(2, SlideshowRules.previous(0, 3, loop = true))
        assertNull(SlideshowRules.next(0, 0, loop = true))
    }

    @Test fun overallProgress() {
        assertEquals(0f, SlideshowRules.overall(0, 4, 0f), 0.001f)
        assertEquals(0.375f, SlideshowRules.overall(1, 4, 0.5f), 0.001f)
        assertEquals(1f, SlideshowRules.overall(3, 4, 1f), 0.001f)
    }

    @Test fun startSkipsVideos() {
        val ids = listOf(1L, 2, 3, 4)
        val video = listOf(false, true, true, false)
        assertEquals(1L, SlideshowRules.startId(ids, video, 1))
        assertEquals(4L, SlideshowRules.startId(ids, video, 2))
        assertEquals(1L, SlideshowRules.startId(ids, video, 99))
        assertEquals(1L, SlideshowRules.startId(listOf(1L, 2), listOf(false, true), 2))
        assertNull(SlideshowRules.startId(listOf(2L), listOf(true), 2))
    }

    @Test fun reducedMotionStandsStill() {
        val d = SlideshowRules.drift(3, reducedMotion = true)
        assertEquals(1f, d.fromScale, 0f)
        assertEquals(1f, d.toScale, 0f)
        assertEquals(0f, d.toX, 0f)
    }

    @Test fun driftAlternates() {
        val a = SlideshowRules.drift(0, reducedMotion = false)
        val b = SlideshowRules.drift(1, reducedMotion = false)
        assertTrue(a.toScale > a.fromScale)
        assertTrue(b.toScale < b.fromScale)
    }

    @Test fun cropOnlyWhenShapesAreClose() {
        assertTrue(SlideshowRules.cropToFill(0.45f, 0.45f))
        assertTrue(SlideshowRules.cropToFill(0.5f, 0.45f))
        assertFalse(SlideshowRules.cropToFill(1.33f, 0.45f))
    }
}

class ToneMathTest {
    @Test fun luminanceEnds() {
        assertEquals(0.0, ToneMath.luminance(0xFF000000.toInt()), 0.0001)
        assertEquals(1.0, ToneMath.luminance(0xFFFFFFFF.toInt()), 0.0001)
    }

    @Test fun contentChoice() {
        assertTrue(ToneMath.wantsDarkContent(0xFFFFE0B2.toInt()))
        assertFalse(ToneMath.wantsDarkContent(0xFF3A1D28.toInt()))
    }

    @Test fun toneSuitsTheTheme() {
        val orange = 0xFFEE8A5F.toInt()
        assertTrue(ToneMath.luminance(ToneMath.toneForTheme(orange, dark = true)) <= 0.06)
        assertTrue(ToneMath.luminance(ToneMath.toneForTheme(orange, dark = false)) >= 0.62)
        // Already dark enough: untouched.
        val deep = 0xFF101820.toInt()
        assertEquals(deep, ToneMath.toneForTheme(deep, dark = true))
    }
}
