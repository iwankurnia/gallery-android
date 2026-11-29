package com.iwankurnia.gallery.feature.photo

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/*
 * Pure logic for the viewer, info sheet and slideshow: labels, number formats, gesture thresholds
 * and zoom maths. No Android types here, so all of it is unit-tested on the JVM.
 */

/** UI text is British English everywhere, so dates use the UK locale whatever the phone is set to. */
private val UK: Locale = Locale.UK

internal object PhotoText {
    private val fullDate = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", UK)
    private val shortDate = DateTimeFormatter.ofPattern("d MMM yyyy", UK)
    private val weekday = DateTimeFormatter.ofPattern("EEEE", UK)
    private val time24 = DateTimeFormatter.ofPattern("HH:mm", UK)
    private val time12 = DateTimeFormatter.ofPattern("h:mm a", UK)

    /** "Today", "Yesterday", a weekday within the last week, else "27 Nov 2025". */
    fun dayLabel(epochMs: Long, nowMs: Long, zone: ZoneId): String {
        val day = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(day, today)
        return when {
            days == 0L -> "Today"
            days == 1L -> "Yesterday"
            days in 2..6 -> day.format(weekday)
            else -> day.format(shortDate)
        }
    }

    /** "17:42", or "5:42 pm" when the phone uses the 12-hour clock. */
    fun time(epochMs: Long, zone: ZoneId, use24h: Boolean): String {
        val t = Instant.ofEpochMilli(epochMs).atZone(zone)
        return if (use24h) t.format(time24) else t.format(time12).lowercase(UK)
    }

    /** "Saturday 29 November 2026". */
    fun fullDate(epochMs: Long, zone: ZoneId): String = Instant.ofEpochMilli(epochMs).atZone(zone).format(fullDate)

    fun fullDate(date: LocalDate): String = date.format(fullDate)

    /** "UTC+7", "UTC+5:30", "UTC-3", "UTC". */
    fun utcOffset(offsetSeconds: Int): String {
        if (offsetSeconds == 0) return "UTC"
        val sign = if (offsetSeconds > 0) "+" else "-"
        val total = abs(offsetSeconds) / 60
        val h = total / 60
        val m = total % 60
        return if (m == 0) "UTC$sign$h" else "UTC$sign$h:%02d".format(m)
    }

    fun utcOffset(epochMs: Long, zone: ZoneId): String =
        utcOffset(zone.rules.getOffset(Instant.ofEpochMilli(epochMs)).totalSeconds)

    /** "1/120 s", "0.4 s", "2 s", "1.5 s". */
    fun exposure(seconds: Double): String {
        if (seconds <= 0) return ""
        if (seconds >= 1) return "${trim(seconds, 1)} s"
        val denominator = 1 / seconds
        val nearInteger = abs(denominator - denominator.roundToLong()) < 0.05 * denominator
        return if (seconds >= 0.3 && !nearInteger) "${trim(seconds, 1)} s" else "1/${denominator.roundToLong()} s"
    }

    /** "f/1.7", "f/2". */
    fun aperture(f: Double): String = "f/${trim(f, 1)}"

    /** "24 mm", "6.9 mm". */
    fun focalLength(mm: Double): String = if (mm < 10) "${trim(mm, 1)} mm" else "${mm.roundToInt()} mm"

    fun iso(iso: Int): String = "ISO $iso"

    /** "0 EV", "+0.3 EV", "-1 EV". */
    fun exposureBias(ev: Double): String {
        val r = (ev * 10).roundToInt() / 10.0
        if (r == 0.0) return "0 EV"
        return (if (r > 0) "+" else "-") + trim(abs(r), 1) + " EV"
    }

    /** "-6.13520, 106.81330". */
    fun coordinates(lat: Double, lon: Double): String = String.format(Locale.US, "%.5f, %.5f", lat, lon)

    /** "4080 × 3072", swapping the sides when the photo is stored rotated. */
    fun resolution(width: Int, height: Int, orientation: Int): String {
        if (width <= 0 || height <= 0) return ""
        val rotated = orientation == 90 || orientation == 270
        return if (rotated) "$height × $width" else "$width × $height"
    }

    /** One decimal at most, no trailing ".0". */
    fun trim(v: Double, decimals: Int): String {
        val factor = 10.0.pow(decimals)
        val r = (v * factor).roundToLong() / factor
        return if (r == r.toLong().toDouble()) r.toLong().toString() else String.format(Locale.US, "%.${decimals}f", r)
    }

