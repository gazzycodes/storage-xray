package com.uruj.storagexray.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.uruj.storagexray.core.AppSize
import com.uruj.storagexray.core.BinItem
import com.uruj.storagexray.core.Budget
import com.uruj.storagexray.core.Point
import com.uruj.storagexray.core.Rule
import com.uruj.storagexray.core.RuleAction
import com.uruj.storagexray.core.RuleTarget
import com.uruj.storagexray.core.SentFilter
import com.uruj.storagexray.core.Snapshot
import com.uruj.storagexray.core.Units

/** Something that happened, shown on the timeline: a cleanup, an install, a restore, a rule run. */
data class TimelineEvent(val id: Long, val time: Long, val kind: String, val title: String, val bytes: Long, val pkg: String?)

/** A change made through Shizuku, with the shell command that undoes it. */
data class PowerChange(val id: Long, val time: Long, val kind: String, val target: String, val description: String, val undo: String, val undone: Boolean)

data class AppMeta(val pkg: String, val label: String, val firstSeen: Long, val lastSeen: Long, val removedAt: Long)

/**
 * The app's own database: the storage history, the safe bin, budgets, rules and the Power Pack log.
 * Plain SQLite, so it has no code generation step. Every write is short; reads happen off the main thread.
 */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "xray.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) = createSchema(db)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    /** Raw access for the transfer file, which copies whole tables. */
    fun raw(): SQLiteDatabase = writableDatabase

    companion object {
        @Volatile private var instance: Db? = null
        fun get(ctx: Context): Db = instance ?: synchronized(this) { instance ?: Db(ctx.applicationContext).also { instance = it } }

        /** Every table this database holds, in an order where nothing points to a table still to come. */
        val TABLES = listOf("snapshots", "app_sizes", "folder_sizes", "apps", "events", "bin", "budgets", "rules", "photo_prints", "powerlog")

        fun createSchema(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE snapshots(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, total INTEGER NOT NULL, free INTEGER NOT NULL, reason TEXT)")
        db.execSQL("CREATE INDEX snap_time ON snapshots(time)")
        db.execSQL("CREATE TABLE app_sizes(snap INTEGER NOT NULL, pkg TEXT NOT NULL, app INTEGER, data INTEGER, cache INTEGER)")
        db.execSQL("CREATE INDEX app_sizes_snap ON app_sizes(snap)")
        db.execSQL("CREATE INDEX app_sizes_pkg ON app_sizes(pkg, snap)")
        db.execSQL("CREATE TABLE folder_sizes(snap INTEGER NOT NULL, path TEXT NOT NULL, bytes INTEGER)")
        db.execSQL("CREATE INDEX folder_sizes_snap ON folder_sizes(snap)")
        db.execSQL("CREATE INDEX folder_sizes_path ON folder_sizes(path, snap)")
        db.execSQL("CREATE TABLE apps(pkg TEXT PRIMARY KEY, label TEXT, first_seen INTEGER, last_seen INTEGER, removed_at INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, kind TEXT, title TEXT, bytes INTEGER, pkg TEXT)")
        db.execSQL("CREATE INDEX events_time ON events(time)")
        db.execSQL("CREATE TABLE bin(id INTEGER PRIMARY KEY AUTOINCREMENT, original TEXT, binpath TEXT, size INTEGER, binned_at INTEGER, expires_at INTEGER, source TEXT, is_folder INTEGER, state INTEGER DEFAULT 0, done_at INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE budgets(key TEXT PRIMARY KEY, is_app INTEGER, limit_bytes INTEGER, last_alert INTEGER DEFAULT 0, over INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE rules(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, target TEXT, folder TEXT, older_days INTEGER, min_bytes INTEGER, sent TEXT, action TEXT, enabled INTEGER, last_run INTEGER DEFAULT 0, last_count INTEGER DEFAULT 0, last_bytes INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE photo_prints(path TEXT PRIMARY KEY, size INTEGER, modified INTEGER, hash INTEGER, sharp REAL, camera INTEGER)")
        db.execSQL("CREATE TABLE powerlog(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, kind TEXT, target TEXT, description TEXT, undo TEXT, undone INTEGER DEFAULT 0)")
        }
    }

    // ---- snapshots ----

    fun insertSnapshot(s: Snapshot, reason: String): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = db.insert("snapshots", null, ContentValues().apply {
                put("time", s.time); put("total", s.totalBytes); put("free", s.freeBytes); put("reason", reason)
            })
            val a = db.compileStatement("INSERT INTO app_sizes(snap,pkg,app,data,cache) VALUES(?,?,?,?,?)")
            for (x in s.apps.values) {
                a.bindLong(1, id); a.bindString(2, x.pkg); a.bindLong(3, x.appBytes); a.bindLong(4, x.dataBytes); a.bindLong(5, x.cacheBytes)
                a.executeInsert(); a.clearBindings()
            }
            val f = db.compileStatement("INSERT INTO folder_sizes(snap,path,bytes) VALUES(?,?,?)")
            for ((p, b) in s.folders) {
                f.bindLong(1, id); f.bindString(2, p); f.bindLong(3, b); f.executeInsert(); f.clearBindings()
            }
            db.setTransactionSuccessful()
            return id
        } finally { db.endTransaction() }
    }

    fun latestSnapshotTime(): Long = readableDatabase.rawQuery("SELECT MAX(time) FROM snapshots", null).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
    }

    /** When a snapshot with this reason last ran, or 0. */
    fun lastSnapshotAt(reason: String): Long = readableDatabase.rawQuery("SELECT MAX(time) FROM snapshots WHERE reason=?", arrayOf(reason)).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
    }

    /** When the first snapshot still kept was taken, or 0. */
    fun firstSnapshotAt(): Long = readableDatabase.rawQuery("SELECT MIN(time) FROM snapshots", null).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
    }

    fun snapshotCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM snapshots", null).use { it.moveToFirst(); it.getInt(0) }

    /** Snapshots since [since], with apps and folders filled in. */
    fun history(since: Long = 0, withFolders: Boolean = true): List<Snapshot> {
        val db = readableDatabase
        val snaps = LinkedHashMap<Long, Triple<Long, Long, Long>>()
        db.rawQuery("SELECT id,time,total,free FROM snapshots WHERE time>=? ORDER BY time", arrayOf(since.toString())).use {
            while (it.moveToNext()) snaps[it.getLong(0)] = Triple(it.getLong(1), it.getLong(2), it.getLong(3))
        }
        if (snaps.isEmpty()) return emptyList()
        val minId = snaps.keys.min()
        val apps = HashMap<Long, HashMap<String, AppSize>>()
        db.rawQuery("SELECT snap,pkg,app,data,cache FROM app_sizes WHERE snap>=?", arrayOf(minId.toString())).use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                if (id !in snaps) continue
                apps.getOrPut(id) { HashMap() }[it.getString(1)] = AppSize(it.getString(1), it.getLong(2), it.getLong(3), it.getLong(4))
            }
        }
        val folders = HashMap<Long, HashMap<String, Long>>()
        if (withFolders) db.rawQuery("SELECT snap,path,bytes FROM folder_sizes WHERE snap>=?", arrayOf(minId.toString())).use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                if (id !in snaps) continue
                folders.getOrPut(id) { HashMap() }[it.getString(1)] = it.getLong(2)
            }
        }
        return snaps.map { (id, t) -> Snapshot(t.first, t.second, t.third, apps[id] ?: emptyMap(), folders[id] ?: emptyMap()) }
    }

    /** Used space over time (time, used bytes). */
    fun usedSeries(since: Long = 0): List<Point> =
        readableDatabase.rawQuery("SELECT time,total-free FROM snapshots WHERE time>=? ORDER BY time", arrayOf(since.toString())).use {
            buildList { while (it.moveToNext()) add(Point(it.getLong(0), it.getLong(1))) }
        }

    /** One app's history: (time, app, data, cache). */
    fun appSeries(pkg: String, since: Long = 0): List<Pair<Long, AppSize>> =
        readableDatabase.rawQuery(
            "SELECT s.time,a.app,a.data,a.cache FROM app_sizes a JOIN snapshots s ON s.id=a.snap WHERE a.pkg=? AND s.time>=? ORDER BY s.time",
            arrayOf(pkg, since.toString())
        ).use { buildList { while (it.moveToNext()) add(it.getLong(0) to AppSize(pkg, it.getLong(1), it.getLong(2), it.getLong(3))) } }

    /** Every app's cache series, for the refill detector. */
    fun allCacheSeries(since: Long): Map<String, List<Point>> {
        val out = HashMap<String, MutableList<Point>>()
        readableDatabase.rawQuery(
            "SELECT a.pkg,s.time,a.cache FROM app_sizes a JOIN snapshots s ON s.id=a.snap WHERE s.time>=? ORDER BY s.time",
            arrayOf(since.toString())
        ).use { while (it.moveToNext()) out.getOrPut(it.getString(0)) { mutableListOf() } += Point(it.getLong(1), it.getLong(2)) }
        return out
    }

    /** Each app's data without its cache, over time. Apps like Spotify keep their cache in here. */
    fun allDataSeries(since: Long): Map<String, List<Point>> {
        val out = HashMap<String, MutableList<Point>>()
        readableDatabase.rawQuery(
            "SELECT a.pkg,s.time,MAX(a.data-a.cache,0) FROM app_sizes a JOIN snapshots s ON s.id=a.snap WHERE s.time>=? ORDER BY s.time",
            arrayOf(since.toString())
        ).use { while (it.moveToNext()) out.getOrPut(it.getString(0)) { mutableListOf() } += Point(it.getLong(1), it.getLong(2)) }
        return out
    }

    fun folderSeries(path: String, since: Long = 0): List<Point> =
        readableDatabase.rawQuery(
            "SELECT s.time,f.bytes FROM folder_sizes f JOIN snapshots s ON s.id=f.snap WHERE f.path=? AND s.time>=? ORDER BY s.time",
            arrayOf(path, since.toString())
        ).use { buildList { while (it.moveToNext()) add(Point(it.getLong(0), it.getLong(1))) } }

    /**
     * Keeps every snapshot from the last 30 days, then the last one of each day up to a year,
     * then the last one of each week. Keeps the database under about 10 MB a year.
     */
    fun thin(now: Long, zoneOffsetMs: Long) {
        val db = writableDatabase
        val rows = mutableListOf<Triple<Long, Long, Boolean>>()
        // Keep the day's last snapshot that has app sizes, so a day never thins down to one taken without usage access.
        db.rawQuery("SELECT s.id,s.time,EXISTS(SELECT 1 FROM app_sizes a WHERE a.snap=s.id) FROM snapshots s WHERE s.time<? ORDER BY s.time",
            arrayOf((now - 30 * Units.DAY_MS).toString())).use {
            while (it.moveToNext()) rows += Triple(it.getLong(0), it.getLong(1), it.getInt(2) == 1)
        }
        val keep = HashSet<Long>()
        rows.groupBy { (_, t, _) ->
            val day = Math.floorDiv(t + zoneOffsetMs, Units.DAY_MS)
            if (t < now - 365 * Units.DAY_MS) "w" + Math.floorDiv(day, 7L) else "d$day"
        }.values.forEach { g -> keep += (g.lastOrNull { it.third } ?: g.last()).first }
        val drop = rows.map { it.first }.filter { it !in keep }
        if (drop.isEmpty()) return
        db.beginTransaction()
        try {
            for (chunk in drop.chunked(200)) {
                val ids = chunk.joinToString(",")
                db.execSQL("DELETE FROM app_sizes WHERE snap IN ($ids)")
                db.execSQL("DELETE FROM folder_sizes WHERE snap IN ($ids)")
                db.execSQL("DELETE FROM snapshots WHERE id IN ($ids)")
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    // ---- apps ----

    fun upsertApps(labels: Map<String, String>, now: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val known = HashMap<String, Long>()
            db.rawQuery("SELECT pkg,removed_at FROM apps", null).use { while (it.moveToNext()) known[it.getString(0)] = it.getLong(1) }
            for ((pkg, label) in labels) {
                if (pkg in known) {
                    db.execSQL("UPDATE apps SET label=?, last_seen=?, removed_at=0 WHERE pkg=?", arrayOf(label, now, pkg))
                    if (known[pkg]!! > 0) insertEvent(db, now, "reinstall", "$label installed again", 0, pkg)
                } else {
                    db.execSQL("INSERT INTO apps(pkg,label,first_seen,last_seen) VALUES(?,?,?,?)", arrayOf(pkg, label, now, now))
                    if (known.isNotEmpty()) insertEvent(db, now, "install", "$label installed", 0, pkg)
                }
            }
            for ((pkg, removed) in known) if (pkg !in labels && removed == 0L) {
                db.execSQL("UPDATE apps SET removed_at=? WHERE pkg=?", arrayOf(now, pkg))
                val label = db.rawQuery("SELECT label FROM apps WHERE pkg=?", arrayOf(pkg)).use { if (it.moveToFirst()) it.getString(0) else pkg }
                insertEvent(db, now, "uninstall", "$label removed", 0, pkg)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun appMeta(): Map<String, AppMeta> = readableDatabase.rawQuery("SELECT pkg,label,first_seen,last_seen,removed_at FROM apps", null).use {
        buildMap { while (it.moveToNext()) put(it.getString(0), AppMeta(it.getString(0), it.getString(1), it.getLong(2), it.getLong(3), it.getLong(4))) }
    }

    // ---- events ----

    private fun insertEvent(db: SQLiteDatabase, time: Long, kind: String, title: String, bytes: Long, pkg: String?) {
        db.insert("events", null, ContentValues().apply {
            put("time", time); put("kind", kind); put("title", title); put("bytes", bytes); put("pkg", pkg)
        })
    }

    fun addEvent(time: Long, kind: String, title: String, bytes: Long = 0, pkg: String? = null) = insertEvent(writableDatabase, time, kind, title, bytes, pkg)

    fun events(since: Long = 0, limit: Int = 300): List<TimelineEvent> =
        readableDatabase.rawQuery("SELECT id,time,kind,title,bytes,pkg FROM events WHERE time>=? ORDER BY time DESC LIMIT $limit", arrayOf(since.toString())).use {
            buildList { while (it.moveToNext()) add(TimelineEvent(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3), it.getLong(4), it.getString(5))) }
        }

    // ---- safe bin ----

    /** Reserves an id for a bin entry, so the bin file name can include it before the move happens. */
    fun reserveBin(original: String, size: Long, now: Long, expires: Long, source: String, isFolder: Boolean): Long =
        writableDatabase.insert("bin", null, ContentValues().apply {
            put("original", original); put("binpath", ""); put("size", size); put("binned_at", now); put("expires_at", expires)
            put("source", source); put("is_folder", if (isFolder) 1 else 0); put("state", -1)
        })

    fun confirmBin(id: Long, binPath: String) { writableDatabase.execSQL("UPDATE bin SET binpath=?, state=0 WHERE id=?", arrayOf(binPath, id)) }
    fun dropBinRow(id: Long) { writableDatabase.execSQL("DELETE FROM bin WHERE id=?", arrayOf(id)) }
    /** Rows left in the reserved state by a crash mid-move. */
    fun pendingBinRows(): List<Pair<Long, String>> = readableDatabase.rawQuery("SELECT id,original FROM bin WHERE state=-1", null).use {
        buildList { while (it.moveToNext()) add(it.getLong(0) to it.getString(1)) }
    }

    fun binItems(): List<BinItem> = readableDatabase.rawQuery(
        "SELECT id,original,binpath,size,binned_at,expires_at,source,is_folder FROM bin WHERE state=0 ORDER BY binned_at DESC", null
    ).use { buildList { while (it.moveToNext()) add(BinItem(it.getLong(0), it.getString(1), it.getString(2), it.getLong(3), it.getLong(4), it.getLong(5), it.getString(6), it.getInt(7) == 1)) } }

    /** state 1 = restored, 2 = emptied. */
    fun closeBin(id: Long, state: Int, now: Long) { writableDatabase.execSQL("UPDATE bin SET state=?, done_at=? WHERE id=?", arrayOf(state, now, id)) }

    fun freedSince(since: Long): Long = readableDatabase.rawQuery("SELECT COALESCE(SUM(size),0) FROM bin WHERE state=2 AND done_at>=?", arrayOf(since.toString())).use {
        it.moveToFirst(); it.getLong(0)
    }

    fun binnedSince(since: Long): Long = readableDatabase.rawQuery("SELECT COALESCE(SUM(size),0) FROM bin WHERE state IN (0,2) AND binned_at>=?", arrayOf(since.toString())).use {
        it.moveToFirst(); it.getLong(0)
    }

    // ---- budgets ----

    fun budgets(): List<Budget> = readableDatabase.rawQuery("SELECT key,is_app,limit_bytes,last_alert,over FROM budgets", null).use {
        buildList { while (it.moveToNext()) add(Budget(it.getString(0), it.getInt(1) == 1, it.getLong(2), it.getLong(3), it.getInt(4) == 1)) }
    }

    fun setBudget(key: String, isApp: Boolean, limit: Long?) {
        if (limit == null) writableDatabase.execSQL("DELETE FROM budgets WHERE key=?", arrayOf(key))
        else writableDatabase.execSQL("INSERT OR REPLACE INTO budgets(key,is_app,limit_bytes,last_alert,over) VALUES(?,?,?,0,0)", arrayOf(key, if (isApp) 1 else 0, limit))
    }

    fun markBudget(key: String, over: Boolean, alertedAt: Long?) {
        if (alertedAt != null) writableDatabase.execSQL("UPDATE budgets SET over=?, last_alert=? WHERE key=?", arrayOf(if (over) 1 else 0, alertedAt, key))
        else writableDatabase.execSQL("UPDATE budgets SET over=? WHERE key=?", arrayOf(if (over) 1 else 0, key))
    }

    // ---- rules ----

    data class RuleRow(val rule: Rule, val lastRun: Long, val lastCount: Int, val lastBytes: Long)

    fun rules(): List<RuleRow> = readableDatabase.rawQuery(
        "SELECT id,name,target,folder,older_days,min_bytes,sent,action,enabled,last_run,last_count,last_bytes FROM rules ORDER BY id", null
    ).use {
        buildList {
            while (it.moveToNext()) {
                val target = runCatching { RuleTarget.valueOf(it.getString(2)) }.getOrNull() ?: continue
                add(RuleRow(Rule(it.getLong(0), it.getString(1), target, it.getString(3) ?: "", it.getInt(4), it.getLong(5),
                    runCatching { SentFilter.valueOf(it.getString(6)) }.getOrDefault(SentFilter.ANY),
                    runCatching { RuleAction.valueOf(it.getString(7)) }.getOrDefault(RuleAction.NOTIFY),
                    it.getInt(8) == 1), it.getLong(9), it.getInt(10), it.getLong(11)))
            }
        }
    }

    fun saveRule(r: Rule): Long {
        val cv = ContentValues().apply {
            put("name", r.name); put("target", r.target.name); put("folder", r.folder); put("older_days", r.olderThanDays)
            put("min_bytes", r.minBytes); put("sent", r.sent.name); put("action", r.action.name); put("enabled", if (r.enabled) 1 else 0)
        }
        return if (r.id == 0L) writableDatabase.insert("rules", null, cv) else { writableDatabase.update("rules", cv, "id=?", arrayOf(r.id.toString())); r.id }
    }

    fun deleteRule(id: Long) { writableDatabase.execSQL("DELETE FROM rules WHERE id=?", arrayOf(id)) }
    fun markRuleRun(id: Long, time: Long, count: Int, bytes: Long) {
        writableDatabase.execSQL("UPDATE rules SET last_run=?, last_count=?, last_bytes=? WHERE id=?", arrayOf(time, count, bytes, id))
    }

    // ---- photo fingerprints (cache, so photos are only analysed once) ----

    data class PrintRow(val size: Long, val modified: Long, val hash: Long, val sharp: Double, val camera: Boolean)

    fun prints(): Map<String, PrintRow> = readableDatabase.rawQuery("SELECT path,size,modified,hash,sharp,camera FROM photo_prints", null).use {
        val m = HashMap<String, PrintRow>(it.count * 2)
        while (it.moveToNext()) m[it.getString(0)] = PrintRow(it.getLong(1), it.getLong(2), it.getLong(3), it.getDouble(4), it.getInt(5) == 1)
        m
    }

    fun savePrints(rows: List<Pair<String, PrintRow>>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val st = db.compileStatement("INSERT OR REPLACE INTO photo_prints(path,size,modified,hash,sharp,camera) VALUES(?,?,?,?,?,?)")
            for ((p, r) in rows) {
                st.bindString(1, p); st.bindLong(2, r.size); st.bindLong(3, r.modified); st.bindLong(4, r.hash); st.bindDouble(5, r.sharp)
                st.bindLong(6, if (r.camera) 1 else 0); st.executeInsert(); st.clearBindings()
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun forgetPrints(paths: Collection<String>) {
        val db = writableDatabase
        for (p in paths) db.execSQL("DELETE FROM photo_prints WHERE path=?", arrayOf(p))
    }

    // ---- Power Pack log ----

    fun logPower(time: Long, kind: String, target: String, description: String, undo: String): Long =
        writableDatabase.insert("powerlog", null, ContentValues().apply {
            put("time", time); put("kind", kind); put("target", target); put("description", description); put("undo", undo)
        })

    fun powerLog(): List<PowerChange> = readableDatabase.rawQuery("SELECT id,time,kind,target,description,undo,undone FROM powerlog ORDER BY time DESC LIMIT 200", null).use {
        buildList { while (it.moveToNext()) add(PowerChange(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getInt(6) == 1)) }
    }

    fun markUndone(id: Long) { writableDatabase.execSQL("UPDATE powerlog SET undone=1 WHERE id=?", arrayOf(id)) }

    /** Wipes the history only (keeps the bin, rules and budgets), for "Start history again". */
    fun clearHistory() {
        val db = writableDatabase
        db.execSQL("DELETE FROM app_sizes"); db.execSQL("DELETE FROM folder_sizes"); db.execSQL("DELETE FROM snapshots"); db.execSQL("DELETE FROM events")
    }

}
