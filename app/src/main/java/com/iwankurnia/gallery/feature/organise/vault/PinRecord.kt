package com.iwankurnia.gallery.feature.organise.vault

import java.util.Base64

/**
 * Gallery 1.0's stored PIN ("pbkdf2-sha256$<iterations>$<salt base64>$<hash base64>", see
 * [PinHasher]) split into the parts Files' `adopt_pin` takes. Files stores them as its own PIN
 * record unchanged, so the same PIN keeps working and the user never sees it change.
 */
class PinRecord(val iterations: Int, val salt: ByteArray, val hash: ByteArray) {
    companion object {
        /** The limits Files checks (VAULT_PROVIDER.md, "Handing over the PIN"). */
        const val MIN_ITERATIONS = 100_000
        const val MAX_ITERATIONS = 10_000_000
        const val MIN_SALT_BYTES = 16
        const val MAX_SALT_BYTES = 64
        const val HASH_BYTES = 32

        /** The parts of [stored], or null when it isn't a record Files would accept. */
        fun parse(stored: String?): PinRecord? {
            val parts = stored?.trim()?.split('$') ?: return null
            if (parts.size != 4 || parts[0] != "pbkdf2-sha256") return null
            val iterations = parts[1].toIntOrNull()?.takeIf { it in MIN_ITERATIONS..MAX_ITERATIONS } ?: return null
            val decoder = Base64.getDecoder()
            val salt = runCatching { decoder.decode(parts[2]) }.getOrNull() ?: return null
            val hash = runCatching { decoder.decode(parts[3]) }.getOrNull() ?: return null
            if (salt.size !in MIN_SALT_BYTES..MAX_SALT_BYTES || hash.size != HASH_BYTES) return null
            return PinRecord(iterations, salt, hash)
        }
    }
}