    /** Splits "IMG_1.jpg" into ("IMG_1", ".jpg"); a name with no dot keeps an empty extension. */
    fun splitName(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    /** Removes characters Android file names can't hold; null when nothing usable is left. */
    fun cleanFileName(base: String): String? {
        val cleaned = base.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "").trim().trim('.')
        return cleaned.ifEmpty { null }
    }
}

/** Where MediaStore lets an app put a new file of this kind (Android 11+ rules). */
internal fun canCopyInto(relativePath: String, isVideo: Boolean): Boolean {
    val top = relativePath.trimStart('/').substringBefore('/').lowercase(UK)
    return if (isVideo) top in setOf("dcim", "movies", "pictures") else top in setOf("dcim", "pictures")
}

/** Which index the viewer should show after the list changed. Null means the list is empty. */
internal fun resolveIndex(ids: List<Long>, currentId: Long, previousIndex: Int): Int? {
    if (ids.isEmpty()) return null
    val found = ids.indexOf(currentId)
    if (found >= 0) return found
    // The current item went away (trashed, hidden, unfavourited): show the one that slid into its place.
    return previousIndex.coerceIn(0, ids.size - 1)
}

/** Swipe down to close and swipe up for details. */
internal object DragRules {
    /** How far down (as a share of the screen height) a slow drag must go to close. */
    const val DISMISS_DISTANCE = 0.15f
    /** Share of the width the edge peek must pass to go back. */
    const val PEEK_COMMIT = 0.4f

    fun shouldDismiss(offsetPx: Float, velocityPx: Float, heightPx: Float, flingPx: Float): Boolean =
        offsetPx > 0 && (offsetPx > heightPx * DISMISS_DISTANCE || (velocityPx > flingPx && offsetPx > heightPx * 0.03f))

    /** 0 at rest, 1 at half the screen. */
    fun dismissProgress(offsetPx: Float, heightPx: Float): Float =
        if (heightPx <= 0) 0f else (offsetPx / (heightPx * 0.5f)).coerceIn(0f, 1f)

    /** The photo shrinks to 75% as it is dragged away. */
    fun dismissScale(progress: Float): Float = 1f - 0.25f * progress.coerceIn(0f, 1f)

    fun shouldOpenInfo(upPx: Float, upVelocityPx: Float, distancePx: Float, flingPx: Float): Boolean =
        upPx > distancePx || (upVelocityPx > flingPx && upPx > distancePx * 0.25f)

    /** Upward drags move the photo only a little (rubber band). */
    fun rubberBand(px: Float, limitPx: Float): Float {
        if (limitPx <= 0) return 0f
        val sign = if (px < 0) -1f else 1f
        val a = abs(px)
        return sign * limitPx * (1f - 1f / (a / limitPx + 1f))
    }

    fun peekCommits(offsetPx: Float, widthPx: Float): Boolean = widthPx > 0 && offsetPx > widthPx * PEEK_COMMIT
}

/** Pinch and double-tap zoom maths. Offsets are relative to the centre (graphicsLayer default origin). */
internal object ZoomMath {
    const val MAX_SCALE = 6f
    const val DOUBLE_TAP_SCALE = 2.5f

    /** Size of [contentW]x[contentH] fitted inside the container (ContentScale.Fit). */
    fun fit(containerW: Float, containerH: Float, contentW: Float, contentH: Float): Pair<Float, Float> {
        if (contentW <= 0 || contentH <= 0 || containerW <= 0 || containerH <= 0) return containerW to containerH
        val s = min(containerW / contentW, containerH / contentH)
        return contentW * s to contentH * s
    }

    /** The largest offset each way that still keeps the photo's edge at or beyond the screen's edge. */
    fun maxOffset(scale: Float, containerW: Float, containerH: Float, fittedW: Float, fittedH: Float): Pair<Float, Float> =
        max(0f, (fittedW * scale - containerW) / 2f) to max(0f, (fittedH * scale - containerH) / 2f)

    fun clamp(x: Float, y: Float, scale: Float, containerW: Float, containerH: Float, fittedW: Float, fittedH: Float): Pair<Float, Float> {
        val (mx, my) = maxOffset(scale, containerW, containerH, fittedW, fittedH)
        return x.coerceIn(-mx, mx) to y.coerceIn(-my, my)
    }

