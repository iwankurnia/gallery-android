package com.iwankurnia.gallery.feature.editor

import kotlin.math.pow

/**
 * Colour maths as plain 4x5 matrices in Android's ColorMatrix layout (row-major; the fifth column is
 * an offset in 0..255 units). Pure Kotlin so it is unit-tested; the renderer hands the result to a
 * ColorMatrixColorFilter or to the AGSL shader.
 */
object ColourMaths {
    private const val LR = 0.2126f
    private const val LG = 0.7152f
    private const val LB = 0.0722f

    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun isIdentity(m: FloatArray, eps: Float = 1e-5f): Boolean {
        val id = identity()
        return m.indices.all { kotlin.math.abs(m[it] - id[it]) < eps }
    }

    /** Apply [first], then [then]. */
    fun concat(first: FloatArray, then: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (i in 0 until 4) {
            for (j in 0 until 5) {
                var s = 0f
                for (k in 0 until 4) s += then[i * 5 + k] * first[k * 5 + j]
                if (j == 4) s += then[i * 5 + 4]
                out[i * 5 + j] = s
            }
        }
        return out
    }

    fun chain(vararg ms: FloatArray): FloatArray = ms.fold(identity()) { acc, m -> concat(acc, m) }

    /** identity + t * (m - identity). */
    fun lerpFromIdentity(m: FloatArray, t: Float): FloatArray {
        val id = identity()
        return FloatArray(20) { id[it] + (m[it] - id[it]) * t }
    }

    fun scale(r: Float, g: Float, b: Float, offset: Float = 0f): FloatArray = floatArrayOf(
        r, 0f, 0f, 0f, offset,
        0f, g, 0f, 0f, offset,
        0f, 0f, b, 0f, offset,
        0f, 0f, 0f, 1f, 0f,
    )

    fun gain(g: Float): FloatArray = scale(g, g, g)

    /** Scales around [pivot] (0..1). */
    fun contrast(c: Float, pivot: Float = 0.5f): FloatArray = scale(c, c, c, 255f * pivot * (1f - c))

