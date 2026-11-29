package com.iwankurnia.gallery.feature.editor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.iwankurnia.gallery.core.data.EditOriginals
import com.iwankurnia.gallery.core.data.openOriginalStream
import com.iwankurnia.gallery.core.model.MediaItem
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The editor's private files: `filesDir/originals/<id>` is the untouched original of a photo that
 * "Save" replaced, and `<id>.json` beside it is the edit that produced the saved photo, so the
 * editor reopens non-destructively and "Revert to original" can put the original back.
 */
class EditStore(context: Context) {
    // Shared with core (EditOriginals) so hiding, deleting for good and the start-up prune can clear it.
    private val dir = EditOriginals.dir(context).apply { mkdirs() }

    fun originalFile(id: Long) = File(dir, id.toString())
    private fun stateFile(id: Long) = File(dir, "$id.json")

    fun hasOriginal(id: Long): Boolean = originalFile(id).let { it.exists() && it.length() > 0 }

    fun loadState(id: Long): EditState? =
        stateFile(id).takeIf { it.exists() }?.let { runCatching { EditState.decode(it.readText()) }.getOrNull() }

    fun saveState(id: Long, state: EditState) {
        val tmp = File(dir, "$id.json.tmp")
        tmp.writeText(state.encode())
        tmp.renameTo(stateFile(id))
    }

    /** Copies the photo's current bytes in as the kept original, unless one is already kept. */
    fun keepOriginal(context: Context, item: MediaItem): Boolean {
        if (hasOriginal(item.id)) return true
        val tmp = File(dir, "${item.id}.tmp")
        val ok = runCatching {
            openOriginalStream(context.contentResolver, item.uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } != null
        }.getOrDefault(false)
        return ok && tmp.length() > 0 && tmp.renameTo(originalFile(item.id))
    }

    fun discard(id: Long) {
        originalFile(id).delete()
        stateFile(id).delete()
    }
}

/** Decoding, encoding, EXIF and MediaStore writes for the editor. All blocking: call on Dispatchers.IO. */
object EditSaver {
    /** Bigger photos are decoded smaller so a save never runs the phone out of memory. */
    private const val MAX_FULL_PIXELS = 50_000_000L
    const val JPEG_QUALITY = 95

    /**
     * Decodes the photo upright (ImageDecoder applies the EXIF orientation), from the kept
     * original when there is one. [maxSide] limits the longer side (preview); null = full size.
     */
    fun decode(context: Context, item: MediaItem, kept: File?, maxSide: Int?): Bitmap {
        val source = if (kept != null) ImageDecoder.createSource(kept) else ImageDecoder.createSource(context.contentResolver, item.uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            val target = targetSize(info.size, maxSide)
            if (target != info.size) decoder.setTargetSize(target.width, target.height)
        }
    }

    private fun targetSize(size: Size, maxSide: Int?): Size {
        val w = size.width
        val h = size.height
        var scale = 1.0
        if (maxSide != null && max(w, h) > maxSide) scale = maxSide.toDouble() / max(w, h)
        val pixels = w.toLong() * h
        if (maxSide == null && pixels > MAX_FULL_PIXELS) scale = sqrt(MAX_FULL_PIXELS.toDouble() / pixels)
        return if (scale >= 1.0) size else Size(max(1, (w * scale).roundToInt()), max(1, (h * scale).roundToInt()))
    }

    /** The format "Save" can write back into the same file, or null when only a JPEG copy is possible. */
    fun replaceFormat(mime: String): Bitmap.CompressFormat? = when (mime.lowercase()) {
        "image/jpeg", "image/jpg" -> Bitmap.CompressFormat.JPEG
        "image/png" -> Bitmap.CompressFormat.PNG
        "image/webp" -> Bitmap.CompressFormat.WEBP_LOSSY
        else -> null
    }

    fun encodeToTemp(context: Context, bitmap: Bitmap, format: Bitmap.CompressFormat): File {
        val ext = when (format) {
            Bitmap.CompressFormat.PNG -> "png"
            Bitmap.CompressFormat.JPEG -> "jpg"
            else -> "webp"
        }
        val file = File.createTempFile("edit-", ".$ext", context.cacheDir)
        // A failed encode leaves an empty or partial file; never let that reach writeInto (it would
        // truncate the photo). Throwing is enough: every caller reports the failure.
        val encoded = try {
            file.outputStream().buffered().use { bitmap.compress(format, JPEG_QUALITY, it) }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        if (!encoded || file.length() == 0L) {
            file.delete()
            throw IOException("The edited photo could not be encoded")
        }
        return file
    }

    private val EXIF_TAGS = listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_EXPOSURE_PROGRAM,
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
    )

