package com.iwankurnia.gallery.feature.organise.vault

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN storage: only a salted PBKDF2-HMAC-SHA256 hash is kept, as
 * "pbkdf2-sha256$<iterations>$<salt base64>$<hash base64>". The PIN itself is never stored.
 */
object PinHasher {
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 8
    const val DEFAULT_ITERATIONS = 120_000
    private const val PREFIX = "pbkdf2-sha256"
    private const val SEP = '$'
    private val random = SecureRandom()

    fun isValid(pin: String): Boolean = pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    fun hash(pin: String, iterations: Int = DEFAULT_ITERATIONS, salt: ByteArray = ByteArray(16).also(random::nextBytes)): String {
        require(isValid(pin)) { "PIN must be $MIN_LENGTH to $MAX_LENGTH digits" }
        val b64 = Base64.getEncoder()
        return listOf(PREFIX, iterations.toString(), b64.encodeToString(salt), b64.encodeToString(derive(pin, salt, iterations)))
            .joinToString(SEP.toString())
    }

    fun verify(pin: String, stored: String): Boolean {
        val parts = stored.split(SEP)
        if (parts.size != 4 || parts[0] != PREFIX) return false
        val iterations = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return false
        return runCatching {
            val dec = Base64.getDecoder()
            val salt = dec.decode(parts[2])
            val expected = dec.decode(parts[3])
            MessageDigest.isEqual(derive(pin, salt, iterations), expected)
        }.getOrDefault(false)
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }
}

/** Wrong-PIN back-off: five free tries, then 30 s, doubling for each further miss, at most 16 min. */
object PinPolicy {
    const val FREE_TRIES = 5
    const val MAX_WAIT_MS = 30_000L shl 5

    fun lockoutMillis(failures: Int): Long =
        if (failures < FREE_TRIES) 0L else 30_000L shl minOf(failures - FREE_TRIES, 5)

    /**
     * When the wait after [failures] wrong tries ends, on the elapsed-time clock
     * (SystemClock.elapsedRealtime), which changing the date and time does not move; 0 = no wait.
     * [stored] and [storedBoot] are the deadline kept earlier and the boot count it was set in.
     * That clock starts again at zero on every boot, so after a restart ([boot] differs) the full
     * wait for [failures] starts again from [now]. The wait left is never longer than that full wait
     * (itself at most [MAX_WAIT_MS]), whatever was stored, so nothing can lock the owner out longer.
     */
    fun waitDeadline(failures: Int, stored: Long, storedBoot: Int, now: Long, boot: Int): Long {
        val full = lockoutMillis(failures)
        if (full <= 0L) return 0L
        val deadline = if (boot != storedBoot) now + full else stored
        return if (deadline <= now) 0L else minOf(deadline, now + full)
    }
}

sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val triesBeforeWait: Int) : PinResult
    data class Wait(val untilMillis: Long) : PinResult
}
