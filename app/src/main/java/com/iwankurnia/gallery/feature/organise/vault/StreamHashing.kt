package com.iwankurnia.gallery.feature.organise.vault

import java.io.OutputStream
import java.security.MessageDigest

/** Size and SHA-256 (lowercase hex) of the bytes a writer sent. */
data class Written(val size: Long, val sha256: String) {
    /** Whether Files' answer ([size], [sha256] of what it read back) is exactly what was sent. */
    fun matches(size: Long, sha256: String?): Boolean =
        this.size == size && sha256 != null && sha256.equals(this.sha256, ignoreCase = true)
}

/**
 * Counts and hashes everything written through it, after each write succeeds. [close] does not
 * close [out]: the owner of the pipe closes it (normally, or with an error the reader sees).
 */
class HashingOutputStream(private val out: OutputStream) : OutputStream() {
    private val digest = MessageDigest.getInstance("SHA-256")
    var count = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        digest.update(b.toByte())
        count++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        digest.update(b, off, len)
        count += len
    }

    override fun flush() = out.flush()

    override fun close() = flush()

    /** What went through so far. Call once, at the end. */
    fun result(): Written = Written(count, digest.digest().toHex())
}

/** The writing end of a pipe: its stream, a normal close, and a close that tells the reader it failed. */
interface PipeSink {
    val stream: OutputStream
    fun close()
    fun closeWithError(message: String)
}

sealed interface WriteResult {
    data class Done(val written: Written) : WriteResult
    data class Failed(val error: Throwable) : WriteResult
}

/**
 * Runs [produce] into [sink], counting and hashing as it goes. Never throws: on any failure the
 * reader is told through [PipeSink.closeWithError], so it can't mistake a cut-off copy for a whole one.
 */
fun writeHashing(sink: PipeSink, produce: (OutputStream) -> Unit): WriteResult {
    val hashing = HashingOutputStream(sink.stream)
    return try {
        produce(hashing)
        hashing.flush()
        val written = hashing.result()
        sink.close()
        WriteResult.Done(written)
    } catch (t: Throwable) {
        runCatching { sink.closeWithError(t.message?.take(200) ?: t.javaClass.simpleName) }
        WriteResult.Failed(t)
    }
}

internal fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val out = CharArray(size * 2)
    forEachIndexed { i, b ->
        val v = b.toInt() and 0xff
        out[i * 2] = digits[v ushr 4]
        out[i * 2 + 1] = digits[v and 0x0f]
    }
    return String(out)
}
