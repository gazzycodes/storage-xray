package io.github.gazzycodes.storagexray.core

/** A cache that was cleared and then came back. */
data class RefillEvent(
    val clearedAt: Long,
    val sizeBefore: Long,
    val sizeAfterClear: Long,
    /** When the cache was back to at least [Refill.REFILL_RATIO] of its old size, or null if it hasn't yet. */
    val refilledAt: Long?,
) {
    val daysToRefill: Double? get() = refilledAt?.let { Units.days(it - clearedAt) }
}

enum class RefillVerdict {
    /** Not enough history to say. */
    UNKNOWN,
    /** Cleared at least once and it did not come back within the window. Clearing helps. */
    CLEARING_HELPS,
    /** Came back once within the window. Probably pointless to clear. */
    LIKELY_REFILLER,
    /** Came back at least twice. Clearing is pointless: cap it in the app instead. */
    REFILLER,
}

data class RefillReport(val verdict: RefillVerdict, val events: List<RefillEvent>, val typicalDays: Double?)

object Refill {
    /** A drop to 40% or less of the previous size counts as a clear. */
    const val CLEAR_RATIO = 0.4
    /** Back to 70% of the old size counts as refilled. */
    const val REFILL_RATIO = 0.7
    /** Refills later than this don't count. */
    const val WINDOW_MS = 7 * Units.DAY_MS
    /** Caches smaller than this before the clear are ignored. */
    const val MIN_CACHE = 50 * Units.MB

    fun analyse(cacheSeries: List<Point>, now: Long): RefillReport {
        val s = cacheSeries.sortedBy { it.time }
        val events = mutableListOf<RefillEvent>()
        var i = 1
        while (i < s.size) {
            val prev = s[i - 1]
            val cur = s[i]
            if (prev.value >= MIN_CACHE && cur.value <= prev.value * CLEAR_RATIO) {
                var refilled: Long? = null
                var j = i + 1
                while (j < s.size && s[j].time - cur.time <= WINDOW_MS) {
                    // A second clear before refilling ends the search.
                    if (s[j].value < s[j - 1].value * CLEAR_RATIO && s[j - 1].value >= MIN_CACHE) break
                    if (s[j].value >= prev.value * REFILL_RATIO) { refilled = s[j].time; break }
                    j++
                }
                events += RefillEvent(cur.time, prev.value, cur.value, refilled)
            }
            i++
        }
        val refills = events.filter { it.refilledAt != null }
        val settledWithoutRefill = events.filter { it.refilledAt == null && now - it.clearedAt > WINDOW_MS }
        val verdict = when {
            refills.size >= 2 -> RefillVerdict.REFILLER
            refills.size == 1 -> RefillVerdict.LIKELY_REFILLER
            settledWithoutRefill.isNotEmpty() -> RefillVerdict.CLEARING_HELPS
            else -> RefillVerdict.UNKNOWN
        }
        val typical = refills.mapNotNull { it.daysToRefill }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
        return RefillReport(verdict, events, typical)
    }
}
