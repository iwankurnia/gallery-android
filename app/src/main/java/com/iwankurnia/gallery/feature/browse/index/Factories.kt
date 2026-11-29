package com.iwankurnia.gallery.feature.browse.index

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.palette.graphics.Palette
import com.iwankurnia.gallery.core.data.ColourIndex
import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.data.LocationIndex
import com.iwankurnia.gallery.core.data.MediaRepository
import com.iwankurnia.gallery.core.data.SettingsStore
import com.iwankurnia.gallery.core.model.ColourFilter
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.io.File

/*
 * The real indexes, handed to AppContainer. Both run on their own low-priority thread, cache to
 * JSON in filesDir and only read new or changed photos on each run. AppContainer.startBackgroundWork
 * calls start() (idempotent) once media access is granted.
 */

fun createLocationIndex(context: Context, media: MediaRepository, @Suppress("UNUSED_PARAMETER") settings: SettingsStore): LocationIndex =
    ExifLocationIndex(context.applicationContext, media)

fun createColourIndex(context: Context, media: MediaRepository): ColourIndex =
    PaletteColourIndex(context.applicationContext, media)

/** One cached location read: the file size it was read at, and the GPS position if any. */
@Serializable
internal data class LocationEntry(val s: Long, val lat: Double? = null, val lon: Double? = null)

/** One cached colour read: the file size it was read at, and the colour bucket if it could be read. */
@Serializable
internal data class ColourEntry(val s: Long, val c: ColourFilter? = null)

/**
 * GPS from each photo's EXIF (local only; reading needs no network). Uses the original file so
 * the location isn't redacted, which needs ACCESS_MEDIA_LOCATION; if that permission arrives
 * later, photos read without it are read again.
 */
internal class ExifLocationIndex(private val context: Context, media: MediaRepository) :
    BackgroundIndex<LocationEntry, LatLon>("gallery-location-index", File(context.filesDir, "index-locations.json"), media, LocationEntry.serializer()),
    LocationIndex {

    private val metaFile = File(context.filesDir, "index-locations.meta")

    override val locations: StateFlow<Map<Long, LatLon>> get() = values

    private fun hasOriginalAccess() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun sizeOf(entry: LocationEntry) = entry.s
    override fun valueOf(entry: LocationEntry): LatLon? =
        if (entry.lat != null && entry.lon != null) LatLon(entry.lat, entry.lon) else null

    override fun wanted(item: MediaItem) = !item.isVideo
    override fun failed(item: MediaItem) = LocationEntry(item.sizeBytes)

    override fun invalidate(cache: MutableMap<Long, LocationEntry>): Boolean {
        val now = hasOriginalAccess()
        val before = runCatching { metaFile.readText().trim() == "1" }.getOrDefault(false)
        if (now != before) runCatching { metaFile.writeText(if (now) "1" else "0") }
        if (now && !before) return cache.values.removeAll { it.lat == null }
        return false
    }

    override suspend fun read(item: MediaItem): LocationEntry {
        val resolver = context.contentResolver
        val pfd = (if (hasOriginalAccess()) runCatching { resolver.openFileDescriptor(MediaStore.setRequireOriginal(item.uri), "r") }.getOrNull() else null)
            ?: resolver.openFileDescriptor(item.uri, "r")
            ?: return failed(item)
        val ll = pfd.use { ExifInterface(it.fileDescriptor).latLong }
        val valid = ll != null && ll.size == 2 && !(ll[0] == 0.0 && ll[1] == 0.0) &&
            ll[0] in -90.0..90.0 && ll[1] in -180.0..180.0 && !ll[0].isNaN() && !ll[1].isNaN()
        return if (valid) LocationEntry(item.sizeBytes, ll[0], ll[1]) else LocationEntry(item.sizeBytes)
    }
}

/**
 * Main colour of each photo or video: a ~64 px system thumbnail, then a quick saturation check
 * (mostly grey = black and white) and Palette's dominant swatch bucketed into seven colours.
 */
internal class PaletteColourIndex(private val context: Context, media: MediaRepository) :
    BackgroundIndex<ColourEntry, ColourFilter>("gallery-colour-index", File(context.filesDir, "index-colours.json"), media, ColourEntry.serializer()),
    ColourIndex {

    override val colours: StateFlow<Map<Long, ColourFilter>> get() = values

    override fun sizeOf(entry: ColourEntry) = entry.s
    override fun valueOf(entry: ColourEntry): ColourFilter? = entry.c
    override fun failed(item: MediaItem) = ColourEntry(item.sizeBytes)

    override suspend fun read(item: MediaItem): ColourEntry {
        val raw = context.contentResolver.loadThumbnail(item.uri, Size(64, 64), null)
        val bmp = if (raw.config == Bitmap.Config.HARDWARE) raw.copy(Bitmap.Config.ARGB_8888, false).also { raw.recycle() } else raw
        try {
            val pixels = IntArray(bmp.width * bmp.height)
            bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            if (meanSaturation(pixels) < MONO_MEAN_SATURATION) return ColourEntry(item.sizeBytes, ColourFilter.MONO)
            val swatch = Palette.from(bmp).maximumColorCount(12).generate().dominantSwatch
                ?: return ColourEntry(item.sizeBytes, ColourFilter.MONO)
            val hsl = swatch.hsl
            return ColourEntry(item.sizeBytes, bucketColour(hsl[0], hsl[1], hsl[2]))
        } finally {
            bmp.recycle()
        }
    }
}
