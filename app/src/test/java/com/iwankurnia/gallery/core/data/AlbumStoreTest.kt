package com.iwankurnia.gallery.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.coroutines.CoroutineContext

class AlbumStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Holds every launched write, then runs them newest first: the worst order the IO pool could pick. */
    private class NewestFirst : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        val pending get() = queue.size
        fun runAll() { while (queue.isNotEmpty()) queue.removeLast().run() }
    }

    @Test fun `writes that run out of order still leave the newest albums on disk`() {
        val file = File(tmp.root, "albums.json")
        val writes = NewestFirst()
        val store = AlbumStore(file, CoroutineScope(writes))
        val trip = store.create("Trip")
        store.add(trip.id, listOf(1L, 2L))
        store.rename(trip.id, "Bali")
        val cats = store.create("Cats")
        store.delete(cats.id)
        writes.runAll() // the first change's write lands last

        val reread = AlbumStore(file, CoroutineScope(NewestFirst())).albums.value
        assertEquals(store.albums.value, reread)
        assertEquals("Bali", reread.single().name)
        assertEquals(listOf(1L, 2L), reread.single().itemIds)
    }

    @Test fun `each change asks for exactly one write`() {
        val writes = NewestFirst()
        val store = AlbumStore(File(tmp.root, "albums.json"), CoroutineScope(writes))
        val a = store.create("A")
        store.add(a.id, listOf(5L))
        store.remove(a.id, listOf(5L))
        assertEquals(3, writes.pending)
    }
}
