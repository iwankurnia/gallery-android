package com.iwankurnia.gallery.feature.organise.vault

import android.content.Context
import com.iwankurnia.gallery.core.data.HiddenVault

/** The real encrypted vault; AppContainer calls this once. Screens reach the full API via [EncryptedVault]. */
fun createHiddenVault(context: Context): HiddenVault = EncryptedVault(context)
