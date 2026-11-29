package com.iwankurnia.gallery.core.model

import android.net.Uri
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One photo or video from MediaStore. Times are epoch milliseconds. */
data class MediaItem(
    val id: Long,
    val uri: Uri,
    val isVideo: Boolean,
    val mimeType: String,
    val displayName: String,
    /** DATE_TAKEN when the camera wrote it, else DATE_ADDED. */
    val dateTaken: Long,
    val dateAdded: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val durationMs: Long,
    val bucketId: Long,
    val bucketName: String,
    val relativePath: String,
    val isFavorite: Boolean,
    val orientation: Int,
    /** Only set for items in the trash: when Android deletes it for good (epoch ms). */
    val expiresAt: Long = 0L,
) {
    val isScreenshot: Boolean get() = relativePath.contains("Screenshots", ignoreCase = true)
    val isGif: Boolean get() = mimeType == "image/gif"
    val isRaw: Boolean get() = mimeType.contains("dng") || mimeType.contains("raw")
}

/** A device folder (MediaStore bucket). */
data class Bucket(
    val id: Long,
    val name: String,
    val relativePath: String,
    val count: Int,
    val cover: MediaItem,
)

/** An album the user made. Lives only in this app (albums.json); the photos stay where they are. */
@Serializable
data class Album(
    val id: String,
    val name: String,
    val createdAt: Long,
    val itemIds: List<Long> = emptyList(),
    val coverId: Long? = null,
)

/** Sort options for the All view. */
enum class SortBy { DATE_TAKEN, DATE_ADDED, NAME, SIZE }

/**
 * What a list, viewer, slideshow or selection screen shows. Encoded into navigation routes as JSON,
 * so every screen can be reached with its own list and back always returns to where you came from.
 */
@Serializable
sealed interface MediaSource {
    @Serializable data object All : MediaSource
    @Serializable data class InBucket(val bucketId: Long, val name: String) : MediaSource
    @Serializable data class InAlbum(val albumId: String) : MediaSource
    @Serializable data object Favourites : MediaSource
    @Serializable data object Videos : MediaSource
    @Serializable data object Screenshots : MediaSource
    @Serializable data class Search(val query: SearchQuery) : MediaSource
    @Serializable data class Place(val name: String, val lat: Double, val lon: Double, val radiusKm: Double = 25.0) : MediaSource
    @Serializable data class Ids(val ids: List<Long>, val title: String) : MediaSource

    fun encode(): String = routeJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String): MediaSource = routeJson.decodeFromString(serializer(), text)
    }
}

/** Everything Search can filter on. All filters are metadata or colours read on the phone; nothing is recognised. */
@Serializable
data class SearchQuery(
    val text: String = "",
    val year: Int? = null,
    val month: Int? = null,
    val type: MediaTypeFilter? = null,
    val colour: ColourFilter? = null,
    val bucketName: String? = null,
    val camera: String? = null,
    val minSizeBytes: Long? = null,
)

@Serializable enum class MediaTypeFilter { PHOTOS, VIDEOS, SCREENSHOTS, GIFS, RAW }

@Serializable enum class ColourFilter { RED, ORANGE, YELLOW, GREEN, BLUE, PURPLE, MONO }

val routeJson: Json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
