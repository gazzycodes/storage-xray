package com.uruj.storagexray.core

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
    /** For folders: only the growth not explained by a subfolder that is listed on its own. */
    val rest: Boolean = false,
) {
    val delta: Long get() = after - before

    /** Which part moved the most in the direction of the change (grew most when it grew, shrank most when it shrank). */
    val mainPart: String get() {
        val parts = listOf("app" to appDelta, "data" to dataDelta, "cache" to cacheDelta)
        val pick = if (delta >= 0) parts.maxByOrNull { it.second } else parts.minByOrNull { it.second }
        return pick?.first ?: "data"
    }

    /**
     * The parts that moved, biggest first, like "data +300 MB · cache +12 MB". Parts under 1 MB are left
     * out. [dataName] renames data for apps known to keep their cache there.
     */
    fun parts(dataName: String = "data"): String {
        val all = listOf("app" to appDelta, dataName to dataDelta, "cache" to cacheDelta)
            .filter { kotlin.math.abs(it.second) >= Units.MB }
            .sortedByDescending { kotlin.math.abs(it.second) }
        return if (all.isEmpty()) Units.delta(delta) else all.joinToString(" · ") { "${it.first} ${Units.delta(it.second)}" }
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
        // Snapshots taken without usage access have no app sizes. Comparing against one would make
        // every app look newly installed (or every app look removed), so skip them.
        val withApps = history.filter { it.apps.isNotEmpty() }
        val latest = withApps.maxByOrNull { it.time } ?: return emptyList()
        if (latest.time != history.maxOf { it.time }) return emptyList()
        val base = baseline(withApps, latest.time - windowMs) ?: return emptyList()
        if (base.time == latest.time) return emptyList()
        return appChanges(base, latest)
    }

    private fun isUnder(parent: String, child: String) = child.startsWith("$parent/")

    /**
     * Turns raw per-folder changes into the few that explain them. Folder sizes nest (a phone's storage
     * holds Android, which holds media, which holds com.whatsapp), so the same growth shows at every
     * level. This drops the storage roots, keeps the deepest folders, and keeps a parent only when it
     * grew well beyond its listed subfolders, and then only by the part they don't explain.
     * Growth and shrinking are handled apart; changes under [minDelta] are ignored.
     */
    fun explainFolders(changes: List<Change>, minDelta: Long = Units.MB): List<Change> {
        val keys = changes.map { it.key }.toSet()
        val roots = keys.filter { k -> keys.none { o -> isUnder(o, k) } }.toSet()
        fun pass(list: List<Change>, sign: Int): List<Change> {
            val full = HashMap<String, Long>()
            val kept = mutableListOf<Change>()
            for (c in list.sortedByDescending { it.key.count { ch -> ch == '/' } }) {
                val amount = c.delta * sign
                full[c.key] = amount
                // Listed folders under this one that no other listed folder under this one already covers.
                val kids = kept.filter { k -> isUnder(c.key, k.key) && kept.none { m -> m.key != k.key && isUnder(c.key, m.key) && isUnder(m.key, k.key) } }
                val rest = amount - kids.sumOf { full[it.key] ?: 0 }
                when {
                    kids.isEmpty() -> kept += c
                    rest >= maxOf(20 * Units.MB, amount / 4) -> kept += c.copy(before = c.after - rest * sign, rest = true)
                }
            }
            return kept
        }
        val usable = changes.filter { it.key !in roots && !it.isNew && !it.isGone }
        val grew = pass(usable.filter { it.delta >= minDelta }, 1)
        val shrank = pass(usable.filter { -it.delta >= minDelta }, -1)
        return (grew + shrank).sortedByDescending { it.delta }
    }

    /**
     * Sudden jumps: consecutive snapshots where one thing grew by at least [minBytes].
     * Returns (time of the later snapshot, change).
     */
    fun jumps(history: List<Snapshot>, minBytes: Long = Units.GB): List<Pair<Long, Change>> {
        val s = history.sortedBy { it.time }
        val out = mutableListOf<Pair<Long, Change>>()
        // Folder walks run less often than snapshots, and app sizes need usage access, so each kind is
        // compared only between snapshots that actually have it.
        val withApps = s.filter { it.apps.isNotEmpty() }
        for (i in 1 until withApps.size)
            for (c in appChanges(withApps[i - 1], withApps[i])) if (!c.isNew && !c.isGone && c.delta >= minBytes) out += withApps[i].time to c
        val withFolders = s.filter { it.folders.isNotEmpty() }
        for (i in 1 until withFolders.size)
            for (c in explainFolders(folderChanges(withFolders[i - 1], withFolders[i]))) if (c.delta >= minBytes) out += withFolders[i].time to c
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
