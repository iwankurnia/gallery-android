package com.iwankurnia.gallery.core.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRequesterBatchTest {
    @Test fun `big selections are asked in batches of 500, in order`() = runTest {
        val asked = mutableListOf<List<Int>>()
        val ok = askInBatches((1..1201).toList(), MediaRequester.MAX_PER_REQUEST) { asked += it; true }
        assertTrue(ok)
        assertEquals(listOf(500, 500, 201), asked.map { it.size })
        assertEquals((1..1201).toList(), asked.flatten())
    }

    @Test fun `a small selection is one request`() = runTest {
        var asked = 0
        assertTrue(askInBatches((1..12).toList(), MediaRequester.MAX_PER_REQUEST) { asked++; true })
        assertEquals(1, asked)
    }

    @Test fun `stops at the first refusal`() = runTest {
        var asked = 0
        val ok = askInBatches((1..1500).toList(), 500) { asked++; asked < 2 }
        assertFalse(ok)
        assertEquals(2, asked)
    }

    @Test fun `nothing to ask is not a yes`() = runTest {
        var asked = 0
        assertFalse(askInBatches(emptyList<Int>(), 500) { asked++; true })
        assertEquals(0, asked)
    }
}
