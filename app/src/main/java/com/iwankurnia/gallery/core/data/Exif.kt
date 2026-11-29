package com.iwankurnia.gallery.core.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class LatLon(val lat: Double, val lon: Double)

/** Camera details and location from a photo's EXIF. Every field is optional. */
data class ExifDetails(
    val make: String? = null,
    val model: String? = null,
    val fNumber: Double? = null,
    val exposureSeconds: Double? = null,
    val iso: Int? = null,
    val focalLengthMm: Double? = null,
    val exposureBias: Double? = null,
    val location: LatLon? = null,
    val lens: String? = null,
) {
    val camera: String? get() = listOfNotNull(make, model).joinToString(" ").trim().ifEmpty { null }
        ?.let { c -> if (make != null && model != null && model.startsWith(make, ignoreCase = true)) model else c }
}

object ExifReader {
    /** Reads EXIF from a content uri. Asks for the original so GPS isn't redacted (needs ACCESS_MEDIA_LOCATION). */
    suspend fun read(context: Context, uri: Uri): ExifDetails? = withContext(Dispatchers.IO) {
        runCatching {
            val original = runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
            val stream = runCatching { context.contentResolver.openInputStream(original) }.getOrNull()
                ?: context.contentResolver.openInputStream(uri)
            stream?.use { s ->
                val e = ExifInterface(s)
                val ll = e.latLong
                ExifDetails(
                    make = e.getAttribute(ExifInterface.TAG_MAKE)?.trim(),
                    model = e.getAttribute(ExifInterface.TAG_MODEL)?.trim(),
                    fNumber = e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 },
                    exposureSeconds = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 },
                    iso = e.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 },
                    focalLengthMm = e.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 },
                    exposureBias = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, Double.NaN).takeIf { !it.isNaN() },
                    location = ll?.let { LatLon(it[0], it[1]) }?.takeIf { it.lat != 0.0 || it.lon != 0.0 },
                    lens = e.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim(),
                )
            }
        }.getOrNull()
    }
}

/**
 * Turns coordinates into a short place name ("Kota Tua, Jakarta"). Uses Android's Geocoder (no key);
 * results are cached on the phone by ~5 km cell so each place is looked up once. Returns null when
 * offline, when online features are off, or when the phone has no geocoder.
 */
class PlaceNames(private val context: Context, private val settings: SettingsStore) {
    private val file = File(context.filesDir, "placenames-v2.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private var cache: MutableMap<String, String> = runCatching {
        if (file.exists()) json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), file.readText()).toMutableMap()
        else mutableMapOf()
    }.getOrDefault(mutableMapOf())

    private fun key(p: LatLon) = "${(p.lat * 20).roundToInt()}:${(p.lon * 20).roundToInt()}"

    fun cached(p: LatLon): String? = cache[key(p)]?.ifEmpty { null }

    suspend fun name(p: LatLon): String? {
        cache[key(p)]?.let { return it.ifEmpty { null } }
        if (!settings.settings.value.online || !Geocoder.isPresent()) return null
        val address = withContext(Dispatchers.IO) { lookup(p) } ?: return null
        val area = clean(address.subLocality) ?: clean(address.locality)
            ?: clean(address.featureName?.takeIf { f -> f.any { it.isLetter() } && f.none { it.isDigit() } })
        val city = clean(address.subAdminArea) ?: clean(address.adminArea) ?: clean(address.locality)
        val name = compose(area, city).ifEmpty { address.countryName ?: "" }
        mutex.withLock {
            cache[key(p)] = name
            runCatching {
                file.writeText(json.encodeToString(MapSerializer(String.serializer(), String.serializer()), cache))
            }
        }
        return name.ifEmpty { null }
    }

    companion object {
        // Indonesian (and similar) admin words that make names long without saying more:
        // "Kecamatan Taman Sari" -> "Taman Sari", "Kota Jakarta Barat" -> "Jakarta Barat".
        private val PREFIXES = listOf(
            "Daerah Khusus Ibukota ", "Daerah Khusus Jakarta ", "Daerah Istimewa ", "Kota Administrasi ",
            "Kabupaten Administrasi ", "Kecamatan ", "Kelurahan ", "Desa ", "Kabupaten ", "Kota ", "Provinsi ",
        )

        fun clean(part: String?): String? {
            var v = part?.trim() ?: return null
            for (p in PREFIXES) if (v.startsWith(p, ignoreCase = true)) v = v.substring(p.length).trim()
            return v.ifEmpty { null }
        }

        /** "Area, City", dropping the city when it repeats the area. */
        fun compose(area: String?, city: String?): String = when {
            area == null -> city ?: ""
            city == null || city.equals(area, ignoreCase = true) || area.contains(city, ignoreCase = true) -> area
            else -> "$area, $city"
        }
    }

    private suspend fun lookup(p: LatLon): Address? = runCatching {
        val geocoder = Geocoder(context, Locale.getDefault())
        if (Build.VERSION.SDK_INT >= 33) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocation(p.lat, p.lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) { cont.resume(addresses.firstOrNull()) }
                    override fun onError(errorMessage: String?) { cont.resume(null) }
                })
            }
        } else {
            @Suppress("DEPRECATION")
            geocoder.getFromLocation(p.lat, p.lon, 1)?.firstOrNull()
        }
    }.getOrNull()
}
