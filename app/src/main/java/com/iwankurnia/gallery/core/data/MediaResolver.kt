package com.iwankurnia.gallery.core.data

import com.iwankurnia.gallery.core.model.Album
import com.iwankurnia.gallery.core.model.ColourFilter
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.model.MediaTypeFilter
import com.iwankurnia.gallery.core.model.SearchQuery
import com.iwankurnia.gallery.core.model.SortBy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.Calendar
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Turns a [MediaSource] into the list of items it shows, kept live. Pure filtering is in [MediaFilters]. */
class MediaResolver(
    private val repo: MediaRepository,
    private val albums: AlbumStore,
    private val locations: LocationIndex,
    private val colours: ColourIndex,
) {
    fun observe(source: MediaSource): Flow<List<MediaItem>?> =
        combine(repo.media, albums.albums, locations.locations, colours.colours) { media, albumList, locs, cols ->
            media?.let { MediaFilters.apply(it, source, albumList, locs, cols) }
        }
}

object MediaFilters {
    fun apply(
        media: List<MediaItem>,
        source: MediaSource,
        albums: List<Album>,
        locations: Map<Long, LatLon>,
        colours: Map<Long, ColourFilter>,
    ): List<MediaItem> = when (source) {
        MediaSource.All -> media
        is MediaSource.InBucket -> media.filter { it.bucketId == source.bucketId }
        is MediaSource.InAlbum -> {
            val ids = albums.firstOrNull { it.id == source.albumId }?.itemIds?.toHashSet() ?: emptySet()
            media.filter { it.id in ids }
        }
        MediaSource.Favourites -> media.filter { it.isFavorite }
        MediaSource.Videos -> media.filter { it.isVideo }
        MediaSource.Screenshots -> media.filter { it.isScreenshot }
        is MediaSource.Search -> search(media, source.query, colours)
        is MediaSource.Place -> media.filter { m ->
            locations[m.id]?.let { distanceKm(it.lat, it.lon, source.lat, source.lon) <= source.radiusKm } == true
        }
        is MediaSource.Ids -> {
            val order = source.ids.withIndex().associate { it.value to it.index }
            media.filter { it.id in order }.sortedBy { order[it.id] }
        }
    }

    fun search(media: List<MediaItem>, q: SearchQuery, colours: Map<Long, ColourFilter>): List<MediaItem> {
        val cal = Calendar.getInstance()
        val words = q.text.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return media.filter { m ->
            if (q.year != null || q.month != null) {
                cal.timeInMillis = m.dateTaken
                if (q.year != null && cal.get(Calendar.YEAR) != q.year) return@filter false
                if (q.month != null && cal.get(Calendar.MONTH) + 1 != q.month) return@filter false
            }
            when (q.type) {
                MediaTypeFilter.PHOTOS -> if (m.isVideo) return@filter false
                MediaTypeFilter.VIDEOS -> if (!m.isVideo) return@filter false
                MediaTypeFilter.SCREENSHOTS -> if (!m.isScreenshot) return@filter false
                MediaTypeFilter.GIFS -> if (!m.isGif) return@filter false
                MediaTypeFilter.RAW -> if (!m.isRaw) return@filter false
                null -> Unit
            }
            if (q.colour != null && colours[m.id] != q.colour) return@filter false
            if (q.bucketName != null && !m.bucketName.equals(q.bucketName, ignoreCase = true)) return@filter false
            if (q.minSizeBytes != null && m.sizeBytes < q.minSizeBytes) return@filter false
            if (words.isNotEmpty()) {
                val hay = "${m.displayName} ${m.bucketName} ${m.relativePath}".lowercase()
                if (!words.all { hay.contains(it) }) return@filter false
            }
            true
        }
    }

    fun sort(media: List<MediaItem>, by: SortBy, descending: Boolean): List<MediaItem> {
        val sorted = when (by) {
            SortBy.DATE_TAKEN -> media.sortedBy { it.dateTaken }
            SortBy.DATE_ADDED -> media.sortedBy { it.dateAdded }
            SortBy.NAME -> media.sortedBy { it.displayName.lowercase() }
            SortBy.SIZE -> media.sortedBy { it.sizeBytes }
        }
        return if (descending) sorted.reversed() else sorted
    }

    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }
}
