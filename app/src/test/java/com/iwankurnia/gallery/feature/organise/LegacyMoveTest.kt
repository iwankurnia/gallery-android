package com.iwankurnia.gallery.feature.organise

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyMoveTest {
    // ---- the steps --------------------------------------------------------------------------

    private fun facts(
        remaining: Int = 3,
        oldNeedsPin: Boolean = true,
        filesHasPin: Boolean = false,
        canHandOver: Boolean = true,
        handOverTried: Boolean = false,
        filesUnlocked: Boolean = false,
    ) = MovePlan.Facts(remaining, oldNeedsPin, filesHasPin, canHandOver, handOverTried, filesUnlocked)

    @Test fun `first move into a Files without a PIN, old PIN, hand over, unlock, move`() {
        assertEquals(MovePlan.Step.OPEN_OLD, MovePlan.next(facts()))
        assertEquals(MovePlan.Step.HAND_OVER_PIN, MovePlan.next(facts(oldNeedsPin = false)))
        assertEquals(MovePlan.Step.UNLOCK_FILES, MovePlan.next(facts(oldNeedsPin = false, filesHasPin = true, handOverTried = true)))
        assertEquals(MovePlan.Step.MOVE, MovePlan.next(facts(oldNeedsPin = false, filesHasPin = true, handOverTried = true, filesUnlocked = true)))
    }

    @Test fun `Files already has a PIN, no hand-over, both PINs once`() {
        assertEquals(MovePlan.Step.OPEN_OLD, MovePlan.next(facts(filesHasPin = true)))
        assertEquals(MovePlan.Step.UNLOCK_FILES, MovePlan.next(facts(oldNeedsPin = false, filesHasPin = true)))
    }

    @Test fun `vault already open in Files, straight to moving after Gallery's PIN`() {
        assertEquals(MovePlan.Step.MOVE, MovePlan.next(facts(oldNeedsPin = false, filesHasPin = true, filesUnlocked = true)))
    }

    @Test fun `no Gallery PIN (hidden before one was set), nothing to ask or hand over`() {
        assertEquals(MovePlan.Step.UNLOCK_FILES, MovePlan.next(facts(oldNeedsPin = false, canHandOver = false)))
    }

    @Test fun `a hand-over Files refused is not tried again`() {
        assertEquals(MovePlan.Step.UNLOCK_FILES, MovePlan.next(facts(oldNeedsPin = false, handOverTried = true)))
    }

    @Test fun `nothing left, clean up, whatever else is true`() {
        assertEquals(MovePlan.Step.CLEAN_UP, MovePlan.next(facts(remaining = 0)))
        assertEquals(MovePlan.Step.CLEAN_UP, MovePlan.next(facts(remaining = 0, oldNeedsPin = false, filesUnlocked = true)))
    }

    // ---- the move ---------------------------------------------------------------------------

    /** Files' vault keyed by client key, like `add` with client_key; and Gallery 1.0's vault as a list. */
    private class World(entries: List<String>) {
        val old = entries.toMutableList()
        val files = LinkedHashMap<String, String>()
        val calls = ArrayList<String>()
        var failAddOf: String? = null
        var failDeleteOf: String? = null

        val ops = object : MoveOps<String> {
            override suspend fun add(entry: String): AddOutcome {
                calls += "add $entry"
                if (entry == failAddOf) return AddOutcome.Failed("Not enough space on the phone.")
                val key = "gallery:$entry"
                // An earlier run's copy comes back instead of a second one.
                val id = files.getOrPut(key) { "f-$entry" }
                return AddOutcome.Added(id)
            }

            override suspend fun deleteOld(entry: String): Boolean {
                calls += "delete $entry"
                if (entry == failDeleteOf) return false
                return old.remove(entry)
            }
        }
    }

    @Test fun `every item moves one at a time, its old copy going only after Files has it`() = runTest {
        val w = World(listOf("a", "b", "c"))
        val progress = ArrayList<Pair<Int, Int>>()
        val r = LegacyMoveFlow(w.ops).run(w.old.toList()) { d, t -> progress += d to t }
        assertEquals(MoveOutcome.Done(3), r)
        assertEquals(listOf("add a", "delete a", "add b", "delete b", "add c", "delete c"), w.calls)
        assertTrue(w.old.isEmpty())
        assertEquals(listOf("gallery:a", "gallery:b", "gallery:c"), w.files.keys.toList())
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
    }

    @Test fun `an error stops the move and keeps the rest where they were`() = runTest {
        val w = World(listOf("a", "b", "c", "d"))
        w.failAddOf = "c"
        val r = LegacyMoveFlow(w.ops).run(w.old.toList()) { _, _ -> }
        assertEquals(MoveOutcome.Stopped(moved = 2, left = 2, message = "Not enough space on the phone."), r)
        assertEquals(listOf("c", "d"), w.old)
        assertTrue("d was never tried", "add d" !in w.calls)
        assertTrue("c's old copy stays", "delete c" !in w.calls)
    }

    @Test fun `running it again resumes, and an item that already arrived isn't copied twice`() = runTest {
        val w = World(listOf("a", "b", "c"))
        // Last time "b" reached Files but its old copy couldn't be removed.
        w.failDeleteOf = "b"
        val first = LegacyMoveFlow(w.ops).run(w.old.toList()) { _, _ -> }
        assertEquals(MoveOutcome.Stopped(1, 2, LegacyMoveFlow.CLEAN_UP_FAILED), first)
        assertEquals(listOf("b", "c"), w.old)

        w.failDeleteOf = null
        val second = LegacyMoveFlow(w.ops).run(w.old.toList()) { _, _ -> }
        assertEquals(MoveOutcome.Done(2), second)
        assertTrue(w.old.isEmpty())
        assertEquals(3, w.files.size)
    }

    @Test fun `messages say what moved and what is safe`() {
        assertEquals("Moved 23 items into the shared vault.", LegacyMoveFlow.messageFor(MoveOutcome.Done(23)))
        assertEquals(
            "Nothing was moved. Not enough space on the phone. 5 items still safe in Gallery 1.0's vault.",
            LegacyMoveFlow.messageFor(MoveOutcome.Stopped(0, 5, "Not enough space on the phone.")),
        )
        assertEquals(
            "Moved 2, then stopped. The vault is locked. 1 item still safe in Gallery 1.0's vault.",
            LegacyMoveFlow.messageFor(MoveOutcome.Stopped(2, 1, "The vault is locked")),
        )
    }
}
