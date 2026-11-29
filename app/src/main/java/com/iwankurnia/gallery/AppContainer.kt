package com.iwankurnia.gallery

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.iwankurnia.gallery.core.data.AlbumStore
import com.iwankurnia.gallery.core.data.MediaRepository
import com.iwankurnia.gallery.core.data.MediaResolver
import com.iwankurnia.gallery.core.data.PlaceNames
import com.iwankurnia.gallery.core.data.SettingsStore
import com.iwankurnia.gallery.feature.browse.index.createColourIndex
import com.iwankurnia.gallery.feature.browse.index.createLocationIndex
import com.iwankurnia.gallery.feature.organise.vault.createHiddenVault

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

    /** Called once media access is granted. */
    fun startBackgroundWork() {
        media.refresh()
        locations.start()
        colours.start()
    }
}

class GalleryApplication : Application(), SingletonImageLoader.Factory {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .crossfade(true)
            .build()
}

val Context.container: AppContainer get() = (applicationContext as GalleryApplication).container

@Composable
fun appContainer(): AppContainer = LocalContext.current.container
