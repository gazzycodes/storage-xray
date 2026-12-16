package com.uruj.storagexray.core

enum class InsightKind { FORECAST, GROWER, REFILLER, JUMP, UNUSED_APP, ONLY_GROWS, WEEKDAY, NEW_APP, BIN_PENDING, CLEANED, BIG_CACHE, BIG_APP, NEARLY_FULL }

/** One card on the X-ray screen. [pkg] or [path] says what to open when tapped. */
data class Insight(
    val kind: InsightKind,
    val title: String,
    val body: String,
    val priority: Int,
    val pkg: String? = null,
    val path: String? = null,
    val bytes: Long = 0,
    val lessonId: String? = null,
)

/** Inputs the insight engine needs, gathered by the app. */
data class InsightInput(
    val history: List<Snapshot>,
    val labels: Map<String, String>,
    /** Package to the time it was last opened, from usage stats. Missing means unknown. */
    val lastUsed: Map<String, Long>,
    val refills: Map<String, RefillReport>,
    val now: Long,
    val zoneOffsetMs: Long,
    val binPendingBytes: Long = 0,
    val freedLast30Days: Long = 0,
    /** Package to its real install time, for apps the user installed. Only these can be called new. */
    val installedAt: Map<String, Long> = emptyMap(),
)

object InsightEngine {
    private val WEEKDAYS = listOf("Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays", "Sundays")

