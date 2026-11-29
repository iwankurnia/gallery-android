package com.iwankurnia.gallery.feature.organise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class SelectionLogicTest {
    private val order = (0L until 12L).toList()

    @Test fun `glide forward selects the whole range in reading order`() {
        val r = SelectionLogic.dragRange(emptySet(), order, anchor = 2, current = 7, adding = true)
        assertEquals((2L..7L).toSet(), r)
    }

    @Test fun `glide backwards selects the range before the anchor`() {
        val r = SelectionLogic.dragRange(emptySet(), order, anchor = 7, current = 3, adding = true)
        assertEquals((3L..7L).toSet(), r)
    }

    @Test fun `moving back shrinks the range and restores earlier states`() {
        val base = setOf(0L, 9L, 10L)
        val wide = SelectionLogic.dragRange(base, order, anchor = 4, current = 10, adding = true)
        assertEquals(base + (4L..10L), wide)
        val narrow = SelectionLogic.dragRange(base, order, anchor = 4, current = 6, adding = true)
        assertEquals(base + (4L..6L), narrow) // 9 and 10 were selected before and stay so
        val back = SelectionLogic.dragRange(base, order, anchor = 4, current = 4, adding = true)
        assertEquals(base + 4L, back)
    }

    @Test fun `starting on a selected tile deselects the range`() {
        val base = (0L..11L).toSet()
        val r = SelectionLogic.dragRange(base, order, anchor = 5, current = 8, adding = false)
        assertEquals(base - (5L..8L).toSet(), r)
    }

    @Test fun `current index outside the list is clamped and a bad anchor changes nothing`() {
        assertEquals((10L..11L).toSet(), SelectionLogic.dragRange(emptySet(), order, 10, 99, true))
        assertEquals(setOf(1L), SelectionLogic.dragRange(setOf(1L), order, -1, 4, true))
    }

    @Test fun `grid selection ticks once per tile, not per move`() {
        val s = GridSelection<Long>()
        s.startDrag(order, 3)
        assertEquals(setOf(3L), s.selected)
        assertTrue(s.dragTo(order, 5))
        assertFalse(s.dragTo(order, 5))
        assertEquals((3L..5L).toSet(), s.selected)
        assertTrue(s.dragTo(order, 4))
        assertEquals((3L..4L).toSet(), s.selected)
        s.endDrag()
        assertFalse(s.dragTo(order, 9))
    }

    @Test fun `days left rounds up and is zero when due`() {
        val day = TimeUnit.DAYS.toMillis(1)
        val now = 1_700_000_000_000L
        assertEquals(30, SelectionLogic.daysLeft(now + 30 * day, now))
        assertEquals(30, SelectionLogic.daysLeft(now + 29 * day + 1, now))
        assertEquals(1, SelectionLogic.daysLeft(now + 1, now))
        assertEquals(0, SelectionLogic.daysLeft(now, now))
        assertEquals(0, SelectionLogic.daysLeft(now - day, now))
    }

    @Test fun `seven days or fewer is soon`() {
        assertTrue(SelectionLogic.isSoon(7))
        assertTrue(SelectionLogic.isSoon(0))
        assertFalse(SelectionLogic.isSoon(8))
        assertEquals("1 day", SelectionLogic.daysLeftLabel(1))
        assertEquals("12 days", SelectionLogic.daysLeftLabel(12))
    }

    @Test fun `item counts read naturally`() {
        assertEquals("1 item", SelectionLogic.items(1))
        assertEquals("${"%,d".format(1204)} items", SelectionLogic.items(1204))
        assertEquals("3 items", SelectionLogic.items(3))
    }

    @Test fun `auto scroll only near the edges and faster closer to them`() {
        assertEquals(0f, SelectionLogic.autoScrollSpeed(500f, 1000f, 100f, 20f), 0f)
        assertEquals(-20f, SelectionLogic.autoScrollSpeed(0f, 1000f, 100f, 20f), 0.001f)
        assertEquals(-10f, SelectionLogic.autoScrollSpeed(50f, 1000f, 100f, 20f), 0.001f)
        assertEquals(10f, SelectionLogic.autoScrollSpeed(950f, 1000f, 100f, 20f), 0.001f)
        assertEquals(20f, SelectionLogic.autoScrollSpeed(1200f, 1000f, 100f, 20f), 0.001f)
    }
}
