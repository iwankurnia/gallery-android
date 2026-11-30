package com.iwankurnia.gallery.core.ui

import android.net.Uri
import android.os.CancellationSignal
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job

/**
 * A grid thumbnail from Android's own thumbnail store. MediaStore makes each photo's and video's
 * thumbnail once, keeps it on disk across app starts and remakes it when the file changes, so a
 * cold start reads small cached JPEGs instead of decoding every full photo (or a video frame) again.
 */
data class SystemThumb(val uri: Uri)

/** The largest tile that uses [SystemThumb]: Android keeps thumbnails at about this size. */
const val SYSTEM_THUMB_MAX_PX = 512

class SystemThumbFetcher(private val data: SystemThumb, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val w = options.size.width.pxOrElse { SYSTEM_THUMB_MAX_PX }.coerceIn(1, SYSTEM_THUMB_MAX_PX)
        val h = options.size.height.pxOrElse { w }.coerceIn(1, SYSTEM_THUMB_MAX_PX)
        val signal = CancellationSignal()
        // Coil cancels the request when a tile scrolls away: stop MediaStore's work too.
        currentCoroutineContext().job.invokeOnCompletion { cause -> if (cause != null) signal.cancel() }
        val bitmap = options.context.contentResolver.loadThumbnail(data.uri, android.util.Size(w, h), signal)
        // Not "sampled": each size has its own memory-cache key, so the cached thumbnail is always
        // the one asked for. Marked sampled, Coil compared its size to the tile's and, for any
        // photo that isn't square, judged it too small for a cropped tile and loaded it again.
        return ImageFetchResult(image = bitmap.asImage(), isSampled = false, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<SystemThumb> {
        override fun create(data: SystemThumb, options: Options, imageLoader: ImageLoader): Fetcher = SystemThumbFetcher(data, options)
    }
}
