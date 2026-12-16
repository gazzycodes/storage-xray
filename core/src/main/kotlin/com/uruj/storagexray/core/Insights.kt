package com.uruj.storagexray.core

enum class InsightKind { FORECAST, GROWER, REFILLER, JUMP, UNUSED_APP, ONLY_GROWS, WEEKDAY, NEW_APP, BIN_PENDING, CLEANED, BIG_CACHE, BIG_APP, NEARLY_FULL, WATCHING, PAUSED }

/** How sure a card is. Measured cards show plain numbers from Android; the others say so on the card. */
enum class Confidence(val tag: String?) {
    MEASURED(null),
    /** A projection, like the full-by date. */
    ESTIMATE("Estimate"),
    /** A pattern read from history that could have another cause. The card says what else it could be. */
    LIKELY("Likely"),
}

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
    val confidence: Confidence = Confidence.MEASURED,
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
    /** Apps with a drop whose week is still running, from either bucket. */
    val watching: Map<String, RefillReport> = emptyMap(),
    /** When the last background snapshot ran, or 0 if none yet. */
    val lastBackground: Long = 0,
    /** When Storage X-ray took its first snapshot. */
    val firstSnapshot: Long = 0,
)

object InsightEngine {
    /** Snapshots run every 6 hours; a day without one means they are being stopped. */
    const val PAUSED_AFTER_MS = 24 * Units.HOUR_MS
    private val WEEKDAYS = listOf("Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays", "Sundays")

    private fun daysText(d: Double?) = d?.let { if (it < 1) "within a day" else "within ${kotlin.math.ceil(it).toInt()} days" } ?: "soon"

    /** The body of a "grew this week" card: which part grew, measured, and what that part is. */
    fun growerText(c: Change, label: String, refill: RefillReport?): Pair<String, Confidence> {
        val tip = KnownApps.tip(c.key)
        val main = c.mainPart
        if (main == "data" && tip?.cacheInData != null) {
            return "Mostly its ${tip.cacheInData}, which $label keeps inside its data, so Android counts it as data, not cache (${c.parts()}). " +
                "A cache limit in $label caps it." to Confidence.MEASURED
        }
        if (main == "data" && refill?.bucket == RefillBucket.DATA && refill.isRefiller) {
            return "${c.parts()}. Its data dropped and grew back before, so this is likely a cache it keeps in its data." to Confidence.LIKELY
        }
        val what = when (main) {
            "cache" -> "Cache is safe to clear, but it often comes back."
            "app" -> "An update, or game data it downloaded, made the app part bigger."
            else -> "Data is what the app saved: downloads, chats, offline files, and any cache it keeps there."
        }
        return "${c.parts()}. $what" to Confidence.MEASURED
    }

    data class RefillText(val title: String, val body: String, val bytes: Long, val confidence: Confidence)

    /** Says which bucket came back and how sure that is. Only a confirmed cache-in-data app gets a firm data card. */
    fun refillText(r: RefillReport, pkg: String, label: String): RefillText {
        val days = daysText(r.typicalDays)
        val last = r.lastDrop
        val dropped = last?.let { it.sizeBefore - it.sizeAfterClear } ?: 0
        val times = if (r.refills >= 2) " ${r.refills} times" else ""
        if (r.bucket == RefillBucket.CACHE) return RefillText("Clearing $label doesn't last",
            "Its cache came back$times $days after it was cleared. A limit inside the app works better.", dropped, Confidence.MEASURED)
        val known = KnownApps.tip(pkg)?.cacheInData
        if (known != null) return RefillText("Clearing $label doesn't last",
            "$label keeps its $known inside its data. That dropped by ${Units.bytes(dropped)} and was back$times $days. " +
                "Lower the cache limit in $label instead of clearing it.", dropped, Confidence.MEASURED)
        return RefillText("$label's data grows back after it drops",
            "Its data dropped by ${Units.bytes(dropped)} and grew back$times $days. That pattern usually means a cache the app keeps in its data. " +
                "If you deleted downloads or chats on purpose, ignore this.", dropped, Confidence.LIKELY)
    }

