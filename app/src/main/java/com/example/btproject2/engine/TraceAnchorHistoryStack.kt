package com.example.btproject2.engine

/**
 * Pure-Kotlin navigation history stack for Bloodline Tracing instant node-to-node switching.
 *
 * Tracks previously traced anchor person IDs (e.g. Juan -> Roberto -> Kyla) so users can
 * rewind 1 step ("Back to Roberto") or jump straight back to the starting relative ("Start: Juan")
 * without touching Cloud Firestore or altering any bloodline math.
 */
class TraceAnchorHistoryStack(
    private val maxDepth: Int = DEFAULT_MAX_DEPTH
) {
    private val entries = ArrayDeque<String>()

    val size: Int get() = entries.size
    val isEmpty: Boolean get() = entries.isEmpty()
    val hasHistory: Boolean get() = entries.isNotEmpty()

    /** The most recent previous anchor (immediate 1-step rewind target). */
    fun peekPrevious(): String? = entries.lastOrNull()

    /** The earliest starting anchor in the current jump chain. */
    fun peekStart(): String? = entries.firstOrNull()

    /** Returns an immutable snapshot from oldest (index 0) to most recent. */
    fun snapshot(): List<String> = entries.toList()

    /**
     * Records [previousAnchorId] before jumping to [nextAnchorId].
     * Ignores blanks, self-jumps, and duplicate consecutive entries.
     */
    fun push(previousAnchorId: String, nextAnchorId: String) {
        val prev = previousAnchorId.trim()
        val next = nextAnchorId.trim()
        if (prev.isEmpty() || next.isEmpty()) return
        if (prev.equals(next, ignoreCase = true)) return

        // Avoid consecutive duplicate entries
        if (entries.lastOrNull()?.equals(prev, ignoreCase = true) == true) return

        entries.addLast(prev)
        while (entries.size > maxDepth) {
            entries.removeFirst()
        }
    }

    /** Pops and returns the immediate previous anchor ID (1-step rewind). */
    fun popPrevious(): String? {
        return if (entries.isEmpty()) null else entries.removeLast()
    }

    /** Pops everything back to the very first starting anchor ID and returns it. */
    fun jumpToStart(): String? {
        if (entries.isEmpty()) return null
        val start = entries.first()
        entries.clear()
        return start
    }

    /** Jumps back to the entry at [index], discarding all newer hops after it. */
    fun jumpToIndex(index: Int): String? {
        if (index < 0 || index >= entries.size) return null
        val list = entries.toList()
        val target = list[index]
        entries.clear()
        for (i in 0 until index) {
            entries.addLast(list[i])
        }
        return target
    }

    /** Removes any anchor IDs no longer present in [validPersonIds] (e.g., after live tree sync). */
    fun pruneMissing(validPersonIds: Set<String>) {
        if (entries.isEmpty()) return
        val normalizedValid = validPersonIds.map { it.trim().lowercase() }.toSet()
        val kept = entries.filter { it.trim().lowercase() in normalizedValid }
        entries.clear()
        for (id in kept) {
            if (entries.lastOrNull()?.equals(id, ignoreCase = true) != true) {
                entries.addLast(id)
            }
        }
    }

    fun clear() {
        entries.clear()
    }

    companion object {
        const val DEFAULT_MAX_DEPTH = 8
    }
}
