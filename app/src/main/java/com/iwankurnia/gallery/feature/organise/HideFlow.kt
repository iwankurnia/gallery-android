package com.iwankurnia.gallery.feature.organise

import com.iwankurnia.gallery.core.data.HideResult
import kotlin.coroutines.cancellation.CancellationException

/**
 * What hiding needs from the outside world. Generic over the item so the decisions in [HideFlow]
 * are unit-tested without Android.
 */
internal interface HideOps<T> {
    /** Files is installed, signed like Gallery and lets Gallery into its vault. */
    suspend fun filesReady(): Boolean
    suspend fun isUnlocked(): Boolean
    /** Opens Files' unlock screen and waits; true once the vault is open. */
    suspend fun unlock(): Boolean
    /** Copies one item into the vault and checks Files' read-back against what was sent. */
    suspend fun add(item: T): AddOutcome
    /** Android's delete request for the originals; true when the user allowed all of it. */
    suspend fun deleteOriginals(items: List<T>): Boolean
    /** true: still in the library; false: gone; null: can't tell. */
    suspend fun stillInLibrary(item: T): Boolean?
    /** Takes an item back out of the vault for good (undoing its add); true when it went. */
    suspend fun remove(vaultId: String): Boolean
    /** Drops the editor's plain-text originals of photos that are hidden now. */
    suspend fun discardEdits(items: List<T>)
    /** Locks the vault again (only called when this hide had to unlock it). */
    fun lock()
}

internal sealed interface AddOutcome {
    data class Added(val vaultId: String) : AddOutcome
    data class Failed(val message: String) : AddOutcome
}

internal sealed interface HideOutcome {
    /** Files is missing: nothing was touched; the caller offers to get Files. */
    data object NeedsFiles : HideOutcome
    /** The user backed out of Files' unlock screen: nothing was touched. */
    data object StayedLocked : HideOutcome
    data class Finished(
        val total: Int,
        /** In the vault, and the original has left the library. */
        val hidden: Int,
        /** In the vault and possibly still in the library (couldn't check, or couldn't take it back out). */
        val keptBoth: Int = 0,
        /** Android kept the original, so the vault copy was taken back out. */
        val returned: Int = 0,
        /** Why adding stopped early (the rest were not tried), as Files or Gallery said it. */
        val error: String? = null,
    ) : HideOutcome
}

/**
 * Hiding, decided in one place for every entry point (Select, the viewer, the long-press preview,
 * Hidden's +):
 *
 * 1. Files missing: stop before touching anything.
 * 2. Vault locked: open Files' unlock screen first; backing out stops before touching anything.
 * 3. Add each item, one at a time; stop at the first failure (the rest stay where they are).
 * 4. Only then ask Android to delete the originals of what was added.
 * 5. If the user refuses (or only some batches went through), whatever is still in the library is
 *    taken back out of the vault so nothing is duplicated. If that can't be checked or undone,
 *    both copies stay: a photo is never lost.
 * 6. If this hide had to unlock the vault, it locks it again afterwards.
 */
internal class HideFlow<T>(private val ops: HideOps<T>) {
    suspend fun run(items: List<T>, onProgress: ((Int, Int) -> Unit)? = null): HideOutcome {
        if (items.isEmpty()) return HideOutcome.Finished(total = 0, hidden = 0)
        if (!ops.filesReady()) return HideOutcome.NeedsFiles
        var unlockedHere = false
        if (!ops.isUnlocked()) {
            if (!ops.unlock()) return HideOutcome.StayedLocked
            unlockedHere = true
        }
        try {
            val added = ArrayList<Pair<T, String>>()
            var error: String? = null
            for ((i, item) in items.withIndex()) {
                when (val r = ops.add(item)) {
                    is AddOutcome.Added -> added += item to r.vaultId
                    is AddOutcome.Failed -> error = r.message
                }
                if (error != null) break
                onProgress?.invoke(i + 1, items.size)
            }
            if (added.isEmpty()) return HideOutcome.Finished(total = items.size, hidden = 0, error = error)

            val allowed = try {
                ops.deleteOriginals(added.map { it.first })
            } catch (e: CancellationException) {
                // The system dialog may still be answered after this: keep the vault copies rather
                // than risk losing both. At worst a photo is in the library and in Hidden.
                throw e
            } catch (e: Exception) {
                false
            }
            if (allowed) {
                ops.discardEdits(added.map { it.first })
                return HideOutcome.Finished(total = items.size, hidden = added.size, error = error)
            }

            // Big selections are asked in several requests; batches that went through before a
            // refusal have already deleted their originals. Keep the vault copies of those.
            val gone = ArrayList<T>()
            var keptBoth = 0
            var returned = 0
            for ((item, vaultId) in added) {
                when (ops.stillInLibrary(item)) {
                    false -> gone += item
                    true -> if (runCatching { ops.remove(vaultId) }.getOrDefault(false)) returned++ else keptBoth++
                    null -> keptBoth++
                }
            }
            if (gone.isNotEmpty()) ops.discardEdits(gone)
            return HideOutcome.Finished(total = items.size, hidden = gone.size, keptBoth = keptBoth, returned = returned, error = error)
        } finally {
            if (unlockedHere) ops.lock()
        }
    }

    companion object {
        /** What to tell the user. Null when there is nothing to add to the caller's own "Hidden" note. */
        fun messageFor(outcome: HideOutcome): String? = when (outcome) {
            HideOutcome.NeedsFiles -> null
            HideOutcome.StayedLocked -> "Nothing was hidden. The vault stayed locked."
            is HideOutcome.Finished -> finishedMessage(outcome)
        }

        fun resultFor(outcome: HideOutcome): HideResult = HideResult(
            hidden = (outcome as? HideOutcome.Finished)?.hidden ?: 0,
            message = messageFor(outcome),
        )

        private fun finishedMessage(o: HideOutcome.Finished): String? {
            if (o.total == 0) return null
            val parts = ArrayList<String>()
            when {
                o.hidden == o.total -> Unit
                o.hidden == 0 -> if (o.keptBoth == 0) parts += "Nothing was hidden."
                else -> parts += "Hid ${o.hidden} of ${o.total}."
            }
            o.error?.let { parts += it.trim().let { e -> if (e.endsWith('.')) e else "$e." } }
            val left = o.total - o.hidden - o.keptBoth
            if (left > 0) parts += if (left == o.total) "The originals are still in your library." else "The rest are still in your library."
            if (o.keptBoth > 0) {
                parts += "${SelectionLogic.items(o.keptBoth)} may now be in both your library and Hidden."
            }
            return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
        }
    }
}
