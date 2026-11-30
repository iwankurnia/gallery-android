package com.iwankurnia.gallery.feature.browse

import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.model.SortBy
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/*
 * Pure logic behind the Library and the lists: grouping by day, month and year, header titles,
 * sort labels, rounded-corner placement and small helpers. Generic over the item type so it is
 * unit-testable on the JVM without Android classes.
 */

/** The three Library views, densest last. All is the one the app opens on (his pick: no Days view, 2026-11-30). */
enum class Zoom(val label: String, val columns: Int, val columnLevels: List<Int>) {
    // Pinching changes the column count inside a view (biggest tiles first); the bar switches views.
    YEARS("Years", 1, listOf(1, 2)),
    MONTHS("Months", 2, listOf(1, 2, 3)),
    ALL("All", 5, listOf(2, 3, 4, 5, 7, 9));

    /** Pinch out (spread): bigger tiles. Pinch in: more tiles. Stops at the ends. */
    fun bigger(): Zoom = entries[(ordinal - 1).coerceAtLeast(0)]
    fun smaller(): Zoom = entries[(ordinal + 1).coerceAtMost(entries.size - 1)]

    companion object {
        /** Unknown names, and "Days" from before 1.1.9, open All. */
        fun from(text: String?): Zoom = entries.firstOrNull { it.name.equals(text, ignoreCase = true) || it.label.equals(text, ignoreCase = true) } ?: ALL
    }
}

private val dayMonth: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

/**
 * The dates a stretch of photos covers, for All's floating pill: "26 May 2026", "3–26 May 2026",
 * "26 Apr – 26 May 2026", "28 Dec 2025 – 3 Jan 2026". Either end may be the older one.
 */
fun dateRange(aMs: Long, bMs: Long, zone: ZoneId): String {
    val a = localDate(minOf(aMs, bMs), zone)
    val b = localDate(maxOf(aMs, bMs), zone)
    return when {
        a == b -> a.format(fullDate)
        a.year != b.year -> "${a.format(fullDate)} – ${b.format(fullDate)}"
        a.month != b.month -> "${a.format(dayMonth)} – ${b.format(fullDate)}"
        else -> "${a.dayOfMonth}–${b.format(fullDate)}"
    }
}

/** One run of items sharing a day, month or year. [key] is an epoch day, a year*12+month index or a year. */
data class Group<T>(val key: Long, val items: List<T>)

private val UK: Locale = Locale.UK

