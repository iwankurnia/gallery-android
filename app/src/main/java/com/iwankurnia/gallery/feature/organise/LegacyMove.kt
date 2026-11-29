package com.iwankurnia.gallery.feature.organise

/**
 * Moving Gallery 1.0's hidden items into Files' shared vault, as pure decisions (unit-tested). The
 * screen drives it: it asks [MovePlan.next] what to do, does that, and asks again.
 *
 * Order (Iwan, 2026-11-30): open the old vault with Gallery's PIN or fingerprint; if Files has no
 * PIN yet, hand Gallery's PIN record over (so the PIN never changes for the user; if Files already
 * has one, it wins and the move simply needs both once); unlock in Files; move one item at a time;
 * when the old vault is empty, wipe it.
 */
internal object MovePlan {
    enum class Step {
        /** Ask for Gallery 1.0's PIN (or fingerprint). */
        OPEN_OLD,
        /** Files has no PIN yet: give it Gallery's PIN record. */
        HAND_OVER_PIN,
        /** Open Files' unlock screen. */
        UNLOCK_FILES,
        /** Move the remaining items one by one. */
        MOVE,
        /** Nothing left: delete the old vault's files, index and PIN. */
        CLEAN_UP,
    }

    data class Facts(
        /** Items still in the old vault. */
        val remaining: Int,
        /** Gallery 1.0 has a PIN and it hasn't been entered during this move. */
        val oldNeedsPin: Boolean,
        /** Files' answer to has_pin. */
        val filesHasPin: Boolean,
        /** Gallery's PIN record is one Files can take ([com.iwankurnia.gallery.feature.organise.vault.PinRecord]). */
        val canHandOver: Boolean,
        /** The hand-over was already tried during this move (whatever Files answered). */
        val handOverTried: Boolean,
        val filesUnlocked: Boolean,
    )

    fun next(f: Facts): Step = when {
        f.remaining <= 0 -> Step.CLEAN_UP
        f.oldNeedsPin -> Step.OPEN_OLD
        !f.filesHasPin && f.canHandOver && !f.handOverTried -> Step.HAND_OVER_PIN
        !f.filesUnlocked -> Step.UNLOCK_FILES
        else -> Step.MOVE
    }
}

/** What moving needs from the outside world, per old item [E]. */
internal interface MoveOps<E> {
    /** Copies one old item into Files' vault (client key "gallery:<id>") and checks the read-back. */
    suspend fun add(entry: E): AddOutcome
    /** Deletes the old copy: its file and its index entry, with the index saved straight away. */
    suspend fun deleteOld(entry: E): Boolean
}

internal sealed interface MoveOutcome {
    data class Done(val moved: Int) : MoveOutcome
    /** Stopped at an error; [left] items are still in the old vault, safe, and a new run resumes. */
    data class Stopped(val moved: Int, val left: Int, val message: String) : MoveOutcome
}

/**
 * The move itself: one item at a time; an item's old copy goes only after Files confirmed its copy
 * (size and SHA-256 as read back); the first error stops it with everything else left as it was.
 * Running it again resumes with what is left: the client key makes a repeated add of an item
 * that already arrived return the earlier copy instead of a second one.
 */
internal class LegacyMoveFlow<E>(private val ops: MoveOps<E>) {
    suspend fun run(entries: List<E>, onProgress: (done: Int, total: Int) -> Unit): MoveOutcome {
        var moved = 0
        for ((i, entry) in entries.withIndex()) {
            onProgress(i + 1, entries.size)
            when (val r = ops.add(entry)) {
                is AddOutcome.Failed -> return MoveOutcome.Stopped(moved, entries.size - moved, r.message)
                is AddOutcome.Added -> if (!ops.deleteOld(entry)) {
                    return MoveOutcome.Stopped(moved, entries.size - moved, CLEAN_UP_FAILED)
                }
            }
            moved++
        }
        return MoveOutcome.Done(moved)
    }

    companion object {
        const val CLEAN_UP_FAILED = "One item reached the shared vault, but Gallery couldn't remove its old copy. Tap Move now again to finish."

        fun messageFor(o: MoveOutcome): String = when (o) {
            is MoveOutcome.Done -> "Moved ${SelectionLogic.items(o.moved)} into the shared vault."
            is MoveOutcome.Stopped -> buildString {
                append(if (o.moved == 0) "Nothing was moved." else "Moved ${o.moved}, then stopped.")
                append(' ')
                append(o.message.trim().let { if (it.endsWith('.')) it else "$it." })
                if (o.message != CLEAN_UP_FAILED) append(" ${SelectionLogic.items(o.left)} still safe in Gallery 1.0's vault.")
            }
        }
    }
}
