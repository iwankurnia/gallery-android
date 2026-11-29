package com.iwankurnia.gallery.feature.organise.vault

import android.content.Context
import com.iwankurnia.gallery.core.data.HiddenVault
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// Placeholder: the organise agent returns the real encrypted vault here.
fun createHiddenVault(context: Context): HiddenVault = object : HiddenVault {
    override val count: StateFlow<Int> = MutableStateFlow(0)
    override suspend fun hide(items: List<MediaItem>, requestDelete: suspend (List<MediaItem>) -> Boolean): Int = 0
}