    private fun nearlyFull(s: Snapshot) = s.totalBytes > 0 && s.usedBytes * 100 / s.totalBytes >= 85

    fun ago(t: Long, now: Long): String = when (val d = ((now - t) / Units.DAY_MS).toInt()) {
        0 -> "today"; 1 -> "yesterday"; else -> "$d days ago"
    }

    /** Shown while a drop's week runs, so the app never looks as if it forgot. */
    fun watchText(r: RefillReport, pkg: String, label: String, now: Long): RefillText? {
        val e = r.pending ?: return null
        val dropped = e.sizeBefore - e.sizeAfterClear
        val pct = (r.pendingBack * 100).toInt()
        val what = when {
            r.bucket == RefillBucket.CACHE -> "Its cache"
            KnownApps.tip(pkg)?.cacheInData != null -> "Its ${KnownApps.tip(pkg)!!.cacheInData} (kept in its data)"
            else -> "Its data"
        }
        val maybe = if (r.bucket == RefillBucket.DATA && KnownApps.tip(pkg)?.cacheInData == null) " If you deleted downloads or chats on purpose, this only shows whether they came back." else ""
        val left = ((Refill.WINDOW_MS - (now - e.clearedAt)) / Units.DAY_MS).toInt().coerceAtLeast(0)
        return RefillText("Watching $label for a refill",
            "$what dropped by ${Units.bytes(dropped)} ${ago(e.clearedAt, now)}. It's back to $pct% of that so far. " +
                "If it returns within a week, clearing it doesn't last.${if (left > 0) " $left days of watching left." else ""}$maybe",
            dropped, Confidence.MEASURED)
    }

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
                    lessonId = Lessons.FORECAST.id, confidence = if (f.alreadyFull) Confidence.MEASURED else Confidence.ESTIMATE)
            }
            // Steady but nearly full is not good news: the nearly-full card below says it instead.
            is ForecastResult.Steady -> if (h.size >= Forecast.MIN_POINTS && !nearlyFull(latest)) out += Insight(InsightKind.FORECAST,
                "Not filling up", "Used space has been steady over the last two weeks.", 10, lessonId = Lessons.FORECAST.id)
            is ForecastResult.NotEnoughData -> {}
        }

        val week = Growth.recentAppChanges(h, 7 * Units.DAY_MS)
        week.filter { !it.isNew && it.delta >= 100 * Units.MB }.take(3).forEachIndexed { i, c ->
            val g = growerText(c, label(c.key), input.refills[c.key])
            out += Insight(InsightKind.GROWER, "${label(c.key)} grew ${Units.delta(c.delta)} this week",
                g.first, 80 - i * 5, pkg = c.key, bytes = c.delta,
                lessonId = if (c.mainPart == "cache") Lessons.CACHE.id else Lessons.DATA.id, confidence = g.second)
        }
        // "New" comes from Android's own install date, never from an app missing in an older snapshot.
        latest.apps.values.filter { a -> input.installedAt[a.pkg]?.let { it >= input.now - 7 * Units.DAY_MS } == true && a.total >= 200 * Units.MB }
            .sortedByDescending { it.total }.take(2).map { Change(it.pkg, 0, it.total, isNew = true) }.forEach { c ->
            out += Insight(InsightKind.NEW_APP, "${label(c.key)} is new and takes ${Units.bytes(c.after)}",
                "Installed in the last week.", 40, pkg = c.key, bytes = c.after)
        }

        for ((pkg, r) in input.refills) {
            if (!r.isRefiller) continue
            val t = refillText(r, pkg, label(pkg))
            out += Insight(InsightKind.REFILLER, t.title, t.body, 75, pkg = pkg, bytes = t.bytes,
                lessonId = Lessons.REFILL.id, confidence = t.confidence)
        }

        for ((pkg, r) in input.watching) {
            if (out.any { it.kind == InsightKind.REFILLER && it.pkg == pkg }) continue
            val t = watchText(r, pkg, label(pkg), input.now) ?: continue
            out += Insight(InsightKind.WATCHING, t.title, t.body, 42, pkg = pkg, bytes = t.bytes, lessonId = Lessons.REFILL.id)
        }

        // Growth and refills need snapshots between visits. Say so when the background ones stopped.
        if (input.firstSnapshot > 0 && input.now - input.firstSnapshot > PAUSED_AFTER_MS &&
            input.now - input.lastBackground > PAUSED_AFTER_MS) {
            out += Insight(InsightKind.PAUSED, "Background snapshots have stopped",
                (if (input.lastBackground > 0) "The last one ran ${ago(input.lastBackground, input.now)}. " else "None has run yet. ") +
                    "Android may be pausing Storage X-ray in the background, so growth and refills between your visits are missed. " +
                    "Tap here for App info, then set its battery use to Unrestricted.", 95)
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
                "Your phone fills up most on ${WEEKDAYS[top]}", "About ${Units.bytes(wd[top])} on a typical ${WEEKDAYS[top].dropLast(1)}.", 30,
                confidence = Confidence.LIKELY)
        }

        // These need only the latest snapshot, so a fresh install has something to show on day one.
        val named = out.mapNotNull { it.pkg }.toMutableSet()
        if (out.none { it.kind == InsightKind.FORECAST && it.title != "Not filling up" } && latest.totalBytes > 0) {
            val pct = (latest.usedBytes * 100 / latest.totalBytes).toInt()
            if (pct >= 85) out += Insight(InsightKind.NEARLY_FULL, "Your phone is $pct% full",
                "Only ${Units.bytes(latest.freeBytes)} is free. Phones slow down and updates fail when space runs low.", 90,
                lessonId = Lessons.FORECAST.id)
        }
        latest.apps.values.filter { it.cacheBytes >= 300 * Units.MB && it.pkg !in named }
            .sortedByDescending { it.cacheBytes }.take(2).forEachIndexed { i, a ->
                named += a.pkg
                out += Insight(InsightKind.BIG_CACHE, "${label(a.pkg)} holds ${Units.bytes(a.cacheBytes)} of cache",
                    "Cache is safe to clear, and Android trims it on its own when space runs low. It often comes back, so I'll tell you if it refills.", 35 - i * 2,
                    pkg = a.pkg, bytes = a.cacheBytes, lessonId = Lessons.CACHE.id)
            }
        latest.apps.values.maxByOrNull { it.total }?.takeIf { it.total >= 1024 * Units.MB && it.pkg !in named }?.let { a ->
                val share = if (latest.usedBytes > 0) (a.total * 100 / latest.usedBytes).toInt() else 0
                out += Insight(InsightKind.BIG_APP, "${label(a.pkg)} is your biggest app",
                    "It takes ${Units.bytes(a.total)}${if (share >= 1) ", about $share% of what you use" else ""}. Mostly its ${if (a.dataBytes >= a.appBytes) (KnownApps.tip(a.pkg)?.cacheInData?.let { "data, including its $it" } ?: "data") else "app"}.", 25,
                    pkg = a.pkg, bytes = a.total, lessonId = Lessons.DATA.id)
            }

        if (input.binPendingBytes > 0) out += Insight(InsightKind.BIN_PENDING, "${Units.bytes(input.binPendingBytes)} waiting in the safe bin",
            "It frees as each item's time in the bin runs out. Empty it any time.", 20, lessonId = Lessons.SAFE_BIN.id)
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
        return rel.substringAfterLast('/').ifBlank { if (onSdCard(path)) "SD card" else "Phone storage" }
    }

    private fun onSdCard(path: String) = path.startsWith("/storage/") && !path.startsWith("/storage/emulated/") && !path.startsWith("/storage/self/")

    /** A second line for a folder row that says where it sits and never just repeats its name. */
    fun where(path: String, name: String): String {
        val rel = relative(path)
        val drive = if (onSdCard(path)) "SD card" else "phone storage"
        if (rel.isBlank()) return "whole $drive"
        val parent = rel.substringBeforeLast('/', "")
        return when {
            appDir.matches(rel) -> rel
            parent.isBlank() -> "in $drive"
            rel.endsWith("/$name") -> "in $parent"
            else -> rel
        }
    }
}
