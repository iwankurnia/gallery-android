package com.iwankurnia.gallery.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditOriginalsTest {
    @Test fun `kept files map to their photo id`() {
        assertEquals(123L, EditOriginals.idOf("123"))
        assertEquals(123L, EditOriginals.idOf("123.json"))
        assertEquals(123L, EditOriginals.idOf("123.tmp"))
        assertEquals(123L, EditOriginals.idOf("123.json.tmp"))
        assertNull(EditOriginals.idOf("notes.txt"))
        assertNull(EditOriginals.idOf(".json"))
    }

    @Test fun `stale files are those of photos no longer on the phone`() {
        val names = listOf("1", "1.json", "2", "2.json", "3.json.tmp", "readme")
        assertEquals(listOf("2", "2.json", "3.json.tmp"), EditOriginals.staleNames(names, keep = setOf(1L)))
        assertEquals(emptyList<String>(), EditOriginals.staleNames(names, keep = setOf(1L, 2L, 3L)))
    }
}
