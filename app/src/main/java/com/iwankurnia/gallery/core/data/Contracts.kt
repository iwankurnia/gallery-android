package com.iwankurnia.gallery.core.data

import com.iwankurnia.gallery.core.model.ColourFilter
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.flow.StateFlow

/*
 * Interfaces the core needs from feature packages. AppContainer gets each implementation from a
 * factory function that lives in the feature package that owns it, so feature work never edits core.
 */

/** GPS position of every photo that has one (from EXIF), filled in the background and cached. */
interface LocationIndex {
    val locations: StateFlow<Map<Long, LatLon>>
    fun start()
}

/** Main colour of every photo, read from a small thumbnail on the phone (Palette), cached. */
interface ColourIndex {
    val colours: StateFlow<Map<Long, ColourFilter>>
    fun start()
}

/** The encrypted Hidden vault (owned by feature.organise). */
interface HiddenVault {
    /** Number of items in the vault; readable without unlocking. */
    val count: StateFlow<Int>
    /**
     * Copies each item into the vault (encrypted), then asks Android to delete the original.
     * [requestDelete] must launch the system delete request and return true when the user allowed it.
     * Returns how many items ended up hidden.
     */
    suspend fun hide(items: List<MediaItem>, requestDelete: suspend (List<MediaItem>) -> Boolean): Int
}

/** Empty stand-ins used until a feature provides the real thing. */
object NoLocations : LocationIndex {
    override val locations: StateFlow<Map<Long, LatLon>> = kotlinx.coroutines.flow.MutableStateFlow(emptyMap())
    override fun start() {}
}

object NoColours : ColourIndex {
    override val colours: StateFlow<Map<Long, ColourFilter>> = kotlinx.coroutines.flow.MutableStateFlow(emptyMap())
    override fun start() {}
}
