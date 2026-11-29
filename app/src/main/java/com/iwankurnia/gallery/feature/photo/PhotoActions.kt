package com.iwankurnia.gallery.feature.photo

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.iwankurnia.gallery.core.data.openOriginalStream
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/** Things the viewer does with one photo: system intents and MediaStore writes. */
internal object PhotoActions {

    fun share(context: Context, item: MediaItem) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType.ifEmpty { if (item.isVideo) "video/*" else "image/*" }
            putExtra(Intent.EXTRA_STREAM, item.uri)
            clipData = ClipData.newRawUri(item.displayName, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        start(context, Intent.createChooser(send, null))
    }

    fun setAsWallpaper(context: Context, item: MediaItem) {
        val attach = Intent(Intent.ACTION_ATTACH_DATA).apply {
            setDataAndType(item.uri, item.mimeType.ifEmpty { "image/*" })
            putExtra("mimeType", item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        start(context, Intent.createChooser(attach, "Set as"))
    }

    /** Opens the phone's maps app at the spot. Returns false when there is none. */
    fun openInMaps(context: Context, lat: Double, lon: Double): Boolean {
        val ll = String.format(Locale.US, "%.6f,%.6f", lat, lon)
        return start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:$ll?q=$ll")))
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    /**
     * Copies the file into another folder (a MediaStore bucket's RELATIVE_PATH), keeping its date
     * taken. Android names it "name (1).jpg" when the name is taken. Returns false on failure.
     */
    suspend fun copyToFolder(context: Context, item: MediaItem, relativePath: String): Boolean = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collection = if (item.isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (relativePath.endsWith("/")) relativePath else "$relativePath/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (item.dateTaken > 0) put(MediaStore.MediaColumns.DATE_TAKEN, item.dateTaken)
        }
        val target = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return@withContext false
        runCatching {
            // The original, so the copy keeps its location (Android strips GPS from a plain read).
            openOriginalStream(resolver, item.uri).use { input ->
                resolver.openOutputStream(target).use { output ->
                    requireNotNull(input).copyTo(requireNotNull(output))
                }
            }
            resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        }.getOrElse {
            runCatching { resolver.delete(target, null, null) }
            false
        }
    }

    /** Renames the file. Call only after MediaRequester.write allowed it. */
    suspend fun rename(context: Context, item: MediaItem, newName: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
            context.contentResolver.update(item.uri, values, null, null) > 0
        }.getOrDefault(false)
    }

    /** Only these formats can have their EXIF rewritten in place. */
    fun canRemoveLocation(item: MediaItem): Boolean =
        !item.isVideo && item.mimeType.lowercase(Locale.US) in setOf("image/jpeg", "image/jpg", "image/png", "image/webp")

    /** Strips the GPS tags from the file. Call only after MediaRequester.write allowed it. */
    suspend fun removeLocation(context: Context, item: MediaItem): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openFileDescriptor(item.uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                listOf(
                    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                    ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                    ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
                    ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
                    ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
                    ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
                    ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
                ).forEach { exif.setAttribute(it, null) }
                exif.saveAttributes()
                true
            } ?: false
        }.getOrDefault(false)
    }
}

/** Captions typed in the info sheet. Kept on the phone only, in files/photo/captions.json. */
internal class CaptionStore private constructor(context: Context) {
    private val file = File(File(context.filesDir, "photo"), "captions.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(Long.serializer(), String.serializer())
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _captions = MutableStateFlow(load())
    val captions: StateFlow<Map<Long, String>> = _captions.asStateFlow()

    private fun load(): Map<Long, String> = runCatching {
        if (file.exists()) json.decodeFromString(serializer, file.readText()) else emptyMap()
    }.getOrDefault(emptyMap())

    fun get(id: Long): String = _captions.value[id].orEmpty()

    fun set(id: Long, text: String) {
        val clean = text.trimEnd()
        _captions.update { if (clean.isEmpty()) it - id else it + (id to clean) }
        scope.launch {
            mutex.withLock {
                runCatching {
                    file.parentFile?.mkdirs()
                    val tmp = File(file.parentFile, "captions.json.tmp")
                    tmp.writeText(json.encodeToString(serializer, _captions.value))
                    tmp.renameTo(file)
                }
            }
        }
    }

    companion object {
        @Volatile private var instance: CaptionStore? = null
        fun get(context: Context): CaptionStore =
            instance ?: synchronized(this) { instance ?: CaptionStore(context.applicationContext).also { instance = it } }
    }
}
