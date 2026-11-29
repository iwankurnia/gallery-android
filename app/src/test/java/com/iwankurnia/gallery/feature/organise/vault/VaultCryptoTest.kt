package com.iwankurnia.gallery.feature.organise.vault

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Random
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Round trips with a plain JCE AES-256 key standing in for the Keystore key. */
class VaultCryptoTest {
    @get:Rule val tmp = TemporaryFolder()

    private val master: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val seg = 1024
    private val crypto = VaultCrypto({ master }, segmentSize = seg)

    private fun data(n: Int) = ByteArray(n).also { Random(n.toLong()).nextBytes(it) }

    private fun encrypt(plain: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        assertEquals(plain.size.toLong(), crypto.encrypt(ByteArrayInputStream(plain), out))
        return out.toByteArray()
    }

    @Test fun `round trip at every segment boundary`() {
        for (n in listOf(0, 1, seg - 1, seg, seg + 1, 2 * seg, 3 * seg + 17)) {
            val plain = data(n)
            val enc = encrypt(plain)
            val header = crypto.headerLength(ByteArrayInputStream(enc))
            assertEquals("length for $n", crypto.expectedFileLength(n.toLong(), header), enc.size.toLong())
            assertArrayEquals("content for $n", plain, crypto.decrypt(ByteArrayInputStream(enc)).readBytes())
        }
    }

    @Test fun `streams large content one small read at a time`() {
        val plain = data(50 * seg + 3)
        val stream = crypto.decrypt(ByteArrayInputStream(encrypt(plain)))
        val out = ByteArrayOutputStream()
        val buf = ByteArray(97)
        while (true) { val r = stream.read(buf); if (r < 0) break; out.write(buf, 0, r) }
        assertArrayEquals(plain, out.toByteArray())
    }

    @Test fun `each file gets fresh keys so equal plaintext encrypts differently`() {
        val plain = data(300)
        assertTrue(!encrypt(plain).contentEquals(encrypt(plain)))
    }

    @Test fun `a flipped byte fails authentication`() {
        val enc = encrypt(data(3 * seg))
        enc[enc.size - seg / 2] = (enc[enc.size - seg / 2].toInt() xor 1).toByte()
        expectFailure { crypto.decrypt(ByteArrayInputStream(enc)).readBytes() }
    }

    @Test fun `dropping the last segment is detected`() {
        val enc = encrypt(data(3 * seg))
        val cut = enc.copyOf(enc.size - (seg + VaultCrypto.TAG_BYTES))
        expectFailure { crypto.decrypt(ByteArrayInputStream(cut)).readBytes() }
    }

    @Test fun `appending bytes is detected`() {
        val enc = encrypt(data(seg))
        expectFailure { crypto.decrypt(ByteArrayInputStream(enc + ByteArray(40))).readBytes() }
    }

    @Test fun `another master key cannot read it`() {
        val enc = encrypt(data(10))
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        expectFailure { VaultCrypto({ other }, seg).decrypt(ByteArrayInputStream(enc)).readBytes() }
    }

    @Test fun `random access reads match the plaintext`() {
        val plain = data(5 * seg + 300)
        val f = tmp.newFile("x.bin").apply { writeBytes(encrypt(plain)) }
        crypto.openRandom(f).use { r ->
            assertEquals(plain.size.toLong(), r.size)
            for (pos in listOf(0, 1, seg - 3, seg, 3 * seg + 5, plain.size - 10)) {
                val buf = ByteArray(64)
                var got = 0
                while (got < buf.size) {
                    val n = r.readAt((pos + got).toLong(), buf, got, buf.size - got)
                    if (n < 0) break
                    got += n
                }
                val want = minOf(64, plain.size - pos)
                assertEquals(want, got)
                assertArrayEquals(plain.copyOfRange(pos, pos + want), buf.copyOf(want))
            }
            assertEquals(-1, r.readAt(plain.size.toLong(), ByteArray(4), 0, 4))
        }
    }

    @Test fun `byte helpers round trip`() {
        val text = "{\"entries\":[]}".encodeToByteArray()
        assertArrayEquals(text, crypto.decryptBytes(crypto.encryptBytes(text)))
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            fail("expected a failure")
        } catch (_: Exception) {
        }
    }
}
