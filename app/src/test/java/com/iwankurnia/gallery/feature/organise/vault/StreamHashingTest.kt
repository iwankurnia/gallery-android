package com.iwankurnia.gallery.feature.organise.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Random

class StreamHashingTest {
    private class FakeSink(val failWritesAfter: Long = Long.MAX_VALUE, val failClose: Boolean = false) : PipeSink {
        val received = ByteArrayOutputStream()
        var closed = false
        var errorMessage: String? = null
        private var written = 0L
        override val stream: OutputStream = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (written + len > failWritesAfter) throw IOException("EPIPE")
                received.write(b, off, len)
                written += len
            }
        }
        override fun close() {
            if (failClose) throw IOException("close failed")
            closed = true
        }
        override fun closeWithError(message: String) { errorMessage = message }
    }

    private fun sha256Hex(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun data(size: Int) = ByteArray(size).also { Random(42).nextBytes(it) }

    @Test fun `the writer reports exactly what went through, hashed while streaming`() {
        val bytes = data(3 * 1024 * 1024 + 17)
        val sink = FakeSink()
        val r = writeHashing(sink) { out -> ByteArrayInputStream(bytes).copyTo(out, 64 * 1024) }
        val done = r as WriteResult.Done
        assertEquals(bytes.size.toLong(), done.written.size)
        assertEquals(sha256Hex(bytes), done.written.sha256)
        assertTrue(sink.received.toByteArray().contentEquals(bytes))
        assertTrue(sink.closed)
        assertNull(sink.errorMessage)
    }

    @Test fun `an empty source is a zero-byte write with the empty hash`() {
        val r = writeHashing(FakeSink()) { }
        assertEquals(Written(0, sha256Hex(ByteArray(0))), (r as WriteResult.Done).written)
    }

    @Test fun `a source that fails half-way tells the reader instead of closing normally`() {
        val sink = FakeSink()
        val failing = object : InputStream() {
            var n = 0
            override fun read(): Int = if (n++ < 1000) 7 else throw IOException("card removed")
        }
        val r = writeHashing(sink) { out -> failing.copyTo(out) }
        assertTrue(r is WriteResult.Failed)
        assertFalse(sink.closed)
        assertEquals("card removed", sink.errorMessage)
    }

    @Test fun `the reader going away fails the writer too`() {
        val sink = FakeSink(failWritesAfter = 10_000)
        val r = writeHashing(sink) { out -> ByteArrayInputStream(data(100_000)).copyTo(out, 4096) }
        assertTrue(r is WriteResult.Failed)
        assertFalse(sink.closed)
    }

    @Test fun `a failed normal close counts as a failure`() {
        val sink = FakeSink(failClose = true)
        val r = writeHashing(sink) { out -> out.write(data(10)) }
        assertTrue(r is WriteResult.Failed)
        assertEquals("close failed", sink.errorMessage)
    }

    @Test fun `only writes that went through are counted and hashed`() {
        val target = object : OutputStream() {
            var calls = 0
            override fun write(b: Int) { if (++calls > 3) throw IOException("full") }
        }
        val h = HashingOutputStream(target)
        repeat(3) { h.write(it) }
        runCatching { h.write(9) }
        assertEquals(Written(3, sha256Hex(byteArrayOf(0, 1, 2))), h.result())
    }

    @Test fun `Files' answer must match in size and hash, any case`() {
        val w = Written(5, "abcdef0123")
        assertTrue(w.matches(5, "ABCDEF0123"))
        assertFalse(w.matches(4, "abcdef0123"))
        assertFalse(w.matches(5, "abcdef0124"))
        assertFalse(w.matches(5, null))
    }
}
