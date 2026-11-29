package com.iwankurnia.gallery.feature.organise.vault

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PinRecordTest {
    private val b64 = Base64.getEncoder()

    private fun record(iterations: Any = 120_000, salt: ByteArray = ByteArray(16) { it.toByte() }, hash: ByteArray = ByteArray(32) { (it * 3).toByte() }, prefix: String = "pbkdf2-sha256") =
        listOf(prefix, iterations.toString(), b64.encodeToString(salt), b64.encodeToString(hash)).joinToString("$")

    @Test fun `a record made by PinHasher splits into the parts Files takes`() {
        val salt = ByteArray(16) { (it + 7).toByte() }
        val stored = PinHasher.hash("246813", salt = salt)
        val r = PinRecord.parse(stored) ?: throw AssertionError("PinHasher's record should parse")
        assertEquals(PinHasher.DEFAULT_ITERATIONS, r.iterations)
        assertArrayEquals(salt, r.salt)
        assertEquals(32, r.hash.size)
        // Files stores the parts back in the same format, unchanged: the same PIN must still verify.
        val rebuilt = listOf("pbkdf2-sha256", r.iterations.toString(), b64.encodeToString(r.salt), b64.encodeToString(r.hash)).joinToString("$")
        assertEquals(stored, rebuilt)
        assertTrue(PinHasher.verify("246813", rebuilt))
    }

    @Test fun `the limits Files checks are respected`() {
        assertNotNull(PinRecord.parse(record(iterations = 100_000)))
        assertNotNull(PinRecord.parse(record(iterations = 10_000_000)))
        assertNull(PinRecord.parse(record(iterations = 99_999)))
        assertNull(PinRecord.parse(record(iterations = 10_000_001)))
        assertNotNull(PinRecord.parse(record(salt = ByteArray(64))))
        assertNull(PinRecord.parse(record(salt = ByteArray(15))))
        assertNull(PinRecord.parse(record(salt = ByteArray(65))))
        assertNull(PinRecord.parse(record(hash = ByteArray(31))))
        assertNull(PinRecord.parse(record(hash = ByteArray(33))))
    }

    @Test fun `anything that isn't a record is refused`() {
        assertNull(PinRecord.parse(null))
        assertNull(PinRecord.parse(""))
        assertNull(PinRecord.parse(record(prefix = "pbkdf2-sha1")))
        assertNull(PinRecord.parse(record(iterations = "many")))
        assertNull(PinRecord.parse("pbkdf2-sha256$120000$" + b64.encodeToString(ByteArray(16))))
        assertNull(PinRecord.parse(record() + "\$extra"))
        assertNull(PinRecord.parse("pbkdf2-sha256$120000$!!not base64!!$" + b64.encodeToString(ByteArray(32))))
    }
}