    /**
     * Copies dates, camera and GPS from the original into [target]; orientation is reset to
     * normal because the pixels are already upright. Best effort: a photo without EXIF is fine.
     */
    fun copyExif(open: () -> InputStream?, target: File, dateTaken: Long) {
        runCatching {
            val from = open()?.use { ExifInterface(it) } ?: return
            val to = ExifInterface(target)
            for (tag in EXIF_TAGS) from.getAttribute(tag)?.let { to.setAttribute(tag, it) }
            // Without a timezone in EXIF, Android's media scanner guesses one from the file's
            // modified time, which for a freshly written file is "now" and shifts the date by hours.
            // Write the offset the original was shown with, so the copy keeps the same date taken.
            if (to.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null && to.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL) == null) {
                val offset = exifOffset(java.util.TimeZone.getDefault().getOffset(dateTaken))
                to.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
                to.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, offset)
                to.setAttribute(ExifInterface.TAG_OFFSET_TIME, offset)
            }
            to.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            to.setAttribute(ExifInterface.TAG_SOFTWARE, "Gallery editor")
            to.saveAttributes()
        }
    }

    /** "+07:00" style EXIF offset from milliseconds east of UTC. */
    internal fun exifOffset(offsetMs: Int): String {
        val minutes = offsetMs / 60_000
        val sign = if (minutes < 0) "-" else "+"
        val abs = kotlin.math.abs(minutes)
        return "%s%02d:%02d".format(sign, abs / 60, abs % 60)
    }

    private fun copyName(displayName: String, ext: String): String {
        val base = displayName.substringBeforeLast('.', displayName).ifEmpty { "Photo" }
        return "${base}_edited.$ext"
    }

    /**
     * Inserts [file] as a new MediaStore item next to [item] (same folder, same date taken). Falls
     * back to Pictures/ or Movies/ when Android does not allow that folder for this media type.
     */
    fun insertNextTo(context: Context, item: MediaItem, file: File, mime: String, displayName: String, dateTaken: Long, video: Boolean): Uri? {
        val resolver = context.contentResolver
        val collection = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val fallbackPath = if (video) "Movies/" else "Pictures/"
        fun values(path: String) = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            put(MediaStore.MediaColumns.DATE_TAKEN, dateTaken)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(collection, values(item.relativePath.ifEmpty { fallbackPath })) }.getOrNull()
            ?: runCatching { resolver.insert(collection, values(fallbackPath)) }.getOrNull()
            ?: return null
        return try {
            resolver.openOutputStream(uri, "w")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: error("No output stream")
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                put(MediaStore.MediaColumns.DATE_TAKEN, dateTaken)
            }, null, null)
            uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /** "Save as copy": a JPEG next to the original with its date taken and EXIF. */
    fun saveAsCopy(context: Context, item: MediaItem, bitmap: Bitmap, exifFrom: () -> InputStream?): Uri? {
        val file = encodeToTemp(context, bitmap, Bitmap.CompressFormat.JPEG)
        try {
            copyExif(exifFrom, file, item.dateTaken)
            return insertNextTo(context, item, file, "image/jpeg", copyName(item.displayName, "jpg"), item.dateTaken, video = false)
        } finally {
            file.delete()
        }
    }

    /**
     * "Save": overwrites the photo in place. The caller has already kept the original and got
     * write consent through MediaRequester.write.
     */
    fun overwrite(context: Context, item: MediaItem, bitmap: Bitmap, format: Bitmap.CompressFormat, exifFrom: () -> InputStream?): Boolean {
        val file = encodeToTemp(context, bitmap, format)
        try {
            copyExif(exifFrom, file, item.dateTaken)
            return writeInto(context, item.uri, file)
        } finally {
            file.delete()
        }
    }

    /** Writes [file]'s bytes over [uri] (truncating). */
    fun writeInto(context: Context, uri: Uri, file: File): Boolean = runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
    }.getOrDefault(false)

    /** Saves a video frame as a JPEG next to the video. */
    fun saveFrame(context: Context, video: MediaItem, frame: Bitmap, positionMs: Long): Uri? {
        val file = encodeToTemp(context, frame, Bitmap.CompressFormat.JPEG)
        try {
            val name = video.displayName.substringBeforeLast('.', video.displayName).ifEmpty { "Video" } + "_frame.jpg"
            return insertNextTo(context, video, file, "image/jpeg", name, video.dateTaken + positionMs, video = false)
        } finally {
            file.delete()
        }
    }
}
