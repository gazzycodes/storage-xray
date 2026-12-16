package com.uruj.storagexray.scan

import android.content.Context
import com.uruj.storagexray.core.AppSize
import com.uruj.storagexray.core.Snapshot
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.data.Db
import com.uruj.storagexray.data.Prefs
import java.util.TimeZone

/**
 * Takes one snapshot of the phone: free space, every app's size (with usage access) and the size of
 * tracked folders (with a fresh file scan). The history of these snapshots is what lets the app say
 * what grew, when, and how fast.
 */
class Snapshotter(private val ctx: Context) {
    private val db = Db.get(ctx)
    private val prefs = Prefs(ctx)

    /** Folders worth tracking over time: up to 3 levels deep and at least 5 MB, plus each drive's root,
     *  plus every folder that has a budget, however deep or small, so its budget can warn. */
    fun trackedFolders(scan: ScanResult): Map<String, Long> {
        val out = HashMap<String, Long>()
        val budgeted = runCatching { db.budgets().filter { !it.isApp }.map { it.key }.toSet() }.getOrDefault(emptySet())
        for (p in budgeted) scan.folderSizes[p]?.let { out[p] = it }
        for (v in scan.volumes) {
            for ((path, size) in scan.folderSizes) {
                if (path != v.root && !path.startsWith(v.root + "/")) continue
                val depth = if (path == v.root) 0 else path.removePrefix(v.root + "/").count { it == '/' } + 1
                if (depth == 0 || (depth <= 3 && size >= 5 * Units.MB)) out[path] = size
            }
        }
        return out
    }

    fun take(reason: String, scan: ScanResult?, now: Long = System.currentTimeMillis()): Snapshot {
        prefs.lastSnapshotAttempt = now
        val perms = Perms.state(ctx)
        val totals = AppStats.totals(ctx, perms.usageAccess)
        val apps = if (perms.usageAccess) AppStats.apps(ctx, withSizes = true) else AppStats.apps(ctx, withSizes = false)
        val sizes: Map<String, AppSize> = apps.mapNotNull { it.size }.filter { it.total > 0 }.associateBy { it.pkg }
        val total = if (totals.totalBytes > 0) totals.totalBytes else scan?.volumes?.firstOrNull { it.primary }?.totalBytes ?: 0
        val free = if (totals.totalBytes > 0) totals.freeBytes else scan?.volumes?.firstOrNull { it.primary }?.freeBytes ?: 0
        val snap = Snapshot(now, total, free, sizes, scan?.let { trackedFolders(it) } ?: emptyMap())
        db.insertSnapshot(snap, reason)
        // A failed package query returns almost nothing; don't record that as every app being removed.
        if (apps.size >= 10) db.upsertApps(apps.associate { it.pkg to it.label }, now)
        db.thin(now, TimeZone.getDefault().getOffset(now).toLong())
        prefs.lastSnapshotError = ""
        return snap
    }
}
