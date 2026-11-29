package com.iwankurnia.gallery.feature.organise.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinAndIndexTest {
    private val fast = 1_000

    @Test fun `right PIN verifies, wrong one does not`() {
        val stored = PinHasher.hash("4821", iterations = fast)
        assertTrue(PinHasher.verify("4821", stored))
        assertFalse(PinHasher.verify("4822", stored))
        assertFalse(PinHasher.verify("48210", stored))
    }

    @Test fun `stored form holds no PIN and is salted`() {
        val a = PinHasher.hash("123456", iterations = fast)
        val b = PinHasher.hash("123456", iterations = fast)
        assertFalse(a.contains("123456"))
        assertNotEquals(a, b)
        assertTrue(a.startsWith("pbkdf2-sha256$1000$"))
        assertTrue(PinHasher.verify("123456", b))
    }

    @Test fun `PIN must be 4 to 8 digits`() {
        assertTrue(PinHasher.isValid("0000"))
        assertTrue(PinHasher.isValid("12345678"))
        assertFalse(PinHasher.isValid("123"))
        assertFalse(PinHasher.isValid("123456789"))
        assertFalse(PinHasher.isValid("12a4"))
    }

    @Test fun `damaged stored hashes never verify`() {
        assertFalse(PinHasher.verify("1234", ""))
        assertFalse(PinHasher.verify("1234", "pbkdf2-sha256\$x\$abc\$def"))
        assertFalse(PinHasher.verify("1234", "md5\$1000\$abc\$def"))
    }

    @Test fun `five free tries, then a doubling wait with a ceiling`() {
        assertEquals(0L, PinPolicy.lockoutMillis(4))
        assertEquals(30_000L, PinPolicy.lockoutMillis(5))
        assertEquals(60_000L, PinPolicy.lockoutMillis(6))
        assertEquals(960_000L, PinPolicy.lockoutMillis(10))
        assertEquals(960_000L, PinPolicy.lockoutMillis(50))
    }

    @Test fun `index JSON round trip keeps every field`() {
        val e = VaultEntry(
            id = "6f1c", displayName = "PXL_20251127_101500.jpg", mimeType = "image/jpeg",
            dateTaken = 1_764_238_500_000L, dateAdded = 1_764_238_501_000L, sizeBytes = 3_456_789L,
            width = 4032, height = 3024, relativePath = "DCIM/Camera/", isVideo = false,
            durationMs = 0L, orientation = 90, hiddenAt = 1_764_300_000_000L,
        )
        val v = e.copy(id = "9a2b", displayName = "clip.mp4", mimeType = "video/mp4", isVideo = true, durationMs = 12_345L)
        val index = VaultIndex(entries = listOf(e, v))
        assertEquals(index, VaultIndexCodec.decode(VaultIndexCodec.encode(index)))
    }

    @Test fun `index ignores unknown fields from a newer version`() {
        val text = """{"version":1,"entries":[{"id":"a","displayName":"n","mimeType":"image/png","dateTaken":1,"sizeBytes":2,"width":3,"height":4,"relativePath":"Pictures/","isVideo":false,"future":true}]}"""
        assertEquals("a", VaultIndexCodec.decode(text).entries.single().id)
    }
}
