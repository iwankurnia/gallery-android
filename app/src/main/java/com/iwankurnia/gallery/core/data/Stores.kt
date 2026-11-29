package com.iwankurnia.gallery.core.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.iwankurnia.gallery.core.model.Album
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class SaveMode { ASK, SAVE, COPY }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Off by default: colours come from the wallpaper like the rest of the phone. */
    val matchPhoto: Boolean = false,
    /** Map tiles and place names. Only coordinates are ever sent. */
    val online: Boolean = true,
    val saveMode: SaveMode = SaveMode.ASK,
    val fingerprint: Boolean = true,
    /** When off, Collections shows no trace of Hidden; long-press the Library title to open it. */
    val showHidden: Boolean = true,
)

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

class SettingsStore(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private object K {
        val theme = stringPreferencesKey("theme")
        val matchPhoto = booleanPreferencesKey("matchPhoto")
        val online = booleanPreferencesKey("online")
        val saveMode = stringPreferencesKey("saveMode")
        val fingerprint = booleanPreferencesKey("fingerprint")
        val showHidden = booleanPreferencesKey("showHidden")
    }

    val settings: StateFlow<Settings> = context.settingsDataStore.data.map { p ->
        Settings(
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            matchPhoto = p[K.matchPhoto] ?: false,
            online = p[K.online] ?: true,
            saveMode = p[K.saveMode]?.let { runCatching { SaveMode.valueOf(it) }.getOrNull() } ?: SaveMode.ASK,
            fingerprint = p[K.fingerprint] ?: true,
            showHidden = p[K.showHidden] ?: true,
        )
    }.stateIn(scope, SharingStarted.Eagerly, Settings())

    fun update(change: (Settings) -> Settings) {
        scope.launch {
            context.settingsDataStore.edit { p ->
                val s = change(settings.value)
                p[K.theme] = s.theme.name
                p[K.matchPhoto] = s.matchPhoto
                p[K.online] = s.online
                p[K.saveMode] = s.saveMode.name
                p[K.fingerprint] = s.fingerprint
                p[K.showHidden] = s.showHidden
            }
        }
    }
}

/**
 * The user's albums, stored as albums.json in the app's private files. Survives app updates; lost
 * on uninstall (the manifest sets hasFragileUserData so Android offers to keep it).
 */
class AlbumStore internal constructor(private val file: File, private val scope: CoroutineScope) {
    constructor(context: Context) : this(File(context.filesDir, "albums.json"), CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val mutex = Mutex()
    private val _albums = MutableStateFlow(load())
    val albums: StateFlow<List<Album>> = _albums.asStateFlow()

    private fun load(): List<Album> = runCatching {
        if (file.exists()) json.decodeFromString(ListSerializer(Album.serializer()), file.readText()) else emptyList()
    }.getOrDefault(emptyList())

    /**
     * Writes the list as it is when the write runs, not when it was asked for: writes can start in
     * any order on the IO pool, and each one taking the newest list means the last to run is right.
     */
    private fun save() {
        scope.launch {
            mutex.withLock {
                runCatching {
                    val tmp = File(file.absoluteFile.parentFile, "albums.json.tmp")
                    tmp.writeText(json.encodeToString(ListSerializer(Album.serializer()), _albums.value))
                    tmp.renameTo(file)
                }
            }
        }
    }

    /** update{} may run [block] more than once; the write is launched once, after it has settled. */
    private fun change(block: (List<Album>) -> List<Album>) {
        _albums.update(block)
        save()
    }

    fun byId(id: String): Album? = _albums.value.firstOrNull { it.id == id }

    fun create(name: String, itemIds: List<Long> = emptyList()): Album {
        val album = Album(UUID.randomUUID().toString(), name.trim().ifEmpty { "New album" }, System.currentTimeMillis(), itemIds.distinct())
        change { it + album }
        return album
    }

    fun rename(id: String, name: String) = change { l -> l.map { if (it.id == id) it.copy(name = name.trim().ifEmpty { it.name }) else it } }
    fun delete(id: String) = change { l -> l.filterNot { it.id == id } }
    fun setCover(id: String, mediaId: Long) = change { l -> l.map { if (it.id == id) it.copy(coverId = mediaId) else it } }
    fun add(id: String, mediaIds: Collection<Long>) = change { l ->
        l.map { if (it.id == id) it.copy(itemIds = (it.itemIds + mediaIds).distinct()) else it }
    }
    fun remove(id: String, mediaIds: Collection<Long>) = change { l ->
        l.map { if (it.id == id) it.copy(itemIds = it.itemIds - mediaIds.toSet()) else it }
    }

    /** Drop ids that no longer exist (deleted, hidden, moved) so album counts stay honest. */
    fun prune(existing: Set<Long>) {
        val current = _albums.value
        if (current.any { a -> a.itemIds.any { it !in existing } }) {
            change { l -> l.map { a -> a.copy(itemIds = a.itemIds.filter { it in existing }) } }
        }
    }
}
