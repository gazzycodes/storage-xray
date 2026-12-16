package io.github.gazzycodes.storagexray.core

/** How much one thing (an app or a folder) changed between two snapshots. */
data class Change(
    val key: String,
    val before: Long,
    val after: Long,
    /** For apps: how the change splits between the app itself, its data (without cache) and its cache. */
    val appDelta: Long = 0,
    val dataDelta: Long = 0,
    val cacheDelta: Long = 0,
    /** True when the thing did not exist in the earlier snapshot (newly installed or created). */
    val isNew: Boolean = false,
    /** True when the thing is gone in the later snapshot (uninstalled or deleted). */
    val isGone: Boolean = false,
) {
    val delta: Long get() = after - before

    /** Which part grew the most, in plain words. */
    val mainPart: String get() {
        val parts = listOf("app" to appDelta, "data" to dataDelta, "cache" to cacheDelta)
        return parts.maxByOrNull { it.second }?.first ?: "data"
    }
}

object Growth {
    /** The newest snapshot taken at or before [time], or the oldest one if all are newer. */
    fun baseline(history: List<Snapshot>, time: Long): Snapshot? {
        if (history.isEmpty()) return null
        val sorted = history.sortedBy { it.time }
        return sorted.lastOrNull { it.time <= time } ?: sorted.first()
    }

    /** Per-app changes from [from] to [to], biggest growth first. */
    fun appChanges(from: Snapshot, to: Snapshot): List<Change> {
        val keys = from.apps.keys + to.apps.keys
        return keys.map { k ->
            val a = from.apps[k]
            val b = to.apps[k]
            val aData = (a?.dataBytes ?: 0) - (a?.cacheBytes ?: 0)
            val bData = (b?.dataBytes ?: 0) - (b?.cacheBytes ?: 0)
            Change(
                key = k,
                before = a?.total ?: 0,
                after = b?.total ?: 0,
                appDelta = (b?.appBytes ?: 0) - (a?.appBytes ?: 0),
                dataDelta = bData - aData,
                cacheDelta = (b?.cacheBytes ?: 0) - (a?.cacheBytes ?: 0),
                isNew = a == null,
                isGone = b == null,
            )
        }.sortedByDescending { it.delta }
    }

    /** Per-folder changes from [from] to [to], biggest growth first. Folders missing on one side count as 0. */
    fun folderChanges(from: Snapshot, to: Snapshot): List<Change> {
        val keys = from.folders.keys + to.folders.keys
        return keys.map { k ->
            val a = from.folders[k]
            val b = to.folders[k]
            Change(k, a ?: 0, b ?: 0, isNew = a == null, isGone = b == null)
        }.sortedByDescending { it.delta }
    }

    /** Changes over the last [windowMs] ending at the newest snapshot. Empty when there is only one snapshot. */
    fun recentAppChanges(history: List<Snapshot>, windowMs: Long): List<Change> {
        val latest = history.maxByOrNull { it.time } ?: return emptyList()
        val base = baseline(history, latest.time - windowMs) ?: return emptyList()
        if (base.time == latest.time) return emptyList()
        return appChanges(base, latest)
    }

    /**
     * Sudden jumps: consecutive snapshots where one thing grew by at least [minBytes].
     * Returns (time of the later snapshot, change).
     */
    fun jumps(history: List<Snapshot>, minBytes: Long = Units.GB): List<Pair<Long, Change>> {
        val s = history.sortedBy { it.time }
        val out = mutableListOf<Pair<Long, Change>>()
        for (i in 1 until s.size) {
            for (c in appChanges(s[i - 1], s[i])) if (!c.isNew && c.delta >= minBytes) out += s[i].time to c
            for (c in folderChanges(s[i - 1], s[i])) if (!c.isNew && c.delta >= minBytes) out += s[i].time to c
        }
        return out.sortedByDescending { it.first }
    }

    /**
     * Things that only ever grow: present in at least [minPoints] snapshots spanning [minSpanMs],
     * never shrinking by more than 1% between snapshots, and up by at least [minGrowth] overall.
     */
    fun onlyGrows(series: List<Point>, minPoints: Int = 4, minSpanMs: Long = 3 * Units.DAY_MS, minGrowth: Long = 50 * Units.MB): Boolean {
        val s = series.sortedBy { it.time }
        if (s.size < minPoints) return false
        if (s.last().time - s.first().time < minSpanMs) return false
        for (i in 1 until s.size) if (s[i].value < s[i - 1].value * 0.99) return false
        return s.last().value - s.first().value >= minGrowth
    }

    /** Average growth per day of a series over its whole span, or 0 when the span is under a day. */
    fun perDay(series: List<Point>): Long {
        val s = series.sortedBy { it.time }
        if (s.size < 2) return 0
        val span = s.last().time - s.first().time
        if (span < Units.DAY_MS) return 0
        return ((s.last().value - s.first().value) / Units.days(span)).toLong()
    }

    /**
     * Growth by weekday (0 = Monday .. 6 = Sunday), averaged over the history, attributing each
     * snapshot-to-snapshot change to the weekday of the later snapshot. [zoneOffsetMs] shifts to local time.
     */
    fun byWeekday(series: List<Point>, zoneOffsetMs: Long): LongArray {
        val s = series.sortedBy { it.time }
        val sum = LongArray(7)
        val days = Array(7) { mutableSetOf<Long>() }
        for (i in 1 until s.size) {
            val local = s[i].time + zoneOffsetMs
            val day = Math.floorDiv(local, Units.DAY_MS)
            // 1 Jan 1970 was a Thursday (index 3 when Monday is 0).
            val wd = Math.floorMod(day + 3, 7L).toInt()
            sum[wd] += s[i].value - s[i - 1].value
            days[wd] += day
        }
        return LongArray(7) { if (days[it].isEmpty()) 0 else sum[it] / days[it].size }
    }
}
