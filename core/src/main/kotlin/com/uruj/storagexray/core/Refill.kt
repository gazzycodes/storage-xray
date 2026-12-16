package com.uruj.storagexray.core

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

/** Which of Android's two numbers for an app dropped and came back. */
enum class RefillBucket {
    /** Android's cache bucket: files the app marked as cache. */
    CACHE,
    /** The app's data minus its cache. Some apps (Spotify) keep their cache here, so Android can't tell it apart. */
    DATA,
}

data class RefillReport(
    val verdict: RefillVerdict,
    val events: List<RefillEvent>,
    val typicalDays: Double?,
    val bucket: RefillBucket = RefillBucket.CACHE,
    /** The latest drop, while its week is still running and it hasn't come back yet. */
    val pending: RefillEvent? = null,
    /** How far the pending drop has come back, 0 to 1, from the newest point. */
    val pendingBack: Double = 0.0,
) {
    val refills: Int get() = events.count { it.refilledAt != null }
    val isRefiller: Boolean get() = verdict == RefillVerdict.REFILLER || verdict == RefillVerdict.LIKELY_REFILLER
    /** The last time this bucket dropped, if ever. */
    val lastDrop: RefillEvent? get() = events.maxByOrNull { it.clearedAt }
}

object Refill {
    /** A drop to 40% or less of the previous size counts as a clear. */
    const val CLEAR_RATIO = 0.4
    /** Back to 70% of the old size counts as refilled. */
    const val REFILL_RATIO = 0.7
    /** Refills later than this don't count. */
    const val WINDOW_MS = 7 * Units.DAY_MS
    /** Caches smaller than this before the clear are ignored. */
    const val MIN_CACHE = 50 * Units.MB

    /**
     * Data is noisier than cache: it also holds downloads and chats. A drop there only counts when it is at
     * least this big and takes at least [DATA_DROP_SHARE] of what was there.
     */
    const val MIN_DATA_DROP = 100 * Units.MB
    const val DATA_DROP_SHARE = 0.25

    private fun isDrop(prev: Long, cur: Long, bucket: RefillBucket) = when (bucket) {
        RefillBucket.CACHE -> prev >= MIN_CACHE && cur <= prev * CLEAR_RATIO
        RefillBucket.DATA -> prev - cur >= MIN_DATA_DROP && prev - cur >= prev * DATA_DROP_SHARE
    }

    /** Back to at least 70% of what was removed. For a cache cleared to near zero this is 70% of the old size. */
    private fun refillTarget(prev: Long, cur: Long) = cur + ((prev - cur) * REFILL_RATIO).toLong()

    /**
     * Finds drops and regrowth in one bucket of one app. [reinstalledAt] lists install times: a drop that
     * spans a reinstall is the app starting over, not a clear, so it is skipped.
     */
    fun analyse(series: List<Point>, now: Long, bucket: RefillBucket = RefillBucket.CACHE, reinstalledAt: Long? = null): RefillReport {
        val s = series.sortedBy { it.time }
        val events = mutableListOf<RefillEvent>()
        var i = 1
        while (i < s.size) {
            val prev = s[i - 1]
            val cur = s[i]
            val spansReinstall = reinstalledAt != null && reinstalledAt > prev.time && reinstalledAt <= cur.time
            if (!spansReinstall && isDrop(prev.value, cur.value, bucket)) {
                var refilled: Long? = null
                val target = refillTarget(prev.value, cur.value)
                var j = i + 1
                while (j < s.size && s[j].time - cur.time <= WINDOW_MS) {
                    // A second drop before refilling ends the search.
                    if (isDrop(s[j - 1].value, s[j].value, bucket)) break
                    if (s[j].value >= target) { refilled = s[j].time; break }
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
        val open = events.lastOrNull()?.takeIf { it.refilledAt == null && now - it.clearedAt <= WINDOW_MS }
        val back = open?.let { e ->
            val gap = (e.sizeBefore - e.sizeAfterClear).toDouble()
            val cur = s.last().value
            if (gap <= 0) 0.0 else ((cur - e.sizeAfterClear) / gap).coerceIn(0.0, 1.0)
        } ?: 0.0
        return RefillReport(verdict, events, typical, bucket, open, back)
    }

    /** The stronger of an app's cache and data reports. On a tie, cache wins: it is measured, not guessed. */
    fun pick(cache: RefillReport?, data: RefillReport?): RefillReport? {
        fun rank(r: RefillReport?) = r?.verdict?.ordinal ?: -1
        return if (rank(data) > rank(cache)) data else cache ?: data
    }
}
