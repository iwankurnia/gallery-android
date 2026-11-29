package com.iwankurnia.gallery.feature.editor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * The edit model: everything the editor can change, as one immutable, serialisable value. Nothing
 * here touches Android, so the maths and history are unit-tested on the JVM.
 */

/** The fifteen adjustments, in the order the tool row shows them. Values run -100..100. */
@Serializable
enum class Adjust(val label: String) {
    EXPOSURE("Exposure"),
    BRILLIANCE("Brilliance"),
    HIGHLIGHTS("Highlights"),
    SHADOWS("Shadows"),
    CONTRAST("Contrast"),
    BRIGHTNESS("Brightness"),
    BLACK_POINT("Black point"),
    SATURATION("Saturation"),
    VIBRANCE("Vibrance"),
    WARMTH("Warmth"),
    TINT("Tint"),
    SHARPNESS("Sharpness"),
    DEFINITION("Definition"),
    NOISE_REDUCTION("Noise reduction"),
    VIGNETTE("Vignette"),
}

@Serializable
enum class FilterPreset(val label: String) {
    ORIGINAL("Original"), BRIGHT("Bright"), WARM("Warm"), COOL("Cool"), PUNCHY("Punchy"),
    FADED("Faded"), MONO("Mono"), SILVER("Silver"), INK("Ink"),
}

/** Crop aspect choices. [ratio] is width / height; null means free, ORIGINAL uses the photo's own. */
@Serializable
enum class AspectChoice(val label: String, val ratio: Float?) {
    FREEFORM("Freeform", null),
    ORIGINAL("Original", null),
    SQUARE("Square", 1f),
    R4_5("4:5", 4f / 5f),
    R9_16("9:16", 9f / 16f),
    R16_9("16:9", 16f / 9f),
    R3_2("3:2", 3f / 2f),
}

/** A rectangle in normalised coordinates (0..1) of the straightened frame. */
@Serializable
data class NormRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centreX: Float get() = (left + right) / 2f
    val centreY: Float get() = (top + bottom) / 2f
    val isFull: Boolean get() = left <= 0f && top <= 0f && right >= 1f && bottom >= 1f
}

/**
 * Geometry. Order of operations: [quarterTurns] clockwise turns, then [flipH] (in the turned frame),
 * then [vertical]/[horizontal] perspective and [straighten] around the centre with an automatic
 * zoom that keeps the corners filled, then [crop] (normalised in that frame).
 */
@Serializable
data class Geometry(
    val crop: NormRect = NormRect(),
    val aspect: AspectChoice = AspectChoice.FREEFORM,
    val quarterTurns: Int = 0,
    val flipH: Boolean = false,
    /** Degrees, -45..45. */
    val straighten: Float = 0f,
    /** -45..45: positive narrows the top edge (fixes buildings leaning back). */
    val vertical: Float = 0f,
    /** -45..45: positive narrows the left edge. */
    val horizontal: Float = 0f,
) {
    val isIdentity: Boolean
        get() = crop.isFull && quarterTurns % 4 == 0 && !flipH && straighten == 0f && vertical == 0f && horizontal == 0f
}

@Serializable
enum class Pen(val label: String) {
    PEN("Pen"), HIGHLIGHTER("Highlighter"), PENCIL("Pencil"), ERASER("Eraser"),
    ARROW("Arrow"), RECTANGLE("Rectangle"), ELLIPSE("Ellipse"), TEXT("Text"), BLUR("Blur area");

    /** Shapes keep only their first and last points. */
    val isShape: Boolean get() = this == ARROW || this == RECTANGLE || this == ELLIPSE || this == BLUR
}

/**
 * One markup stroke in the source photo's own coordinates: [points] holds x,y pairs normalised to
 * the unrotated, uncropped photo, so the stroke turns, flips and crops with the photo.
 * [width] is a fraction of the photo's shorter side; [colour] is ARGB.
 */
@Serializable
data class Stroke(
    val pen: Pen,
    val colour: Int,
    val width: Float,
    val points: List<Float>,
    /** For [Pen.TEXT]: the words, drawn centred on the first point; [width] is the text size. */
    val text: String? = null,
)

@Serializable
data class VideoEdit(
    val trimStartMs: Long = 0L,
    /** -1 means the end of the video. */
    val trimEndMs: Long = -1L,
    val muted: Boolean = false,
    val speed: Float = 1f,
) {
    /** Where the trim ends, in ms, for a video [duration] ms long. */
    fun endMs(duration: Long): Long = if (trimEndMs < 0 || trimEndMs > duration) duration else trimEndMs

    fun isIdentity(durationMs: Long): Boolean =
        trimStartMs <= 0L && (trimEndMs < 0L || trimEndMs >= durationMs) && !muted && speed == 1f
}

@Serializable
data class EditState(
    val adjust: Map<Adjust, Float> = emptyMap(),
    val filter: FilterPreset = FilterPreset.ORIGINAL,
    /** 0..100. */
    val filterStrength: Float = 100f,
    val geometry: Geometry = Geometry(),
    val strokes: List<Stroke> = emptyList(),
    val video: VideoEdit = VideoEdit(),
) {
    fun value(a: Adjust): Float = adjust[a] ?: 0f

    fun with(a: Adjust, v: Float): EditState {
        val clamped = v.coerceIn(-100f, 100f)
        return copy(adjust = if (clamped == 0f) adjust - a else adjust + (a to clamped))
    }

    val hasColour: Boolean get() = adjust.values.any { it != 0f } || (filter != FilterPreset.ORIGINAL && filterStrength > 0f)

    val isOriginal: Boolean get() = !hasColour && geometry.isIdentity && strokes.isEmpty() && video == VideoEdit()

    /** Copy edits / Paste edits: like iOS, the look travels (adjustments and filter), not crop or markup. */
    fun pasteLookFrom(other: EditState): EditState =
        copy(adjust = other.adjust, filter = other.filter, filterStrength = other.filterStrength)

    fun encode(): String = editJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String): EditState? = runCatching { editJson.decodeFromString(serializer(), text) }.getOrNull()
    }
}

internal val editJson: Json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

/**
 * Undo/redo. Take a [snapshot] when a slider drag starts and [replace] while it moves, or [apply] for
 * a discrete action. [settle] after a drag drops the snapshot if nothing changed.
 */
data class EditHistory(
    val present: EditState = EditState(),
    val past: List<EditState> = emptyList(),
    val future: List<EditState> = emptyList(),
) {
    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    fun snapshot(): EditHistory = copy(past = (past + present).takeLast(LIMIT), future = emptyList())

    fun replace(state: EditState): EditHistory = if (state == present) this else copy(present = state)

    fun apply(state: EditState): EditHistory = if (state == present) this else snapshot().copy(present = state)

    fun settle(): EditHistory = if (past.lastOrNull() == present) copy(past = past.dropLast(1)) else this

    fun undo(): EditHistory =
        if (!canUndo) this else copy(present = past.last(), past = past.dropLast(1), future = listOf(present) + future)

    fun redo(): EditHistory =
        if (!canRedo) this else copy(present = future.first(), past = past + present, future = future.drop(1))

    companion object {
        const val LIMIT = 80
    }
}

/** The last "Copy edits", kept in memory for the life of the app process. */
object EditClipboard {
    @Volatile var copied: EditState? = null
}
