package com.iwankurnia.gallery.feature.browse.index

import com.iwankurnia.gallery.core.model.ColourFilter

/**
 * Buckets a colour (HSL: hue 0..360, saturation and lightness 0..1) into the seven Search colours.
 * Greys, near-black and near-white are MONO ("black and white"). Plain maths, nothing recognised.
 */
fun bucketColour(hue: Float, saturation: Float, lightness: Float): ColourFilter {
    if (saturation < 0.18f || lightness < 0.12f || lightness > 0.92f) return ColourFilter.MONO
    // Washed-out pastels and very dark colours read as grey unless fairly saturated.
    if ((lightness < 0.2f || lightness > 0.85f) && saturation < 0.35f) return ColourFilter.MONO
    val h = ((hue % 360f) + 360f) % 360f
    return when {
        h < 15f -> ColourFilter.RED
        h < 45f -> ColourFilter.ORANGE
        h < 70f -> ColourFilter.YELLOW
        h < 165f -> ColourFilter.GREEN
        h < 255f -> ColourFilter.BLUE
        h < 320f -> ColourFilter.PURPLE
        else -> ColourFilter.RED // pinks and crimson
    }
}

/** RGB (0..255 each) to HSL, the same convention as androidx Palette / ColorUtils. */
fun rgbToHsl(r: Int, g: Int, b: Int): FloatArray {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val max = maxOf(rf, gf, bf)
    val min = minOf(rf, gf, bf)
    val delta = max - min
    val l = (max + min) / 2f
    if (delta == 0f) return floatArrayOf(0f, 0f, l)
    val h = when (max) {
        rf -> ((gf - bf) / delta) % 6f
        gf -> (bf - rf) / delta + 2f
        else -> (rf - gf) / delta + 4f
    } * 60f
    val s = delta / (1f - kotlin.math.abs(2f * l - 1f))
    return floatArrayOf((h + 360f) % 360f, s.coerceIn(0f, 1f), l)
}

/**
 * Average saturation of ARGB pixels, leaving out near-black and near-white pixels (their
 * saturation means nothing). Used to call a whole photo black and white before Palette runs.
 */
fun meanSaturation(pixels: IntArray): Float {
    var sum = 0.0
    var n = 0
    for (p in pixels) {
        val hsl = rgbToHsl((p shr 16) and 0xff, (p shr 8) and 0xff, p and 0xff)
        if (hsl[2] < 0.08f || hsl[2] > 0.95f) continue
        sum += hsl[1]
        n++
    }
    return if (n == 0) 0f else (sum / n).toFloat()
}

/** Below this average saturation a photo is MONO whatever its dominant swatch says. */
const val MONO_MEAN_SATURATION = 0.12f
