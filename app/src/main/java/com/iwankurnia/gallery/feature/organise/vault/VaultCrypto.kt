package com.iwankurnia.gallery.feature.organise.vault

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * File encryption for the Hidden vault. Pure JVM (no Android types), so it is unit-tested with a plain
 * JCE key; on the phone the [masterKey] lives in the Android Keystore.
 *
 * Why not one AES-GCM pass through CipherOutputStream/CipherInputStream: on Android both the Keystore
 * and Conscrypt GCM ciphers hold the whole message in memory until doFinal (to check the tag before
 * releasing plaintext), so a 2 GB video would not fit. Instead every file gets its own random 256-bit
 * data key, wrapped (AES-GCM) by the master key, and the content is cut into [segmentSize] segments,
 * each sealed with AES-256-GCM on its own (the "STREAM" construction Tink uses):
 *
 *   nonce(12) = noncePrefix(7) | segmentIndex(4, big-endian) | lastSegment(1)
 *   aad       = the whole file header
 *
 * Reordered, dropped, truncated or appended segments all fail authentication. Memory use is one
 * segment, and any byte range can be read without decrypting the rest (videos, thumbnails).
 *
 * File layout: "GVLT" | version(1) | segmentSize(4) | wrappedKeyLength(2) | wrappedKey | noncePrefix(7) | segments
 * where wrappedKey = iv(12) | AES-GCM(dataKey)(32 + 16 tag) and each segment = ciphertext | tag(16).
 */
class VaultCrypto(
    private val masterKey: () -> SecretKey,
    val segmentSize: Int = DEFAULT_SEGMENT,
    private val random: SecureRandom = SecureRandom(),
) {
    private val keyCache = ConcurrentHashMap<String, SecretKey>()

    /** Forgets the unwrapped data keys kept for speed (called when the vault locks). */
    fun clearKeyCache() = keyCache.clear()

    /** Encrypts [input] to [output] (header + segments). Returns the number of plaintext bytes. */
    fun encrypt(input: InputStream, output: OutputStream): Long {
        val dataKeyBytes = ByteArray(32).also(random::nextBytes)
        val dataKey = SecretKeySpec(dataKeyBytes, "AES")
        val prefix = ByteArray(PREFIX).also(random::nextBytes)
        val header = writeHeader(segmentSize, wrap(dataKeyBytes), prefix)
        dataKeyBytes.fill(0)
        output.write(header)

        val cipher = Cipher.getInstance(TRANSFORM)
        var cur = ByteArray(segmentSize)
        var next = ByteArray(segmentSize)
        var curLen = readFully(input, cur)
        var index = 0
        var total = curLen.toLong()
        while (true) {
            val nextLen = if (curLen < segmentSize) 0 else readFully(input, next)
            val last = nextLen == 0
            cipher.init(Cipher.ENCRYPT_MODE, dataKey, GCMParameterSpec(TAG_BITS, nonce(prefix, index, last)))
            cipher.updateAAD(header)
            output.write(cipher.doFinal(cur, 0, curLen))
            if (last) break
            index++
            val t = cur; cur = next; next = t
            curLen = nextLen
            total += nextLen
        }
        output.flush()
        return total
    }

    /** A stream of the plaintext of an encrypted file; reads one segment at a time. */
    fun decrypt(input: InputStream): InputStream {
        val h = readHeader(input)
        return SegmentDecryptStream(input, unwrap(h.wrappedKey), h)
    }

    /** Random access to the plaintext of an encrypted file (video playback, video frames). */
    fun openRandom(file: File): VaultRandomReader {
        val raf = RandomAccessFile(file, "r")
        try {
            val h = readHeader(RafInputStream(raf))
            return VaultRandomReader(raf, unwrap(h.wrappedKey), h)
        } catch (e: Exception) {
            raf.close()
            throw e
        }
    }

    fun encryptBytes(plain: ByteArray): ByteArray =
        ByteArrayOutputStream(plain.size + 128).also { encrypt(ByteArrayInputStream(plain), it) }.toByteArray()

    fun decryptBytes(data: ByteArray): ByteArray = decrypt(ByteArrayInputStream(data)).use { it.readBytes() }

    /** Size the encrypted file must have for [plainBytes] of content (used to verify a fresh copy). */
    fun expectedFileLength(plainBytes: Long, headerLength: Int): Long {
        val segments = if (plainBytes == 0L) 1L else (plainBytes + segmentSize - 1) / segmentSize
        return headerLength + plainBytes + segments * TAG_BYTES
    }

    /** Reads only the header of an encrypted file (to learn its length). */
    fun headerLength(input: InputStream): Int = readHeader(input).bytes.size

    private fun wrap(dataKey: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        val iv = c.iv
        require(iv.size == IV) { "unexpected IV size ${iv.size}" }
        return iv + c.doFinal(dataKey)
    }

    private fun unwrap(wrapped: ByteArray): SecretKey {
        val cacheKey = Base64.getEncoder().encodeToString(wrapped)
        keyCache[cacheKey]?.let { return it }
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(TAG_BITS, wrapped, 0, IV))
        val raw = c.doFinal(wrapped, IV, wrapped.size - IV)
        val key = SecretKeySpec(raw, "AES")
        raw.fill(0)
        keyCache[cacheKey] = key
        return key
    }

    class Header(val segmentSize: Int, val wrappedKey: ByteArray, val prefix: ByteArray, val bytes: ByteArray)

    companion object {
        const val DEFAULT_SEGMENT = 64 * 1024
        const val TAG_BYTES = 16
        private const val TAG_BITS = 128
        private const val IV = 12
        private const val PREFIX = 7
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private val MAGIC = byteArrayOf('G'.code.toByte(), 'V'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())
        private const val VERSION: Byte = 1

        internal fun nonce(prefix: ByteArray, index: Int, last: Boolean): ByteArray =
            ByteBuffer.allocate(IV).put(prefix).putInt(index).put(if (last) 1 else 0).array()

        private fun writeHeader(segmentSize: Int, wrapped: ByteArray, prefix: ByteArray): ByteArray =
            ByteBuffer.allocate(4 + 1 + 4 + 2 + wrapped.size + prefix.size)
                .put(MAGIC).put(VERSION).putInt(segmentSize).putShort(wrapped.size.toShort()).put(wrapped).put(prefix)
                .array()

        internal fun readHeader(input: InputStream): Header {
            val d = DataInputStream(input)
            val magic = ByteArray(4).also { d.readFully(it) }
            if (!magic.contentEquals(MAGIC)) throw IOException("Not a vault file")
            val version = d.readByte()
            if (version != VERSION) throw IOException("Unknown vault file version $version")
            val seg = d.readInt()
            if (seg <= 0 || seg > 16 * 1024 * 1024) throw IOException("Bad segment size")
            val wrappedLen = d.readUnsignedShort()
            val wrapped = ByteArray(wrappedLen).also { d.readFully(it) }
            val prefix = ByteArray(PREFIX).also { d.readFully(it) }
            return Header(seg, wrapped, prefix, writeHeader(seg, wrapped, prefix))
        }

        internal fun readFully(input: InputStream, buf: ByteArray, off: Int = 0, len: Int = buf.size): Int {
            var n = 0
            while (n < len) {
                val r = input.read(buf, off + n, len - n)
                if (r < 0) break
                n += r
            }
            return n
        }
    }
}

