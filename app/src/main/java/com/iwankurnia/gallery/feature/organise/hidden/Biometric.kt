package com.iwankurnia.gallery.feature.organise.hidden

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

private const val AUTHENTICATORS = BIOMETRIC_STRONG or BIOMETRIC_WEAK

internal fun biometricAvailable(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

/** Shows the system fingerprint (or face) prompt. "Use PIN" and errors call [onUsePin]. */
internal fun promptBiometric(activity: FragmentActivity, onSuccess: () -> Unit, onUsePin: () -> Unit, title: String = "Unlock Hidden") {
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle("Use your fingerprint")
        .setAllowedAuthenticators(AUTHENTICATORS)
        .setNegativeButtonText("Use PIN")
        .setConfirmationRequired(false)
        .build()
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON) onUsePin()
        }
    })
    prompt.authenticate(info)
}
