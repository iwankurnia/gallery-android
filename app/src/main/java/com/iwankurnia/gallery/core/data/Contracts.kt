package com.iwankurnia.gallery.core.data

import android.content.Context
import androidx.compose.runtime.Composable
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

/**
 * Hidden: photos and videos in the one encrypted vault the Files app keeps for both apps (Gallery is
 * a client of it from 1.1). Owned by feature.organise.
 */
interface HiddenVault {
    /** What the Hidden tile shows: Files missing, locked, or open with a count. Kept current while the app runs. */
    val status: StateFlow<HiddenStatus>

    /** Opens the Files app (where the PIN and fingerprint are set); without it, the page to get Files. */
    fun openFiles(context: Context)

    /**
     * Hiding, for one screen. Composes what hiding needs there (Files' unlock screen, the "Hidden
     * needs the Files app" dialog) and returns the action. [requester] asks Android to delete the
     * originals once they are safely in the vault.
     */
    @Composable
    fun rememberHider(requester: MediaRequester): Hider
}

/** Hidden as the rest of the app sees it. */
sealed interface HiddenStatus {
    /** The Files app isn't installed (or can't share its vault with Gallery). */
    data object NeedsFiles : HiddenStatus
    /** Files is installed but turned off in Android's settings; its vault is untouched. */
    data object FilesOff : HiddenStatus
    data object Locked : HiddenStatus
    data class Open(val count: Int) : HiddenStatus
}

fun interface Hider {
    /**
     * Moves [items] into the vault, then asks Android to delete the originals; whatever Android
     * keeps is taken back out of the vault, so nothing is duplicated and nothing is lost. Never
     * throws. [onProgress] gets (done, total).
     */
    suspend fun hide(items: List<MediaItem>, onProgress: ((Int, Int) -> Unit)?): HideResult
}

/** How many ended up hidden, and a sentence to show when something needs saying. */
data class HideResult(val hidden: Int, val message: String?)

/** Saved-state key on the screen under the viewer: the id of the photo the viewer is showing. */
const val VIEWER_LAST_ID = "viewer.lastId"

/** Empty stand-ins used until a feature provides the real thing. */
object NoLocations : LocationIndex {
    override val locations: StateFlow<Map<Long, LatLon>> = kotlinx.coroutines.flow.MutableStateFlow(emptyMap())
    override fun start() {}
}

object NoColours : ColourIndex {
    override val colours: StateFlow<Map<Long, ColourFilter>> = kotlinx.coroutines.flow.MutableStateFlow(emptyMap())
    override fun start() {}
}
