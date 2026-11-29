package com.iwankurnia.gallery.feature.browse.index

import android.content.Context
import android.util.Log
import com.iwankurnia.gallery.container
import com.iwankurnia.gallery.core.data.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Place names for browse screens: the core PlaceNames (Android Geocoder, cached) first, and when
 * that finds nothing, OpenStreetMap Nominatim (keyless; at most one request per second; a real
 * User-Agent; only the coordinates are sent; only while Settings > Maps and place names is on).
 * Nominatim answers are cached on the phone by the same ~5 km cell.
 */
internal class PlaceLookup private constructor(private val context: Context) {
    private val app = context.container
    private val file = File(context.filesDir, "placenames-osm-v2.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val fileLock = Mutex()
    private val netLock = Mutex()
    private var lastRequestAt = 0L
    private val cache: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap(
        runCatching {
            if (file.exists()) json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), file.readText()) else emptyMap()
        }.getOrDefault(emptyMap()),
    )

    private fun key(p: LatLon) = "${(p.lat * 20).roundToInt()}:${(p.lon * 20).roundToInt()}"

    /** A name already known on the phone, without any lookup. */
    fun cached(p: LatLon): String? = app.places.cached(p) ?: cache[key(p)]?.ifEmpty { null }

    suspend fun name(p: LatLon): String? {
        cached(p)?.let { return it }
        if (cache.containsKey(key(p))) return null // Nominatim already said there is nothing here.
        if (!app.settings.settings.value.online) return null
        app.places.name(p)?.let { return it }
        if (!app.settings.settings.value.online) return null
        return nominatim(p)
    }

    private suspend fun nominatim(p: LatLon): String? = netLock.withLock {
        cache[key(p)]?.let { return@withLock it.ifEmpty { null } }
        val wait = lastRequestAt + MIN_INTERVAL_MS - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        lastRequestAt = System.currentTimeMillis()
        val body = withContext(Dispatchers.IO) { fetch(p) } ?: return@withLock null // network trouble: try again later
        val name = parseNominatimName(body) ?: ""
        cache[key(p)] = name
        fileLock.withLock {
            withContext(Dispatchers.IO) {
                runCatching { file.writeText(json.encodeToString(MapSerializer(String.serializer(), String.serializer()), cache.toMap())) }
            }
        }
        name.ifEmpty { null }
    }

    private fun fetch(p: LatLon): String? = runCatching {
        val lang = Locale.getDefault().toLanguageTag()
        val url = URL(String.format(Locale.ROOT, "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=14&addressdetails=1&lat=%.5f&lon=%.5f&accept-language=%s", p.lat, p.lon, lang))
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != 200) null else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.onFailure { Log.d("PlaceLookup", "Nominatim lookup failed: ${it.message}") }.getOrNull()

    companion object {
        const val USER_AGENT = "Gallery/1.0 (com.iwankurnia.gallery)"
        private const val MIN_INTERVAL_MS = 1_100L
        @Volatile private var instance: PlaceLookup? = null

        fun get(context: Context): PlaceLookup =
            instance ?: synchronized(this) { instance ?: PlaceLookup(context.applicationContext).also { instance = it } }
    }
}

/** "Kota Tua, Jakarta" from a Nominatim jsonv2 reverse answer; null when it has no usable address. */
fun parseNominatimName(body: String): String? = runCatching {
    val root = Json.parseToJsonElement(body).jsonObject
    if (root.containsKey("error")) return null
    val address = root["address"] as? JsonObject ?: return null
    fun field(vararg keys: String): String? = keys.firstNotNullOfOrNull { k -> address[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }
    val local = com.iwankurnia.gallery.core.data.PlaceNames.clean(field("suburb", "neighbourhood", "quarter", "village", "hamlet"))
    val town = com.iwankurnia.gallery.core.data.PlaceNames.clean(field("city", "town", "municipality", "county", "state_district", "state"))
    com.iwankurnia.gallery.core.data.PlaceNames.compose(local, town).ifEmpty { field("country") ?: "" }.ifEmpty { null }
}.getOrNull()