    /**
     * New offset after zooming by [zoom] about [focusX],[focusY] (screen pixels) and panning by
     * [panX],[panY], so the point under the fingers stays under the fingers.
     */
    fun zoomAbout(
        scale: Float, offsetX: Float, offsetY: Float,
        newScale: Float, focusX: Float, focusY: Float,
        centreX: Float, centreY: Float,
        panX: Float = 0f, panY: Float = 0f,
    ): Pair<Float, Float> {
        val qx = (focusX - centreX - offsetX) / scale
        val qy = (focusY - centreY - offsetY) / scale
        return (focusX + panX - centreX - qx * newScale) to (focusY + panY - centreY - qy * newScale)
    }
}

/** Slideshow timing and the Ken Burns drift. */
internal object SlideshowRules {
    val SECONDS = listOf(3, 5, 8)

    fun nextSeconds(current: Int): Int = SECONDS[(SECONDS.indexOf(current) + 1).mod(SECONDS.size)]

    fun next(index: Int, size: Int, loop: Boolean): Int? = when {
        size == 0 -> null
        index + 1 < size -> index + 1
        loop -> 0
        else -> null
    }

    fun previous(index: Int, size: Int, loop: Boolean): Int? = when {
        size == 0 -> null
        index > 0 -> index - 1
        loop -> size - 1
        else -> null
    }

    /**
     * Which photo the slideshow starts on: [startId] when it is a photo, else the next photo after
     * it in the list, else the first photo. Null when there are no photos. Videos are skipped.
     */
    fun startId(ids: List<Long>, isVideo: List<Boolean>, startId: Long): Long? {
        val photos = ids.indices.filter { !isVideo[it] }
        if (photos.isEmpty()) return null
        val at = ids.indexOf(startId)
        if (at < 0) return ids[photos.first()]
        return ids[photos.firstOrNull { it >= at } ?: photos.first()]
    }

    /** Overall progress for the bar: photos done plus the share of the current one. */
    fun overall(index: Int, size: Int, photoProgress: Float): Float =
        if (size <= 0) 0f else ((index + photoProgress.coerceIn(0f, 1f)) / size).coerceIn(0f, 1f)

    /** Start and end of one photo's slow pan and zoom; alternates so neighbours drift differently. */
    data class Drift(val fromScale: Float, val toScale: Float, val fromX: Float, val toX: Float, val fromY: Float, val toY: Float)

    fun drift(index: Int, reducedMotion: Boolean): Drift {
        if (reducedMotion) return Drift(1f, 1f, 0f, 0f, 0f, 0f)
        val pattern = index.mod(4)
        val zoomIn = pattern % 2 == 0
        val dx = if (pattern < 2) 0.03f else -0.03f
        val dy = if (pattern == 1 || pattern == 2) 0.02f else -0.02f
        return if (zoomIn) Drift(1.04f, 1.16f, 0f, dx, 0f, dy) else Drift(1.16f, 1.04f, dx, 0f, dy, 0f)
    }

    /** Fill the screen when the photo's shape is close to the screen's; letterbox when far off. */
    fun cropToFill(photoAspect: Float, screenAspect: Float): Boolean {
        if (photoAspect <= 0 || screenAspect <= 0) return false
        val ratio = photoAspect / screenAspect
        return ratio in 0.75f..1.33f
    }
}

/** Colour helpers for "Match the photo on screen". Colours are ARGB ints. */
internal object ToneMath {
    fun luminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        val r = channel((argb shr 16) and 0xFF)
        val g = channel((argb shr 8) and 0xFF)
        val b = channel(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** True when dark text reads better than light text on [argb]. */
    fun wantsDarkContent(argb: Int): Boolean = luminance(argb) > 0.36

    private fun mix(argb: Int, target: Int, t: Double): Int {
        fun ch(shift: Int): Int {
            val a = (argb shr shift) and 0xFF
            val b = (target shr shift) and 0xFF
            return (a + (b - a) * t).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /**
     * Pulls a photo colour toward the theme so a toolbar made from it sits well: dark enough for
     * light text in dark theme, light enough for dark text in light theme.
     */
    fun toneForTheme(argb: Int, dark: Boolean): Int {
        val target = if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        var t = 0.0
        var c = argb or (0xFF shl 24)
        while (t <= 1.0) {
            c = mix(argb, target, t)
            val l = luminance(c)
            if (dark && l <= 0.06) break
            if (!dark && l >= 0.62) break
            t += 0.05
        }
        return c
    }
}
