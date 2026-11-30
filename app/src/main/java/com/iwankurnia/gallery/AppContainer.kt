package com.iwankurnia.gallery

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.iwankurnia.gallery.core.data.AlbumStore
import com.iwankurnia.gallery.core.data.EditOriginals
import com.iwankurnia.gallery.core.data.MediaRepository
import com.iwankurnia.gallery.core.data.MediaResolver
import com.iwankurnia.gallery.core.data.PlaceNames
import com.iwankurnia.gallery.core.data.SettingsStore
import com.iwankurnia.gallery.feature.browse.index.createColourIndex
import com.iwankurnia.gallery.feature.browse.index.createLocationIndex
import com.iwankurnia.gallery.feature.organise.vault.createHiddenVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Hand-made dependency container: one instance of each store for the whole app. */
class AppContainer(context: Context) {
    val app: Context = context.applicationContext
    val settings = SettingsStore(app)
    val media = MediaRepository(app)
    val albums = AlbumStore(app)
    val places = PlaceNames(app, settings)
    val locations = createLocationIndex(app, media, settings)
    val colours = createColourIndex(app, media)
    val resolver = MediaResolver(media, albums, locations, colours)
    val vault = createHiddenVault(app)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val originalsPruned = AtomicBoolean(false)

    /** Called once media access is granted. */
    fun startBackgroundWork() {
        media.refresh()
        locations.start()
        colours.start()
        if (originalsPruned.compareAndSet(false, true)) scope.launch { pruneEditOriginals() }
    }

    /**
     * Once per app start, after the library has loaded: drops the editor's kept originals of photos
     * that are no longer on the phone (deleted or hidden elsewhere). Only with access to the whole
     * library, since partial access hides photos that still exist; and never on an empty or failed
     * listing, which is more likely a glitch than a phone with no photos left.
     */
    private suspend fun pruneEditOriginals() {
        media.media.filterNotNull().first()
        val full = listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            .all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!full) return
        val ids = media.allIds()?.takeIf { it.isNotEmpty() } ?: return
        runCatching { EditOriginals.prune(app, ids) }
    }
}

class GalleryApplication : Application(), SingletonImageLoader.Factory {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                // Grid tiles come from Android's on-disk thumbnail store (fast on every app start).
                add(com.iwankurnia.gallery.core.ui.SystemThumbFetcher.Factory())
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(true)
            .build()
}

val Context.container: AppContainer get() = (applicationContext as GalleryApplication).container

@Composable
fun appContainer(): AppContainer = LocalContext.current.container