    fun saturation(s: Float): FloatArray {
        val ir = (1 - s) * LR
        val ig = (1 - s) * LG
        val ib = (1 - s) * LB
        return floatArrayOf(
            ir + s, ig, ib, 0f, 0f,
            ir, ig + s, ib, 0f, 0f,
            ir, ig, ib + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Moves the black point: positive crushes, negative lifts. [b] in -0.5..0.5. */
    fun blackPoint(b: Float): FloatArray {
        val s = 1f / (1f - b)
        return scale(s, s, s, -b * 255f * s)
    }

    /** Applies [m] to an 8-bit colour; returns clamped r, g, b. For tests and LUTs. */
    fun applyTo(m: FloatArray, r: Float, g: Float, b: Float, a: Float = 255f): FloatArray {
        fun row(i: Int) = (m[i * 5] * r + m[i * 5 + 1] * g + m[i * 5 + 2] * b + m[i * 5 + 3] * a + m[i * 5 + 4]).coerceIn(0f, 255f)
        return floatArrayOf(row(0), row(1), row(2))
    }

    /**
     * The per-pixel linear part of the adjustments. With [fallback] (no AGSL, Android 12) the
     * neighbourhood and tone controls are approximated here too.
     */
    fun adjustMatrix(state: EditState, fallback: Boolean): FloatArray {
        fun t(a: Adjust) = state.value(a) / 100f
        val exposure = t(Adjust.EXPOSURE)
        val brightness = t(Adjust.BRIGHTNESS)
        val contrast = t(Adjust.CONTRAST)
        val black = t(Adjust.BLACK_POINT)
        val saturation = t(Adjust.SATURATION)
        val warmth = t(Adjust.WARMTH)
        val tint = t(Adjust.TINT)
        val parts = ArrayList<FloatArray>()
        if (exposure != 0f) parts += gain(2f.pow(exposure))
        if (black != 0f) parts += blackPoint(black * 0.15f)
        if (brightness != 0f) parts += scale(1f + 0.1f * brightness, 1f + 0.1f * brightness, 1f + 0.1f * brightness, 255f * 0.1f * brightness)
        if (fallback) {
            val h = t(Adjust.HIGHLIGHTS)
            val s = t(Adjust.SHADOWS)
            val br = t(Adjust.BRILLIANCE)
            val d = t(Adjust.DEFINITION)
            val shadowLift = s + 0.5f * br
            val highlightGain = h - 0.4f * br
            if (shadowLift != 0f) parts += scale(1f - 0.08f * shadowLift, 1f - 0.08f * shadowLift, 1f - 0.08f * shadowLift, 255f * 0.08f * shadowLift)
            if (highlightGain != 0f) parts += contrast(1f + 0.2f * highlightGain, pivot = 0.25f)
            if (d != 0f) parts += contrast(1f + 0.15f * d)
        }
        if (contrast != 0f) parts += contrast(1f + 0.5f * contrast)
        val vib = if (fallback) 0.5f * t(Adjust.VIBRANCE) else 0f
        if (saturation != 0f || vib != 0f) parts += saturation((1f + saturation) * (1f + vib))
        if (warmth != 0f) parts += scale(1f + 0.12f * warmth, 1f + 0.02f * warmth, 1f - 0.12f * warmth)
        if (tint != 0f) parts += scale(1f + 0.04f * tint, 1f - 0.1f * tint, 1f + 0.04f * tint)
        return chain(*parts.toTypedArray())
    }

    fun filterMatrix(preset: FilterPreset): FloatArray = when (preset) {
        FilterPreset.ORIGINAL -> identity()
        FilterPreset.BRIGHT -> chain(scale(1.08f, 1.08f, 1.08f, 6f), saturation(1.18f))
        FilterPreset.WARM -> chain(scale(1.08f, 1.02f, 0.86f, 6f), saturation(1.12f))
        FilterPreset.COOL -> chain(scale(0.92f, 1.0f, 1.1f, 6f), saturation(1.04f))
        FilterPreset.PUNCHY -> chain(contrast(1.25f), saturation(1.4f))
        FilterPreset.FADED -> chain(contrast(0.8f), scale(1f, 1f, 1f, 18f), saturation(0.72f))
        FilterPreset.MONO -> saturation(0f)
        FilterPreset.SILVER -> chain(saturation(0f), contrast(0.9f), gain(1.1f))
        FilterPreset.INK -> chain(saturation(0f), contrast(1.6f))
    }

    /** Adjustments first, then the filter blended by its strength. */
    fun colourMatrix(state: EditState, fallback: Boolean): FloatArray {
        val adjust = adjustMatrix(state, fallback)
        if (state.filter == FilterPreset.ORIGINAL || state.filterStrength <= 0f) return adjust
        return concat(adjust, lerpFromIdentity(filterMatrix(state.filter), state.filterStrength / 100f))
    }
}

/** The controls the AGSL shader handles, each -1..1. */
data class ToneParams(
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val brilliance: Float = 0f,
    val vibrance: Float = 0f,
    val definition: Float = 0f,
    val vignette: Float = 0f,
    val sharpness: Float = 0f,
    val noise: Float = 0f,
) {
    val isZero: Boolean get() = this == ToneParams()

    companion object {
        fun of(state: EditState) = ToneParams(
            highlights = state.value(Adjust.HIGHLIGHTS) / 100f,
            shadows = state.value(Adjust.SHADOWS) / 100f,
            brilliance = state.value(Adjust.BRILLIANCE) / 100f,
            vibrance = state.value(Adjust.VIBRANCE) / 100f,
            definition = state.value(Adjust.DEFINITION) / 100f,
            vignette = state.value(Adjust.VIGNETTE) / 100f,
            sharpness = state.value(Adjust.SHARPNESS) / 100f,
            noise = state.value(Adjust.NOISE_REDUCTION) / 100f,
        )
    }
}
