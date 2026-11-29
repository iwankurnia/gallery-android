package com.iwankurnia.gallery.core.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.InputStream

/**
 * Opens a photo or video with its location intact. Android strips GPS from what apps read unless
 * they ask for the original ([MediaStore.setRequireOriginal]), which needs ACCESS_MEDIA_LOCATION;
 * without that permission the original can't be opened and the redacted copy is the best there is.
 * Use it whenever the bytes are kept or copied (hide, copy to folder, the editor's kept original).
 */
fun openOriginalStream(resolver: ContentResolver, uri: Uri): InputStream? {
    val original = runCatching { MediaStore.setRequireOriginal(uri) }.getOrNull()
    return original?.let { runCatching { resolver.openInputStream(it) }.getOrNull() }
        ?: resolver.openInputStream(uri)
}

/**
 * The editor keeps the untouched original of a photo that "Save" replaced in filesDir/originals/<id>,
 * with <id>.json (the edit) beside it. They are plain, unencrypted files, so they must go when the
 * photo goes: hidden (it lives encrypted in the vault now) or deleted for good. All blocking: call
 * off the main thread.
 */
object EditOriginals {
    fun dir(context: Context) = File(context.filesDir, "originals")

    /** Removes what is kept for these MediaStore ids (original, edit, and any half-written temp file). */
    fun discard(context: Context, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val wanted = ids.toSet()
        dir(context).listFiles()?.forEach { f -> if (idOf(f.name) in wanted) f.delete() }
    }

    /** Removes what is kept for every id not in [keep] (the photo is gone from the phone). */
    fun prune(context: Context, keep: Set<Long>) {
        val files = dir(context).listFiles() ?: return
        val stale = staleNames(files.map { it.name }, keep).toSet()
        files.forEach { if (it.name in stale) it.delete() }
    }

    /** The MediaStore id a kept file belongs to: "123", "123.json", "123.tmp", "123.json.tmp". */
    fun idOf(name: String): Long? = name.substringBefore('.').toLongOrNull()

    /** File names whose id is not in [keep]; names that aren't ours are left alone. */
    fun staleNames(names: List<String>, keep: Set<Long>): List<String> =
        names.filter { n -> idOf(n)?.let { it !in keep } ?: false }
}

/**
 * Publishes a file written with IS_PENDING = 1 and pins its capture date. Clearing IS_PENDING makes
 * Android scan the file, and for EXIF without a timezone the scanner guesses one from the file's
 * modified time ("now" for a file just written), shifting the date by hours, or falls back to "now"
 * when there's no EXIF date at all. Setting DATE_TAKEN again after that scan keeps the original.
 */
fun publishPending(resolver: android.content.ContentResolver, uri: android.net.Uri, dateTaken: Long) {
    resolver.update(uri, android.content.ContentValues().apply {
        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
        if (dateTaken > 0) put(android.provider.MediaStore.MediaColumns.DATE_TAKEN, dateTaken)
    }, null, null)
    if (dateTaken > 0) {
        runCatching {
            resolver.update(uri, android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DATE_TAKEN, dateTaken)
            }, null, null)
        }
    }
}
