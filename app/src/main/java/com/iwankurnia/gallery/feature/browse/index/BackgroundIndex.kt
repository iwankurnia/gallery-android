package com.iwankurnia.gallery.feature.browse.index

import android.os.Process
import android.util.Log
import com.iwankurnia.gallery.core.data.MediaRepository
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

/**
 * A per-photo index filled on one low-priority background thread and cached as JSON in filesDir.
 * Each run only reads photos that are new or whose size changed (edited); entries for photos that
 * are gone are dropped. Results are published in batches, not per photo, because every
 * publication re-filters every open list.
 *
 * [E] is the cached entry (always records the file size it was read at), [V] the published value.
 */
internal abstract class BackgroundIndex<E : Any, V : Any>(
    private val threadName: String,
    private val file: File,
    private val media: MediaRepository,
    entrySerializer: KSerializer<E>,
) {
    private val mapSerializer = MapSerializer(Long.serializer(), entrySerializer)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val started = AtomicBoolean(false)
    private val dispatcher = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_LESS_FAVORABLE)
            r.run()
        }, threadName).apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    /** Only touched on the index thread. */
    private val cache = HashMap<Long, E>()
    private val _values = MutableStateFlow<Map<Long, V>>(emptyMap())
    val values: StateFlow<Map<Long, V>> = _values.asStateFlow()

    protected abstract fun sizeOf(entry: E): Long
    protected abstract fun valueOf(entry: E): V?
    /** Reads one item. Must return an entry even when nothing was found (so it is not re-read). */
    protected abstract suspend fun read(item: MediaItem): E
    /** An entry for an item that could not be read at all. */
    protected abstract fun failed(item: MediaItem): E
    protected open fun wanted(item: MediaItem): Boolean = true
    /** Called after the cache loads and before each run; return true when it removed entries. */
    protected open fun invalidate(cache: MutableMap<Long, E>): Boolean = false

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            load()
            if (cache.isNotEmpty()) publish()
            media.media.filterNotNull().debounce(1_500).collectLatest { list -> runOnce(list) }
        }
    }

    private suspend fun runOnce(list: List<MediaItem>) {
        var changed = invalidate(cache)
        val live = HashSet<Long>(list.size * 2)
        list.forEach { live += it.id }
        if (cache.keys.retainAll(live)) changed = true
        val todo = list.filter { item -> wanted(item) && cache[item.id].let { it == null || sizeOf(it) != item.sizeBytes } }
        if (todo.isEmpty()) {
            if (changed) { publish(); save() }
            return
        }
        var sinceLast = 0
        var lastAt = System.currentTimeMillis()
        try {
            for (item in todo) {
                coroutineContext.ensureActive()
                cache[item.id] = runCatching { read(item) }.getOrElse { failed(item) }
                sinceLast++
                val now = System.currentTimeMillis()
                if (sinceLast >= BATCH || now - lastAt > BATCH_MS) {
                    publish(); save()
                    sinceLast = 0
                    lastAt = now
                }
                yield()
            }
        } finally {
            withContext(NonCancellable) { publish(); save() }
        }
    }

    private fun publish() {
        val out = HashMap<Long, V>(cache.size * 2)
        for ((id, e) in cache) valueOf(e)?.let { out[id] = it }
        if (out != _values.value) _values.value = out
    }

    private fun load() {
        runCatching {
            if (file.exists()) cache.putAll(json.decodeFromString(mapSerializer, file.readText()))
        }.onFailure { Log.w(threadName, "Cache unreadable, starting again", it) }
    }

    private fun save() {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(mapSerializer, cache))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { Log.w(threadName, "Could not save cache", it) }
    }

    private companion object {
        const val BATCH = 400
        const val BATCH_MS = 4_000L
    }
}
