package com.iwankurnia.gallery.feature.editor

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.iwankurnia.gallery.core.model.MediaItem

/** Keeps the editor (preview, history, tab) across rotation; scoped to the editor's back-stack entry. */
class EditorHolder : ViewModel() {
    private val controllers = HashMap<Long, EditorController>()
    fun controllerFor(item: MediaItem): EditorController = controllers.getOrPut(item.id) { EditorController(item) }
}

enum class EditorTab(val label: String) { ADJUST("Adjust"), FILTERS("Filters"), CROP("Crop"), MARKUP("Markup"), VIDEO("Video") }

enum class CropAxis(val label: String) { STRAIGHTEN("Straighten"), VERTICAL("Vertical"), HORIZONTAL("Horizontal") }

/** Markup colours: paint on the photo, so fixed colours rather than theme roles. */
val MarkupColours: List<Pair<Int, String>> = listOf(
    0xFFFFFFFF.toInt() to "White",
    0xFF111111.toInt() to "Black",
    0xFFFF5A52.toInt() to "Red",
    0xFFFFD43B.toInt() to "Yellow",
    0xFF4DA3FF.toInt() to "Blue",
    0xFF3DDC84.toInt() to "Green",
)

/** Stroke widths as a fraction of the photo's shorter side: thin, medium, thick. */
val MarkupWidths: List<Pair<Float, String>> = listOf(0.005f to "Thin", 0.011f to "Medium", 0.022f to "Thick")

/** Text sizes for the three width choices, as a fraction of the photo's shorter side. */
val TextSizes: List<Float> = listOf(0.035f, 0.055f, 0.085f)

/** Everything the editor screen shows and changes. One per opened item. */
@Stable
class EditorController(val item: MediaItem) {
    /** Screen-sized, upright photo used for the live preview. Null while loading or for videos. */
    var preview: Bitmap? by mutableStateOf(null)
    var loadFailed by mutableStateOf(false)

    /** Set once the first load has run, so a rotation does not reload and lose the history. */
    var loaded = false

    var history by mutableStateOf(EditHistory())
        private set

    /** The edit the editor opened with; Cancel asks before throwing changes away. */
    var initial: EditState by mutableStateOf(EditState())

    /** True when "Save" replaced this photo before and its original is kept in the app. */
    var hasKeptOriginal by mutableStateOf(false)

    var tab by mutableStateOf(if (item.isVideo) EditorTab.VIDEO else EditorTab.ADJUST)
    var tool by mutableStateOf(Adjust.EXPOSURE)
    var comparing by mutableStateOf(false)
    var cropAxis by mutableStateOf(CropAxis.STRAIGHTEN)
    var pen by mutableStateOf(Pen.PEN)
    var colour by mutableIntStateOf(MarkupColours[0].first)
    var widthIndex by mutableIntStateOf(1)
    var liveStroke: Stroke? by mutableStateOf(null)

    /** Where a Text tap landed (normalised source coordinates) while the text dialog is open. */
    var pendingText: Pair<Float, Float>? by mutableStateOf(null)

    /** Video position for the playhead, ms. */
    var positionMs by mutableFloatStateOf(0f)

    val state: EditState get() = history.present
    val isDirty: Boolean get() = state != initial

    val tabs: List<EditorTab>
        get() = if (item.isVideo) listOf(EditorTab.VIDEO) else listOf(EditorTab.ADJUST, EditorTab.FILTERS, EditorTab.CROP, EditorTab.MARKUP)

    fun reset(state: EditState) {
        history = EditHistory(state)
        initial = state
    }

    /** Slider drags: [begin] on touch, [live] while moving, [end] on release. */
    fun begin() { history = history.snapshot() }
    fun live(s: EditState) { history = history.replace(s) }
    fun end() { history = history.settle() }

    /** A discrete action: one undo step. */
    fun apply(s: EditState) { history = history.apply(s) }

    fun undo() { history = history.undo() }
    fun redo() { history = history.redo() }

    fun strokeWidth(): Float {
        val base = MarkupWidths[widthIndex].first
        return when (pen) {
            Pen.TEXT -> TextSizes[widthIndex]
            Pen.HIGHLIGHTER -> base * 3f
            Pen.PENCIL -> base * 0.5f
            Pen.ERASER -> base * 2.5f
            else -> base
        }
    }
}