fun localDate(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

/** Groups keep the order in which they first appear (the input is newest first), items keep their order. */
fun <T> groupByDay(items: List<T>, zone: ZoneId, dateOf: (T) -> Long): List<Group<T>> =
    items.groupBy { localDate(dateOf(it), zone).toEpochDay() }.map { (k, v) -> Group(k, v) }

fun <T> groupByMonth(items: List<T>, zone: ZoneId, dateOf: (T) -> Long): List<Group<T>> =
    items.groupBy { val d = localDate(dateOf(it), zone); d.year * 12L + (d.monthValue - 1) }.map { (k, v) -> Group(k, v) }

fun <T> groupByYear(items: List<T>, zone: ZoneId, dateOf: (T) -> Long): List<Group<T>> =
    items.groupBy { localDate(dateOf(it), zone).year.toLong() }.map { (k, v) -> Group(k, v) }

fun monthKeyToYearMonth(key: Long): YearMonth = YearMonth.of((key / 12).toInt(), (key % 12).toInt() + 1)

private val fullDate: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", UK)

/** "Today", "Yesterday", a weekday within the last week ("Thursday"), else "27 Nov 2025". */
fun dayTitle(date: LocalDate, today: LocalDate): String {
    val diff = today.toEpochDay() - date.toEpochDay()
    return when {
        diff == 0L -> "Today"
        diff == 1L -> "Yesterday"
        diff in 2..6 -> date.dayOfWeek.getDisplayName(TextStyle.FULL, UK)
        else -> date.format(fullDate)
    }
}

/** "November" for this year, "November 2025" otherwise. */
fun monthTitle(ym: YearMonth, today: LocalDate): String {
    val name = ym.month.getDisplayName(TextStyle.FULL, UK)
    return if (ym.year == today.year) name else "$name ${ym.year}"
}

/** Short label for the fast-scroll bubble: "Nov 2026". */
fun shortMonth(date: LocalDate): String = "${date.month.getDisplayName(TextStyle.SHORT, UK)} ${date.year}"

/** Picks [n] items spread evenly across [list], first and last included. Nothing is judged, only spaced. */
fun <T> sampleEvenly(list: List<T>, n: Int): List<T> {
    if (n <= 0) return emptyList()
    if (list.size <= n) return list
    if (n == 1) return listOf(list.first())
    return (0 until n).map { i -> list[((i.toDouble() * (list.size - 1)) / (n - 1)).roundToInt()] }
}

/** Which corners of a tile are on the outside of its section, so the section reads as one rounded block. */
data class Corners(val topStart: Boolean, val topEnd: Boolean, val bottomEnd: Boolean, val bottomStart: Boolean) {
    companion object { val NONE = Corners(false, false, false, false) }
}

/**
 * Corner flags for tile [index] of [count] in a [columns]-wide grid. [roundTop] is false when
 * something (the 2x2 lead block) already sits above the first row.
 */
fun cornersFor(index: Int, count: Int, columns: Int, roundTop: Boolean = true): Corners {
    if (count <= 0 || index !in 0 until count) return Corners.NONE
    val row = index / columns
    val col = index % columns
    val lastRow = (count - 1) / columns
    val lastColInLastRow = (count - 1) % columns
    val firstRowEnd = minOf(columns, count) - 1
    val topStart = roundTop && row == 0 && col == 0
    val topEnd = roundTop && row == 0 && col == firstRowEnd
    val bottomStart = row == lastRow && col == 0
    val bottomEnd = (row == lastRow && col == lastColInLastRow) ||
        // The tile above the gap at the end of a short last row.
        (row == lastRow - 1 && col == columns - 1 && lastColInLastRow < columns - 1)
    return Corners(topStart, topEnd, bottomEnd, bottomStart)
}

fun sortLabel(by: SortBy): String = when (by) {
    SortBy.DATE_TAKEN -> "Date taken"
    SortBy.DATE_ADDED -> "Date added"
    SortBy.NAME -> "Name"
    SortBy.SIZE -> "Size"
}

/**
 * The direction toggle shows the "natural" order first: Newest, A to Z, Largest. [natural] true
 * means that order; this says whether it is a descending sort for [MediaFilters.sort].
 */
fun isDescending(by: SortBy, natural: Boolean): Boolean = if (by == SortBy.NAME) !natural else natural

fun directionLabel(by: SortBy, natural: Boolean): String {
    val (a, b) = when (by) {
        SortBy.DATE_TAKEN, SortBy.DATE_ADDED -> "Newest" to "Oldest"
        SortBy.NAME -> "A to Z" to "Z to A"
        SortBy.SIZE -> "Largest" to "Smallest"
    }
    return if (natural) a else b
}

/** "1 photo", "12,480 photos". */
fun plural(n: Int, one: String, many: String = one + "s"): String = "%,d %s".format(UK, n, if (n == 1) one else many)

/** "12,480 photos · 642 videos", leaving out a kind there is none of. */
fun libraryCounts(photos: Int, videos: Int): String = when {
    photos == 0 && videos == 0 -> "No photos yet"
    videos == 0 -> plural(photos, "photo")
    photos == 0 -> plural(videos, "video")
    else -> "${plural(photos, "photo")} · ${plural(videos, "video")}"
}

/** Grid cell of about 5 km, the same size PlaceNames caches by. */
fun placeCell(p: LatLon): Long = ((p.lat * 20).roundToInt().toLong() shl 32) xor ((p.lon * 20).roundToInt().toLong() and 0xffffffffL)

/** The place most of these points share (by ~5 km cell); its first point. Null when there are none. */
fun dominantPoint(points: List<LatLon>): LatLon? {
    if (points.isEmpty()) return null
    val counts = HashMap<Long, Int>()
    var best: Long = placeCell(points.first())
    var bestCount = 0
    for (p in points) {
        val c = placeCell(p)
        val n = (counts[c] ?: 0) + 1
        counts[c] = n
        if (n > bestCount) { bestCount = n; best = c }
    }
    return points.first { placeCell(it) == best }
}

/** Year buttons for Search: the newest [shown] years and, when there are more, one "Older" total. */
data class YearChip(val label: String, val year: Int, val count: Int, val older: Boolean = false)

fun yearChips(countsByYear: Map<Int, Int>, shown: Int = 3): List<YearChip> {
    val years = countsByYear.keys.sortedDescending()
    if (years.size <= shown + 1) return years.map { YearChip(it.toString(), it, countsByYear.getValue(it)) }
    val top = years.take(shown).map { YearChip(it.toString(), it, countsByYear.getValue(it)) }
    val rest = years.drop(shown)
    return top + YearChip("Older", rest.first(), rest.sumOf { countsByYear.getValue(it) }, older = true)
}

/** "2019–2026", or one year. */
fun yearSpan(minMs: Long, maxMs: Long, zone: ZoneId): String {
    val a = localDate(minMs, zone).year
    val b = localDate(maxMs, zone).year
    return if (a == b) "$a" else "$a–$b"
}
