package com.iwankurnia.gallery.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditStateTest {
    private val a = EditState().with(Adjust.EXPOSURE, 20f)
    private val b = a.with(Adjust.CONTRAST, -30f)

    @Test fun defaultIsOriginal() {
        assertTrue(EditState().isOriginal)
        assertFalse(a.isOriginal)
    }

    @Test fun zeroValueRemovesKeyAndClamps() {
        assertEquals(emptyMap<Adjust, Float>(), a.with(Adjust.EXPOSURE, 0f).adjust)
        assertEquals(100f, EditState().with(Adjust.WARMTH, 250f).value(Adjust.WARMTH))
        assertEquals(-100f, EditState().with(Adjust.WARMTH, -250f).value(Adjust.WARMTH))
    }

    @Test fun applyUndoRedo() {
        var h = EditHistory()
        h = h.apply(a)
        h = h.apply(b)
        assertEquals(b, h.present)
        assertTrue(h.canUndo)
        h = h.undo()
        assertEquals(a, h.present)
        assertTrue(h.canRedo)
        h = h.undo()
        assertEquals(EditState(), h.present)
        assertFalse(h.canUndo)
        h = h.redo().redo()
        assertEquals(b, h.present)
        assertFalse(h.canRedo)
    }

    @Test fun applyingTheSameStateIsNotAStep() {
        val h = EditHistory().apply(a)
        assertEquals(h, h.apply(a))
    }

    @Test fun newActionClearsRedo() {
        val h = EditHistory().apply(a).apply(b).undo().apply(EditState().with(Adjust.TINT, 5f))
        assertFalse(h.canRedo)
        assertEquals(2, h.past.size)
    }

    @Test fun sliderDragIsOneStep() {
        var h = EditHistory().snapshot()
        for (v in 1..40) h = h.replace(EditState().with(Adjust.EXPOSURE, v.toFloat()))
        h = h.settle()
        assertEquals(1, h.past.size)
        assertEquals(40f, h.present.value(Adjust.EXPOSURE))
        assertEquals(EditState(), h.undo().present)
    }

    @Test fun dragWithoutChangeLeavesNoStep() {
        val h = EditHistory().apply(a).snapshot().settle()
        assertEquals(1, h.past.size)
        assertEquals(a, h.present)
    }

    @Test fun historyIsBounded() {
        var h = EditHistory()
        for (i in 1..(EditHistory.LIMIT + 20)) h = h.apply(EditState().with(Adjust.EXPOSURE, (i % 100).toFloat() + 0.5f))
        assertEquals(EditHistory.LIMIT, h.past.size)
    }

    @Test fun jsonRoundTrip() {
        val s = EditState(
            adjust = mapOf(Adjust.SHADOWS to 12f, Adjust.VIGNETTE to -40f),
            filter = FilterPreset.SILVER,
            filterStrength = 60f,
            geometry = Geometry(NormRect(0.1f, 0.2f, 0.9f, 0.8f), AspectChoice.R4_5, 3, true, 4.5f, -10f, 7f),
            strokes = listOf(
                Stroke(Pen.HIGHLIGHTER, 0xFFFFD43B.toInt(), 0.03f, listOf(0.1f, 0.2f, 0.3f, 0.4f)),
                Stroke(Pen.TEXT, -1, 0.055f, listOf(0.5f, 0.6f), "Sunset, Kota Tua"),
                Stroke(Pen.BLUR, 0, 0f, listOf(0.1f, 0.1f, 0.3f, 0.2f)),
            ),
            video = VideoEdit(1000, 5000, true, 2f),
        )
        assertEquals(s, EditState.decode(s.encode()))
        assertEquals(EditState(), EditState.decode(EditState().encode()))
        assertNull(EditState.decode("not json"))
    }

    @Test fun pasteCarriesTheLookOnly() {
        val source = b.copy(filter = FilterPreset.WARM, filterStrength = 40f, geometry = Geometry(quarterTurns = 1))
        val target = EditState(strokes = listOf(Stroke(Pen.PEN, 0, 0.01f, listOf(0f, 0f, 1f, 1f))))
        val pasted = target.pasteLookFrom(source)
        assertEquals(source.adjust, pasted.adjust)
        assertEquals(FilterPreset.WARM, pasted.filter)
        assertEquals(40f, pasted.filterStrength)
        assertEquals(Geometry(), pasted.geometry)
        assertEquals(target.strokes, pasted.strokes)
    }

    @Test fun videoIdentity() {
        assertTrue(VideoEdit().isIdentity(10_000))
        assertTrue(VideoEdit(trimEndMs = 10_000).isIdentity(10_000))
        assertFalse(VideoEdit(trimStartMs = 500).isIdentity(10_000))
        assertFalse(VideoEdit(speed = 0.5f).isIdentity(10_000))
        assertEquals(10_000L, VideoEdit().endMs(10_000))
        assertEquals(4_000L, VideoEdit(trimEndMs = 4_000).endMs(10_000))
    }
}
