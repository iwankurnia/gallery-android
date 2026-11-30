package com.iwankurnia.gallery.core.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.iwankurnia.gallery.core.model.Bucket
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn

/**
 * Reads photos and videos from MediaStore and keeps the list fresh while anything on the phone
 * changes (camera, downloads, trash, other apps). Lists are newest first by date taken.
 */
class MediaRepository(private val context: Context) {
    private val resolver: ContentResolver = context.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Every photo and video not in the trash. Null until the first query has run. A failed query
     * publishes nothing (the last good list stays); only a query that worked can show an empty library.
     */
    val media: StateFlow<List<MediaItem>?> =
        changes().mapNotNull { queryMedia(trashed = false) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** Items in the trash, soonest to be deleted first. */
    val trashed: StateFlow<List<MediaItem>?> =
        changes().mapNotNull { queryMedia(trashed = true)?.sortedBy { it.expiresAt } }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * Device folders, biggest first. Kept up to date all the time (not worked out when a page asks),
     * so Collections and Device folders have the list on their first frame instead of drawing an
     * empty row and filling it a moment later.
     */
    val buckets: StateFlow<List<Bucket>> = media.map { list ->
        (list ?: emptyList()).groupBy { it.bucketId }.map { (id, items) ->
            Bucket(id, items.first().bucketName, items.first().relativePath, items.size, items.first())
        }.sortedByDescending { it.count }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun byId(id: Long): MediaItem? = media.value?.firstOrNull { it.id == id }

    /** Forces a re-query, e.g. after permissions change. */
    fun refresh() { resolver.notifyChange(FILES_URI, null) }

    /** Every photo and video id on the phone, trash included; null when the query failed. Blocking. */
    fun allIds(): Set<Long>? {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)")
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(), MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()),
            )
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        return try {
            resolver.query(FILES_URI, arrayOf(MediaStore.Files.FileColumns._ID), args, null)?.use { c ->
                HashSet<Long>(c.count).apply { while (c.moveToNext()) add(c.getLong(0)) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not list media ids", e)
            null
        }
    }

    private fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        resolver.registerContentObserver(FILES_URI, true, observer)
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.conflate()

    /** Null when the query failed (provider error, no cursor), so callers keep what they had. */
    private fun queryMedia(trashed: Boolean): List<MediaItem>? {
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.WIDTH,
            MediaStore.Files.FileColumns.HEIGHT,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.IS_FAVORITE,
            MediaStore.MediaColumns.ORIENTATION,
            MediaStore.MediaColumns.DATE_EXPIRES,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val args = Bundle().apply {
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
                ),
            )
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (trashed) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
        }
        val out = ArrayList<MediaItem>()
        try {
            val cursor = resolver.query(FILES_URI, projection, args, null) ?: return null
            cursor.use { c ->
                val iId = c.getColumnIndexOrThrow(projection[0])
                val iType = c.getColumnIndexOrThrow(projection[1])
                val iMime = c.getColumnIndexOrThrow(projection[2])
                val iName = c.getColumnIndexOrThrow(projection[3])
                val iTaken = c.getColumnIndexOrThrow(projection[4])
                val iAdded = c.getColumnIndexOrThrow(projection[5])
                val iW = c.getColumnIndexOrThrow(projection[6])
                val iH = c.getColumnIndexOrThrow(projection[7])
                val iSize = c.getColumnIndexOrThrow(projection[8])
                val iDur = c.getColumnIndexOrThrow(projection[9])
                val iBucket = c.getColumnIndexOrThrow(projection[10])
                val iBucketName = c.getColumnIndexOrThrow(projection[11])
                val iPath = c.getColumnIndexOrThrow(projection[12])
                val iFav = c.getColumnIndexOrThrow(projection[13])
                val iOri = c.getColumnIndexOrThrow(projection[14])
                val iExp = c.getColumnIndexOrThrow(projection[15])
                val iMod = c.getColumnIndexOrThrow(projection[16])
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val isVideo = c.getInt(iType) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                    val added = c.getLong(iAdded) * 1000
                    // No capture date (screenshots from some apps, downloads, chat images): the file's
                    // modified time is closer to when it was made than the time it reached this phone.
                    val modified = c.getLong(iMod) * 1000
                    val taken = c.getLong(iTaken).takeIf { it > 0 } ?: modified.takeIf { it > 0 && it <= added } ?: added
                    val base = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    out += MediaItem(
                        id = id,
                        uri = ContentUris.withAppendedId(base, id),
                        isVideo = isVideo,
                        mimeType = c.getString(iMime) ?: "",
                        displayName = c.getString(iName) ?: "",
                        dateTaken = taken,
                        dateAdded = added,
                        width = c.getInt(iW),
                        height = c.getInt(iH),
                        sizeBytes = c.getLong(iSize),
                        durationMs = c.getLong(iDur),
                        bucketId = c.getLong(iBucket),
                        bucketName = c.getString(iBucketName) ?: "Other",
                        relativePath = c.getString(iPath) ?: "",
                        isFavorite = c.getInt(iFav) == 1,
                        orientation = c.getInt(iOri),
                        expiresAt = c.getLong(iExp) * 1000,
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Library query failed; keeping the last list", e)
            return null
        }
        out.sortByDescending { it.dateTaken }
        return out
    }

    companion object {
        val FILES_URI: Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        private const val TAG = "MediaRepository"
    }
}