    fun build(input: InsightInput): List<Insight> {
        val out = mutableListOf<Insight>()
        val h = input.history.sortedBy { it.time }
        val latest = h.lastOrNull() ?: return out
        fun label(pkg: String) = input.labels[pkg] ?: pkg

        when (val f = Forecast.forecast(h)) {
            is ForecastResult.FillingUp -> {
                val days = ((f.fullAt - input.now) / Units.DAY_MS).coerceAtLeast(0)
                out += Insight(InsightKind.FORECAST,
                    if (f.alreadyFull) "Your phone is nearly full" else "Full in about $days days",
                    "Used space grows by about ${Units.bytes(f.perDay)} a day.", if (days < 14) 100 else 60,
                    lessonId = Lessons.FORECAST.id)
            }
            is ForecastResult.Steady -> if (h.size >= Forecast.MIN_POINTS) out += Insight(InsightKind.FORECAST,
                "Not filling up", "Used space has been steady over the last two weeks.", 10, lessonId = Lessons.FORECAST.id)
            is ForecastResult.NotEnoughData -> {}
        }

        val week = Growth.recentAppChanges(h, 7 * Units.DAY_MS)
        week.filter { !it.isNew && it.delta >= 100 * Units.MB }.take(3).forEachIndexed { i, c ->
            out += Insight(InsightKind.GROWER, "${label(c.key)} grew ${Units.delta(c.delta)} this week",
                "Mostly its ${c.mainPart}.", 80 - i * 5, pkg = c.key, bytes = c.delta)
        }
        // "New" comes from Android's own install date, never from an app missing in an older snapshot.
        latest.apps.values.filter { a -> input.installedAt[a.pkg]?.let { it >= input.now - 7 * Units.DAY_MS } == true && a.total >= 200 * Units.MB }
            .sortedByDescending { it.total }.take(2).map { Change(it.pkg, 0, it.total, isNew = true) }.forEach { c ->
            out += Insight(InsightKind.NEW_APP, "${label(c.key)} is new and takes ${Units.bytes(c.after)}",
                "Installed in the last week.", 40, pkg = c.key, bytes = c.after)
        }

        for ((pkg, r) in input.refills) {
            if (r.verdict == RefillVerdict.REFILLER || r.verdict == RefillVerdict.LIKELY_REFILLER) {
                val cache = latest.apps[pkg]?.cacheBytes ?: 0
                val days = r.typicalDays?.let { if (it < 1) "within a day" else "within ${kotlin.math.ceil(it).toInt()} days" } ?: "soon"
                out += Insight(InsightKind.REFILLER, "Clearing ${label(pkg)} doesn't last",
                    "Its cache came back $days after you cleared it. Cap it in the app instead.", 75, pkg = pkg, bytes = cache,
                    lessonId = Lessons.REFILL.id)
            }
        }

        Growth.jumps(h.filter { it.time >= input.now - 3 * Units.DAY_MS }).take(2).forEach { (_, c) ->
            val isApp = latest.apps.containsKey(c.key) || c.key.contains('.') && !c.key.contains('/')
            out += Insight(InsightKind.JUMP, "${if (isApp) label(c.key) else FolderNames.name(c.key, input.labels)} jumped ${Units.delta(c.delta)}",
                "In a single snapshot.", 70, pkg = if (isApp) c.key else null, path = if (isApp) null else c.key, bytes = c.delta)
        }

        latest.apps.values.filter { it.total >= 500 * Units.MB }.forEach { a ->
            val used = input.lastUsed[a.pkg] ?: return@forEach
            val days = (input.now - used) / Units.DAY_MS
            if (days >= 30) out += Insight(InsightKind.UNUSED_APP, "${label(a.pkg)} takes ${Units.bytes(a.total)}",
                "Not opened for $days days.", 50, pkg = a.pkg, bytes = a.total)
        }

        val folderKeys = latest.folders.keys
        val grows = folderKeys.filter { k -> folderKeys.any { o -> k.startsWith("$o/") } }.mapNotNull { k ->
            val series = h.mapNotNull { s -> s.folders[k]?.let { Point(s.time, it) } }
            if (Growth.onlyGrows(series)) k to Growth.perDay(series) else null
        }
        // A parent only grows because its subfolder does; name the subfolder.
        grows.filter { (k, _) -> grows.none { (o, _) -> o.startsWith("$k/") } }
            .sortedByDescending { it.second }.take(2).forEach { (k, perDay) ->
            out += Insight(InsightKind.ONLY_GROWS, "${FolderNames.name(k, input.labels)} only ever grows",
                "About ${Units.bytes(perDay)} a day, and it never shrinks.", 45, path = k)
        }

        val used = h.map { Point(it.time, it.usedBytes) }
        if (used.size >= 8 && used.last().time - used.first().time >= 14 * Units.DAY_MS) {
            val wd = Growth.byWeekday(used, input.zoneOffsetMs)
            val top = wd.indices.maxByOrNull { wd[it] }!!
            val avg = wd.filter { it > 0 }.average().takeIf { !it.isNaN() } ?: 0.0
            if (wd[top] > 200 * Units.MB && wd[top] > avg * 1.8) out += Insight(InsightKind.WEEKDAY,
                "Your phone fills up most on ${WEEKDAYS[top]}", "About ${Units.bytes(wd[top])} on a typical ${WEEKDAYS[top].dropLast(1)}.", 30)
        }

        // These need only the latest snapshot, so a fresh install has something to show on day one.
        val named = out.mapNotNull { it.pkg }.toMutableSet()
        if (out.none { it.kind == InsightKind.FORECAST } && latest.totalBytes > 0) {
            val pct = (latest.usedBytes * 100 / latest.totalBytes).toInt()
            if (pct >= 85) out += Insight(InsightKind.NEARLY_FULL, "Your phone is $pct% full",
                "Only ${Units.bytes(latest.freeBytes)} is free. Phones slow down and updates fail when space runs low.", 90,
                lessonId = Lessons.FORECAST.id)
        }
        latest.apps.values.filter { it.cacheBytes >= 300 * Units.MB && it.pkg !in named }
            .sortedByDescending { it.cacheBytes }.take(2).forEachIndexed { i, a ->
                named += a.pkg
                out += Insight(InsightKind.BIG_CACHE, "${label(a.pkg)} holds ${Units.bytes(a.cacheBytes)} of cache",
                    "Cache is safe to clear, but it often comes back. I'll tell you if it refills.", 35 - i * 2,
                    pkg = a.pkg, bytes = a.cacheBytes, lessonId = Lessons.CACHE.id)
            }
        latest.apps.values.maxByOrNull { it.total }?.takeIf { it.total >= 1024 * Units.MB && it.pkg !in named }?.let { a ->
                val share = if (latest.usedBytes > 0) (a.total * 100 / latest.usedBytes).toInt() else 0
                out += Insight(InsightKind.BIG_APP, "${label(a.pkg)} is your biggest app",
                    "It takes ${Units.bytes(a.total)}${if (share >= 1) ", about $share% of what you use" else ""}. Mostly its ${if (a.dataBytes >= a.appBytes) "data" else "app"}.", 25,
                    pkg = a.pkg, bytes = a.total, lessonId = Lessons.DATA.id)
            }

        if (input.binPendingBytes > 0) out += Insight(InsightKind.BIN_PENDING, "${Units.bytes(input.binPendingBytes)} waiting in the safe bin",
            "It frees as each item reaches 7 days. Empty it any time.", 20, lessonId = Lessons.SAFE_BIN.id)
        if (input.freedLast30Days >= 500 * Units.MB) out += Insight(InsightKind.CLEANED, "You freed ${Units.bytes(input.freedLast30Days)} this month",
            "Share it, or keep going.", 15)

        return out.sortedByDescending { it.priority }
    }
}

/** Plain names for tracked folders, so "Android/media/com.whatsapp" reads as "WhatsApp media". */
object FolderNames {
    private val volume = Regex("^/storage/(emulated/\\d+|[^/]+)(/|$)")
    private val appDir = Regex("^Android/(media|data|obb)/([^/]+)$")

    /** The path inside its drive, like "Android/media/com.whatsapp". */
    fun relative(path: String) = path.replace(volume, "").trimStart('/')

    fun name(path: String, labels: Map<String, String>): String {
        val rel = relative(path)
        appDir.find(rel)?.let { m ->
            val pkg = m.groupValues[2]
            val app = labels[pkg] ?: pkg
            return when (m.groupValues[1]) { "media" -> "$app media"; "data" -> "$app files"; else -> "$app game data" }
        }
        return rel.substringAfterLast('/').ifBlank { "Phone storage" }
    }
}
