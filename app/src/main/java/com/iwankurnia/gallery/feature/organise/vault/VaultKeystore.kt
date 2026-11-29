package com.iwankurnia.gallery.feature.organise.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Gallery 1.0's vault master key ([LegacyVault]): AES-256-GCM, generated inside the Android Keystore
 * (StrongBox when the phone has one) and never leaves it. It only wraps the per-file data keys, so StrongBox's slowness
 * does not matter. Not bound to user authentication: the PIN and fingerprint gate the UI.
 */
internal object VaultKeystore {
    private const val ALIAS = "gallery_hidden_vault_v1"
    private const val TAG = "VaultKeystore"

    @Volatile private var cached: SecretKey? = null

    @Synchronized
    fun key(): SecretKey {
        cached?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        // Only ever make a key when none exists. If the alias is there but the key can't be read
        // right now (a Keystore hiccup), fail instead: a new key under the same alias would make
        // every hidden file unreadable for good. The vault reports itself unavailable and retries.
        val existing = if (ks.containsAlias(ALIAS)) {
            ks.getKey(ALIAS, null) as? SecretKey ?: throw IllegalStateException("Vault key exists but could not be read")
        } else null
        val key = existing ?: try {
            generate(strongBox = true)
        } catch (e: Exception) {
            // StrongBoxUnavailableException, or a ProviderException on phones that report it badly.
            Log.i(TAG, "StrongBox not available, using the TEE-backed Keystore: ${e.javaClass.simpleName}")
            runCatching { ks.deleteEntry(ALIAS) }
            generate(strongBox = false)
        }
        cached = key
        return key
    }

    /** Removes the key once Gallery 1.0's vault is empty and gone (nothing is left that it could open). */
    @Synchronized
    fun delete() {
        cached = null
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        }.onFailure { Log.w(TAG, "Couldn't delete the old vault key", it) }
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .apply { if (strongBox) setIsStrongBoxBacked(true) }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(spec)
            generateKey()
        }
    }
}
