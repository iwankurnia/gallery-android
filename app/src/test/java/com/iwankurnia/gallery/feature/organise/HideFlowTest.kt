package com.iwankurnia.gallery.feature.organise

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

class HideFlowTest {
    /** A library, Files' vault and the system delete dialog, scripted per test. */
    private class World(
        var filesInstalled: Boolean = true,
        var unlocked: Boolean = true,
        var unlockAnswer: Boolean = true,
        initial: List<String> = listOf("p1", "p2", "p3"),
    ) {
        val library = initial.toMutableSet()
        val vault = LinkedHashMap<String, String>()
        val calls = ArrayList<String>()
        var failAddOf: String? = null
        /** What the delete dialog does: delete these (the user's answer is [deleteAnswer]). */
        var deleteActuallyRemoves: (List<String>) -> List<String> = { it }
        var deleteAnswer = true
        var deleteThrows: Exception? = null
        var unknownInLibrary = emptySet<String>()
        var removeFails = false
        val discarded = ArrayList<String>()
        var locks = 0

        val ops = object : HideOps<String> {
            override suspend fun filesReady() = filesInstalled
            override suspend fun isUnlocked() = unlocked
            override suspend fun unlock(): Boolean {
                calls += "unlock"
                if (unlockAnswer) unlocked = true
                return unlockAnswer
            }
            override suspend fun add(item: String): AddOutcome {
                calls += "add $item"
                if (item == failAddOf) return AddOutcome.Failed("Not enough space on the phone.")
                vault["v-$item"] = item
                return AddOutcome.Added("v-$item")
            }
            override suspend fun deleteOriginals(items: List<String>): Boolean {
                calls += "delete ${items.joinToString(",")}"
                deleteThrows?.let { throw it }
                library -= deleteActuallyRemoves(items).toSet()
                return deleteAnswer
            }
            override suspend fun stillInLibrary(item: String): Boolean? = if (item in unknownInLibrary) null else item in library
            override suspend fun remove(vaultId: String): Boolean {
                calls += "remove $vaultId"
                if (removeFails) return false
                return vault.remove(vaultId) != null
            }
            override suspend fun discardEdits(items: List<String>) { discarded += items }
            override fun lock() { locks++; unlocked = false }
        }
    }

    @Test fun `no Files, nothing is touched and the caller offers Files`() = runTest {
        val w = World(filesInstalled = false)
        val r = HideFlow(w.ops).run(listOf("p1"))
        assertEquals(HideOutcome.NeedsFiles, r)
        assertTrue(w.calls.isEmpty())
        assertEquals(setOf("p1", "p2", "p3"), w.library)
        assertNull(HideFlow.messageFor(r))
        assertEquals(0, HideFlow.resultFor(r).hidden)
    }

    @Test fun `locked and the user backs out of Files' unlock, nothing is touched`() = runTest {
        val w = World(unlocked = false, unlockAnswer = false)
        val r = HideFlow(w.ops).run(listOf("p1", "p2"))
        assertEquals(HideOutcome.StayedLocked, r)
        assertEquals(listOf("unlock"), w.calls)
        assertTrue(w.vault.isEmpty())
        assertEquals("Nothing was hidden. The vault stayed locked.", HideFlow.messageFor(r))
    }

    @Test fun `locked, unlock first, hide, then lock again`() = runTest {
        val w = World(unlocked = false)
        val r = HideFlow(w.ops).run(listOf("p1", "p2"))
        assertEquals(HideOutcome.Finished(total = 2, hidden = 2), r)
        assertEquals(listOf("unlock", "add p1", "add p2", "delete p1,p2"), w.calls)
        assertEquals(1, w.locks)
        assertFalse(w.unlocked)
    }

    @Test fun `unlocked, adds every item before asking Android to delete the originals, and stays open`() = runTest {
        val w = World()
        val progress = ArrayList<Int>()
        val r = HideFlow(w.ops).run(listOf("p1", "p2", "p3")) { d, _ -> progress += d }
        assertEquals(HideOutcome.Finished(total = 3, hidden = 3), r)
        assertEquals(listOf("add p1", "add p2", "add p3", "delete p1,p2,p3"), w.calls)
        assertTrue(w.library.isEmpty())
        assertEquals(3, w.vault.size)
        assertEquals(listOf("p1", "p2", "p3"), w.discarded)
        assertEquals(0, w.locks)
        assertEquals(listOf(1, 2, 3), progress)
        assertNull(HideFlow.messageFor(r))
        assertEquals(3, HideFlow.resultFor(r).hidden)
    }

