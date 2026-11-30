package com.iwankurnia.gallery.feature.browse

import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.model.SortBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class LibraryLogicTest {
    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")
    private data class P(val id: Int, val at: Long)
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private val items = listOf(
        P(1, at(2026, 11, 29, 20)), P(2, at(2026, 11, 29, 8)),
        P(3, at(2026, 11, 28)), P(4, at(2026, 10, 3)), P(5, at(2025, 12, 31, 23)),
    )

    @Test fun groupsByDayKeepingOrder() {
        val g = groupByDay(items, zone) { it.at }
        assertEquals(listOf(listOf(1, 2), listOf(3), listOf(4), listOf(5)), g.map { gr -> gr.items.map { it.id } })
        assertEquals(LocalDate.of(2026, 11, 29).toEpochDay(), g.first().key)
    }

    @Test fun dayUsesLocalZoneNotUtc() {
        // 23:00 in Jakarta on 31 Dec is still 2025 there, although it is 16:00 UTC.
        val g = groupByYear(listOf(P(5, at(2025, 12, 31, 23))), zone) { it.at }
        assertEquals(2025L, g.single().key)
        val early = groupByDay(listOf(P(9, at(2026, 1, 1, 1))), zone) { it.at }
        assertEquals(LocalDate.of(2026, 1, 1).toEpochDay(), early.single().key)
    }

    @Test fun groupsByMonthAndYear() {
        val months = groupByMonth(items, zone) { it.at }
        assertEquals(listOf(3, 1, 1), months.map { it.items.size })
        assertEquals(YearMonth.of(2026, 11), monthKeyToYearMonth(months.first().key))
        assertEquals(YearMonth.of(2025, 12), monthKeyToYearMonth(months.last().key))
        val years = groupByYear(items, zone) { it.at }
        assertEquals(listOf(2026L, 2025L), years.map { it.key })
        assertEquals(listOf(4, 1), years.map { it.items.size })
    }

    @Test fun dayTitles() {
        val today = LocalDate.of(2026, 11, 30) // a Monday
        assertEquals("Today", dayTitle(today, today))
        assertEquals("Yesterday", dayTitle(today.minusDays(1), today))
        assertEquals("Thursday", dayTitle(LocalDate.of(2026, 11, 26), today))
        assertEquals("Tuesday", dayTitle(LocalDate.of(2026, 11, 24), today))
        assertEquals("23 Nov 2026", dayTitle(LocalDate.of(2026, 11, 23), today))
        assertEquals("27 Nov 2025", dayTitle(LocalDate.of(2025, 11, 27), today))
        assertEquals("1 Dec 2026", dayTitle(LocalDate.of(2026, 12, 1), today)) // clock in the future
    }

    @Test fun monthTitlesAndShortLabels() {
        val today = LocalDate.of(2026, 11, 30)
        assertEquals("November", monthTitle(YearMonth.of(2026, 11), today))
        assertEquals("December 2025", monthTitle(YearMonth.of(2025, 12), today))
        assertEquals("Nov 2026", shortMonth(today))
    }

    @Test fun sampleEvenlyKeepsEndsAndSpacing() {
        val l = (0 until 100).toList()
        assertEquals(listOf(0, 20, 40, 59, 79, 99), sampleEvenly(l, 6))
        assertEquals(listOf(1, 2, 3), sampleEvenly(listOf(1, 2, 3), 6))
        assertEquals(listOf(0), sampleEvenly(l, 1))
        assertTrue(sampleEvenly(l, 0).isEmpty())
    }

    @Test fun cornersOfAFullBlock() {
        // 6 tiles, 3 columns: two full rows.
        assertEquals(Corners(true, false, false, false), cornersFor(0, 6, 3))
        assertEquals(Corners(false, true, false, false), cornersFor(2, 6, 3))
        assertEquals(Corners(false, false, false, true), cornersFor(3, 6, 3))
        assertEquals(Corners(false, false, true, false), cornersFor(5, 6, 3))
        assertEquals(Corners.NONE, cornersFor(1, 6, 3))
    }

    @Test fun cornersOfAShortLastRow() {
        // 4 tiles, 3 columns: the tile above the gap rounds its bottom end.
        assertEquals(Corners(false, true, true, false), cornersFor(2, 4, 3))
        assertEquals(Corners(false, false, true, true), cornersFor(3, 4, 3))
        // Fewer tiles than columns: one row, last tile takes the top end.
        assertEquals(Corners(true, false, false, true), cornersFor(0, 2, 3))
        assertEquals(Corners(false, true, true, false), cornersFor(1, 2, 3))
        // Single tile: all four.
        assertEquals(Corners(true, true, true, true), cornersFor(0, 1, 5))
    }

    @Test fun cornersUnderALeadBlockKeepTopSquare() {
        assertEquals(Corners(false, false, false, true), cornersFor(0, 3, 3, roundTop = false))
        assertEquals(Corners(false, false, true, false), cornersFor(2, 3, 3, roundTop = false))
        assertEquals(Corners.NONE, cornersFor(7, 3, 3))
    }

    @Test fun sortDirections() {
        assertTrue(isDescending(SortBy.DATE_TAKEN, natural = true))
        assertTrue(isDescending(SortBy.SIZE, natural = true))
        assertFalse(isDescending(SortBy.NAME, natural = true))
        assertTrue(isDescending(SortBy.NAME, natural = false))
        assertEquals("Newest", directionLabel(SortBy.DATE_ADDED, true))
        assertEquals("Oldest", directionLabel(SortBy.DATE_TAKEN, false))
        assertEquals("A to Z", directionLabel(SortBy.NAME, true))
        assertEquals("Z to A", directionLabel(SortBy.NAME, false))
        assertEquals("Largest", directionLabel(SortBy.SIZE, true))
        assertEquals("Smallest", directionLabel(SortBy.SIZE, false))
        assertEquals("Date taken", sortLabel(SortBy.DATE_TAKEN))
    }

    @Test fun countsText() {
        assertEquals("12,480 photos · 642 videos", libraryCounts(12480, 642))
        assertEquals("1 photo", libraryCounts(1, 0))
        assertEquals("3 videos", libraryCounts(0, 3))
        assertEquals("No photos yet", libraryCounts(0, 0))
        assertEquals("2 matches", plural(2, "match", "matches"))
    }

    @Test fun zoomParsingAndSteps() {
        // Days is gone: its name (from older saved state or links) opens All.
        assertEquals(Zoom.ALL, Zoom.from("DAYS"))
        assertEquals(Zoom.ALL, Zoom.from("all"))
        assertEquals(Zoom.MONTHS, Zoom.from("Months"))
        assertEquals(Zoom.ALL, Zoom.from("nonsense"))
        assertEquals(Zoom.ALL, Zoom.from(null))
        assertEquals(listOf(Zoom.YEARS, Zoom.MONTHS, Zoom.ALL), Zoom.entries)
        assertEquals(Zoom.MONTHS, Zoom.ALL.bigger())
        assertEquals(Zoom.YEARS, Zoom.YEARS.bigger())
        assertEquals(Zoom.ALL, Zoom.MONTHS.smaller())
        assertEquals(Zoom.ALL, Zoom.ALL.smaller())
    }

    @Test fun dateRangeText() {
        val z = java.time.ZoneOffset.UTC
        fun ms(y: Int, m: Int, d: Int) = java.time.LocalDate.of(y, m, d).atStartOfDay(z).toInstant().toEpochMilli() + 3_600_000
        assertEquals("26 May 2026", dateRange(ms(2026, 5, 26), ms(2026, 5, 26), z))
        assertEquals("3–26 May 2026", dateRange(ms(2026, 5, 26), ms(2026, 5, 3), z))
        assertEquals("26 Apr – 26 May 2026", dateRange(ms(2026, 4, 26), ms(2026, 5, 26), z))
        assertEquals("28 Dec 2025 – 3 Jan 2026", dateRange(ms(2026, 1, 3), ms(2025, 12, 28), z))
    }

    @Test fun dominantPlaceIsTheBusiestCell() {
        val jakarta = LatLon(-6.1352, 106.8133)
        val bandung = LatLon(-6.9175, 107.6191)
        val points = listOf(bandung, jakarta, LatLon(-6.1360, 106.8140), LatLon(-6.1349, 106.8120))
        assertEquals(jakarta, dominantPoint(points))
        assertNull(dominantPoint(emptyList()))
        assertEquals(bandung, dominantPoint(listOf(bandung)))
    }

    @Test fun yearChipsFoldOldYears() {
        val counts = mapOf(2026 to 3912, 2025 to 4406, 2024 to 2870, 2023 to 1000, 2019 to 934)
        val chips = yearChips(counts)
        assertEquals(listOf("2026", "2025", "2024", "Older"), chips.map { it.label })
        assertEquals(1934, chips.last().count)
        assertEquals(2023, chips.last().year)
        assertTrue(chips.last().older)
        assertEquals(listOf("2026", "2025", "2024", "2023"), yearChips(counts - 2019).map { it.label })
    }

    @Test fun yearSpans() {
        assertEquals("2019–2026", yearSpan(at(2019, 5, 1), at(2026, 1, 1), zone))
        assertEquals("2026", yearSpan(at(2026, 5, 1), at(2026, 6, 1), zone))
    }

    @Test fun shareRules() {
        assertEquals("image/*", shareMimeType(3, 0))
        assertEquals("video/*", shareMimeType(0, 2))
        assertEquals("*/*", shareMimeType(1, 1))
        assertTrue(canShareAll(1))
        assertTrue(canShareAll(MAX_SHARE))
        assertFalse(canShareAll(MAX_SHARE + 1))
        assertFalse(canShareAll(0))
    }
}
