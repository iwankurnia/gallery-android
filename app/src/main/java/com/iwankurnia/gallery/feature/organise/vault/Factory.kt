package com.iwankurnia.gallery.feature.organise.vault

import android.content.Context
import com.iwankurnia.gallery.core.data.HiddenVault

/** Hidden from 1.1: a client of the Files app's vault. AppContainer calls this once; screens reach the full API via [FilesVaultClient]. */
fun createHiddenVault(context: Context): HiddenVault = FilesVaultClient(context)
