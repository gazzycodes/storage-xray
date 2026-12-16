package com.uruj.storagexray.work

import android.content.Context
import com.uruj.storagexray.bin.SafeBin
import com.uruj.storagexray.core.Budgets
import com.uruj.storagexray.core.Candidate
import com.uruj.storagexray.core.Classifier
import com.uruj.storagexray.core.Forecast
import com.uruj.storagexray.core.ForecastResult
import com.uruj.storagexray.core.Growth
import com.uruj.storagexray.core.RuleAction
import com.uruj.storagexray.core.RuleEngine
import com.uruj.storagexray.core.Safety
import com.uruj.storagexray.core.Snapshot
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.data.Db
import com.uruj.storagexray.data.Prefs
import com.uruj.storagexray.scan.FileScanner
import com.uruj.storagexray.scan.Perms
import com.uruj.storagexray.scan.ScanResult
import com.uruj.storagexray.scan.Snapshotter
import com.uruj.storagexray.scan.Volumes
import java.util.Calendar
import java.util.TimeZone

/** Background jobs shared by the periodic worker and the app: snapshot, rules, bin expiry, alerts, digest. */
object Engine {
    const val WALK_EVERY_MS = 12 * Units.HOUR_MS
    /** Workers get 10 minutes; leave room for the snapshot, rules and bin after the walk. */
    const val WALK_LIMIT_MS = 5 * 60_000L

    data class RuleRun(val ruleId: Long, val name: String, val count: Int, val bytes: Long, val notifyOnly: Boolean, val binIds: List<Long> = emptyList())

    /** Takes a snapshot, walking the files too when it's been a while. Returns the scan if one ran. */
    suspend fun backgroundSnapshot(ctx: Context, now: Long = System.currentTimeMillis()): ScanResult? {
        val prefs = Prefs(ctx)
        val perms = Perms.state(ctx)
        var walkError: String? = null
        // The folder walk is the slow part. If it fails or runs long, still save the app sizes:
        // a missing snapshot hides growth and refills, a missing folder walk only delays folder history.
        val scan = if (perms.allFiles && now - prefs.lastWalkAt >= WALK_EVERY_MS) {
            try {
                kotlinx.coroutines.withTimeoutOrNull(WALK_LIMIT_MS) { FileScanner().scan(Volumes.list(ctx)) }
                    ?.also { prefs.lastWalkAt = now; prefs.lastScanAt = now }
                    ?: null.also { walkError = "Folder walk took too long, so only app sizes were saved" }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                walkError = "Folder walk failed: ${e.message ?: e}".take(200); null
            }
        } else null
        Snapshotter(ctx).take("background", scan, now)
        walkError?.let { prefs.lastSnapshotError = it }
        return scan
    }

    /** Runs every switched-on rule over a scan. Binning rules move files; the rest only count. */
    fun runRules(ctx: Context, scan: ScanResult, now: Long = System.currentTimeMillis(), onlyId: Long? = null, dryRun: Boolean = false): List<RuleRun> {
        val db = Db.get(ctx)
        val bin = SafeBin(ctx)
        val rows = db.rules().filter { (onlyId == null && it.rule.enabled) || it.rule.id == onlyId }
        if (rows.isEmpty()) return emptyList()
        val rels = scan.files.map { it to Volumes.relative(it.path, scan.volumes) }
        val classes = rels.map { (f, r) -> Triple(f, r, Classifier.classify(r)) }
        val out = mutableListOf<RuleRun>()
        for (row in rows) {
            val r = row.rule
            val hits = classes.filter { (f, rel, c) -> !rel.startsWith("Android/data") && !rel.startsWith("Android/obb") && RuleEngine.matches(r, rel, f, c, now) }
                .map { it.first }
            val bytes = hits.sumOf { it.size }
            if (dryRun) { out += RuleRun(r.id, r.name, hits.size, bytes, true); continue }
            if (r.action == RuleAction.BIN && hits.isNotEmpty()) {
                val res = bin.move(hits.map { Candidate(it, Safety.CHECK, r.name) }, r.name, now)
                db.markRuleRun(r.id, now, res.moved, res.bytes)
                out += RuleRun(r.id, r.name, res.moved, res.bytes, false, res.ids)
            } else {
                db.markRuleRun(r.id, now, hits.size, bytes)
                out += RuleRun(r.id, r.name, hits.size, bytes, r.action == RuleAction.NOTIFY)
            }
        }
        return out
    }