/** Decrypts segment by segment as the caller reads. */
private class SegmentDecryptStream(
    private val src: InputStream,
    private val key: SecretKey,
    private val header: VaultCrypto.Header,
) : InputStream() {
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val chunk = ByteArray(header.segmentSize + VaultCrypto.TAG_BYTES + 1)
    private var lookahead = -1
    private var plain = ByteArray(0)
    private var pos = 0
    private var index = 0
    private var finished = false

    private fun fill(): Boolean {
        if (finished) return false
        val want = header.segmentSize + VaultCrypto.TAG_BYTES
        var n = 0
        if (lookahead >= 0) { chunk[0] = lookahead.toByte(); n = 1; lookahead = -1 }
        n += VaultCrypto.readFully(src, chunk, n, want - n)
        var last = n < want
        if (!last) {
            val b = src.read()
            if (b < 0) last = true else lookahead = b
        }
        if (n < VaultCrypto.TAG_BYTES) throw EOFException("Vault file is truncated")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, VaultCrypto.nonce(header.prefix, index, last)))
        cipher.updateAAD(header.bytes)
        plain = cipher.doFinal(chunk, 0, n)
        pos = 0
        index++
        if (last) finished = true
        return true
    }

    override fun read(): Int {
        while (pos >= plain.size) if (!fill()) return -1
        return plain[pos++].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (pos >= plain.size) if (!fill()) return -1
        val n = minOf(len, plain.size - pos)
        System.arraycopy(plain, pos, b, off, n)
        pos += n
        return n
    }

    override fun available(): Int = plain.size - pos
    override fun close() = src.close()
}

/** Random-access plaintext reader over an encrypted file; caches the last decrypted segment. */
class VaultRandomReader internal constructor(
    private val raf: RandomAccessFile,
    private val key: SecretKey,
    private val header: VaultCrypto.Header,
) : Closeable {
    private val seg = header.segmentSize
    private val cipherSeg = seg + VaultCrypto.TAG_BYTES
    private val fileLength = raf.length()
    private val body = fileLength - header.bytes.size
    private val segments: Long = if (body <= 0) 0 else (body + cipherSeg - 1) / cipherSeg

    /** Plaintext length in bytes. */
    val size: Long = (body - segments * VaultCrypto.TAG_BYTES).coerceAtLeast(0)

    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val buf = ByteArray(cipherSeg)
    private var cachedIndex = -1L
    private var cached = ByteArray(0)

    /** Copies up to [len] bytes from [position]; returns the count, or -1 at the end. */
    @Synchronized
    fun readAt(position: Long, out: ByteArray, off: Int, len: Int): Int {
        if (position < 0) throw IOException("Negative position")
        if (position >= size || len <= 0) return if (len <= 0) 0 else -1
        val idx = position / seg
        load(idx)
        val inSeg = (position - idx * seg).toInt()
        val n = minOf(len, cached.size - inSeg)
        if (n <= 0) return -1
        System.arraycopy(cached, inSeg, out, off, n)
        return n
    }

    private fun load(idx: Long) {
        if (idx == cachedIndex) return
        val start = header.bytes.size + idx * cipherSeg
        val n = minOf(cipherSeg.toLong(), fileLength - start).toInt()
        raf.seek(start)
        raf.readFully(buf, 0, n)
        val last = idx == segments - 1
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, VaultCrypto.nonce(header.prefix, idx.toInt(), last)))
        cipher.updateAAD(header.bytes)
        cached = cipher.doFinal(buf, 0, n)
        cachedIndex = idx
    }

    @Synchronized
    override fun close() = raf.close()
}

private class RafInputStream(private val raf: RandomAccessFile) : InputStream() {
    override fun read(): Int = raf.read()
    override fun read(b: ByteArray, off: Int, len: Int): Int = raf.read(b, off, len)
}