    @Test fun `the user refuses, the vault copies are taken back out, nothing is duplicated`() = runTest {
        val w = World()
        w.deleteAnswer = false
        w.deleteActuallyRemoves = { emptyList() }
        val r = HideFlow(w.ops).run(listOf("p1", "p2"))
        assertEquals(HideOutcome.Finished(total = 2, hidden = 0, returned = 2), r)
        assertTrue(w.vault.isEmpty())
        assertEquals(setOf("p1", "p2", "p3"), w.library)
        assertTrue(w.discarded.isEmpty())
        assertEquals("Nothing was hidden. The originals are still in your library.", HideFlow.messageFor(r))
    }

    @Test fun `a refusal after some batches went through keeps those hidden`() = runTest {
        val w = World()
        w.deleteAnswer = false
        w.deleteActuallyRemoves = { listOf(it.first()) }
        val r = HideFlow(w.ops).run(listOf("p1", "p2", "p3"))
        assertEquals(HideOutcome.Finished(total = 3, hidden = 1, returned = 2), r)
        assertEquals(mapOf("v-p1" to "p1"), w.vault)
        assertEquals(listOf("p1"), w.discarded)
        assertEquals("Hid 1 of 3. The rest are still in your library.", HideFlow.messageFor(r))
    }

    @Test fun `when the library can't be checked, both copies stay`() = runTest {
        val w = World()
        w.deleteAnswer = false
        w.deleteActuallyRemoves = { emptyList() }
        w.unknownInLibrary = setOf("p2")
        val r = HideFlow(w.ops).run(listOf("p1", "p2"))
        assertEquals(HideOutcome.Finished(total = 2, hidden = 0, keptBoth = 1, returned = 1), r)
        assertEquals(mapOf("v-p2" to "p2"), w.vault)
        assertTrue("never removed from the vault", "remove v-p2" !in w.calls)
        assertEquals(
            "The rest are still in your library. 1 item may now be in both your library and Hidden.",
            HideFlow.messageFor(r),
        )
    }

    @Test fun `when the vault copy can't be taken back out, both copies stay`() = runTest {
        val w = World()
        w.deleteAnswer = false
        w.deleteActuallyRemoves = { emptyList() }
        w.removeFails = true
        val r = HideFlow(w.ops).run(listOf("p1"))
        assertEquals(HideOutcome.Finished(total = 1, hidden = 0, keptBoth = 1), r)
        assertEquals(setOf("p1", "p2", "p3"), w.library)
        assertEquals(1, w.vault.size)
    }

    @Test fun `a failing delete request counts as a refusal`() = runTest {
        val w = World()
        w.deleteThrows = IllegalStateException("no activity")
        w.deleteActuallyRemoves = { emptyList() }
        val r = HideFlow(w.ops).run(listOf("p1"))
        assertEquals(HideOutcome.Finished(total = 1, hidden = 0, returned = 1), r)
        assertTrue(w.vault.isEmpty())
    }

    @Test fun `cancelled while Android asks, the vault copies are kept, never rolled back blindly`() = runTest {
        val w = World()
        w.deleteThrows = CancellationException("left the screen")
        val thrown = try {
            HideFlow(w.ops).run(listOf("p1"))
            null
        } catch (e: CancellationException) {
            e
        }
        assertTrue(thrown is CancellationException)
        assertEquals(1, w.vault.size)
        assertTrue(w.calls.none { it.startsWith("remove") })
    }

    @Test fun `an add that fails stops there, only what was added has its original deleted`() = runTest {
        val w = World()
        w.failAddOf = "p2"
        val r = HideFlow(w.ops).run(listOf("p1", "p2", "p3"))
        assertEquals(HideOutcome.Finished(total = 3, hidden = 1, error = "Not enough space on the phone."), r)
        assertEquals(listOf("add p1", "add p2", "delete p1"), w.calls)
        assertEquals(setOf("p2", "p3"), w.library)
        assertEquals("Hid 1 of 3. Not enough space on the phone. The rest are still in your library.", HideFlow.messageFor(r))
    }

    @Test fun `the first add failing touches no originals`() = runTest {
        val w = World(unlocked = false)
        w.failAddOf = "p1"
        val r = HideFlow(w.ops).run(listOf("p1", "p2"))
        assertEquals(HideOutcome.Finished(total = 2, hidden = 0, error = "Not enough space on the phone."), r)
        assertTrue(w.calls.none { it.startsWith("delete") })
        assertEquals(1, w.locks)
        assertEquals("Nothing was hidden. Not enough space on the phone. The originals are still in your library.", HideFlow.messageFor(r))
    }

    @Test fun `nothing chosen does nothing`() = runTest {
        val w = World(filesInstalled = false)
        assertEquals(HideOutcome.Finished(total = 0, hidden = 0), HideFlow(w.ops).run(emptyList()))
        assertTrue(w.calls.isEmpty())
    }
}