    /** Bin expiry, budgets, the forecast warning and the Sunday digest. Safe to call often. */
    fun maintenance(ctx: Context, now: Long = System.currentTimeMillis()) {
        val db = Db.get(ctx)
        val prefs = Prefs(ctx)
        val bin = SafeBin(ctx)
        bin.recover(now)
        bin.purgeExpired(now)

        val history = db.history(now - 30 * Units.DAY_MS, withFolders = true)
        val latest = history.lastOrNull() ?: return
        val labels = db.appMeta().mapValues { it.value.label }

        // Budgets.
        for (b in db.budgets()) {
            val current = if (b.isApp) latest.apps[b.key]?.total else latest.folders[b.key]
            if (current == null) continue
            val c = Budgets.check(b, current, now)
            if (c.alertNow) {
                val name = if (b.isApp) labels[b.key] ?: b.key else b.key.substringAfterLast('/')
                Notifier.show(ctx, ("b" + b.key).hashCode(), Notifier.ALERTS, "$name is over its budget",
                    "It takes ${Units.bytes(current)}, over the ${Units.bytes(b.limit)} you set.",
                    if (b.isApp) "app/${b.key}" else "folder")
                db.markBudget(b.key, true, now)
            } else if (c.nowOver != b.over) db.markBudget(b.key, c.nowOver, null)
        }

        // Forecast: warn when the phone will be full within two weeks, at most every three days.
        if (prefs.forecastAlerts && now - prefs.lastForecastAlert >= 3 * Units.DAY_MS) {
            val f = Forecast.forecast(history)
            if (f is ForecastResult.FillingUp) {
                val days = ((f.fullAt - now) / Units.DAY_MS).coerceAtLeast(0)
                if (days <= 14) {
                    val top = Growth.recentAppChanges(history, 7 * Units.DAY_MS).firstOrNull { it.delta > 0 }
                    val why = top?.let { " ${labels[it.key] ?: it.key} grew the most this week." } ?: ""
                    Notifier.show(ctx, 2001, Notifier.ALERTS, if (f.alreadyFull) "Your phone is nearly full" else "Phone full in about $days days",
                        "Used space grows ${Units.bytes(f.perDay)} a day.$why", "home")
                    prefs.lastForecastAlert = now
                }
            }
        }

        // Weekly digest on Sunday from 6 pm.
        if (prefs.weeklyDigest) {
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val week = (now + TimeZone.getDefault().getOffset(now)) / (7 * Units.DAY_MS)
            if (cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY && cal.get(Calendar.HOUR_OF_DAY) >= 18 && prefs.lastDigestWeek != week) {
                digest(history, labels, now)?.let { (title, text) -> Notifier.show(ctx, 3001, Notifier.DIGEST, title, text, "home") }
                prefs.lastDigestWeek = week
            }
        }
    }

    fun digest(history: List<Snapshot>, labels: Map<String, String>, now: Long): Pair<String, String>? {
        val latest = history.lastOrNull() ?: return null
        val base = Growth.baseline(history, now - 7 * Units.DAY_MS) ?: return null
        if (base.time == latest.time) return null
        val used = latest.usedBytes - base.usedBytes
        val top = Growth.recentAppChanges(history, latest.time - base.time).filter { !it.isNew && it.delta > 20 * Units.MB }.take(3)
        val title = if (used >= 0) "This week your phone gained ${Units.bytes(used)}" else "This week you freed ${Units.bytes(-used)}"
        val text = if (top.isEmpty()) "Nothing grew much. ${Units.bytes(latest.freeBytes)} is free."
        else "Grew most: " + top.joinToString(", ") { "${labels[it.key] ?: it.key} ${Units.delta(it.delta)}" } + ". ${Units.bytes(latest.freeBytes)} free."
        return title to text
    }

    fun notifyRules(ctx: Context, runs: List<RuleRun>) {
        if (!Prefs(ctx).rulesNotify) return
        val moved = runs.filter { !it.notifyOnly && it.count > 0 }
        val found = runs.filter { it.notifyOnly && it.count > 0 }
        if (moved.isNotEmpty()) {
            val bytes = moved.sumOf { it.bytes }
            Notifier.show(ctx, 4001, Notifier.RULES, "Rules moved ${Units.bytes(bytes)} to the safe bin",
                moved.joinToString("\n") { "${it.name}: ${Units.count(it.count, "file")}" } + "\nYou can restore anything for ${Prefs(ctx).binKeepDays} days.", "bin")
        }
        if (found.isNotEmpty()) Notifier.show(ctx, 4002, Notifier.RULES, "Your rules found files to look at",
            found.joinToString("\n") { "${it.name}: ${Units.count(it.count, "file")}, ${Units.bytes(it.bytes)}" }, "rules")
    }
}
