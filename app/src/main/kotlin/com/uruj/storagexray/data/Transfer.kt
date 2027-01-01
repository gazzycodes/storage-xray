package com.uruj.storagexray.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Environment
import com.uruj.storagexray.bin.SafeBin
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * A transfer file holds everything the app has recorded: the whole database (history, safe bin,
 * rules, budgets, photo checks, Power log) and the settings. It moves the app's data to another
 * install, such as from the old app id to the URUJ Labs one, and doubles as a backup.
 *
 * Saving only reads the database. Bringing a file in happens in one transaction, so a damaged file
 * or a failure part way leaves this app exactly as it was, and the same file is never brought in twice.
 */
object Transfer {
    const val FORMAT = 1
    const val MOVE_FILE = "storage-xray-transfer.sxr"
    /** The app's id before it moved to URUJ Labs. */
    const val OLD_PACKAGE = "com.uruj.storagexray"

    fun folder(): File = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Storage X-ray")

    /** Transfer files in the folder, newest first. */
    fun files(): List<File> = folder().listFiles()?.filter { it.isFile && it.name.endsWith(".sxr") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    data class Manifest(
        val format: Int, val transferId: String, val fromPackage: String, val fromVersion: Long, val createdAt: Long,
        val counts: Map<String, Long>, val binItems: Int, val binBytes: Long, val firstSnapshot: Long, val lastSnapshot: Long,
    ) {
        fun toJson(): String = JSONObject().apply {
            put("format", format); put("transferId", transferId); put("fromPackage", fromPackage); put("fromVersion", fromVersion)
            put("createdAt", createdAt); put("binItems", binItems); put("binBytes", binBytes)
            put("firstSnapshot", firstSnapshot); put("lastSnapshot", lastSnapshot)
            put("counts", JSONObject().apply { counts.forEach { (k, v) -> put(k, v) } })
        }.toString(2)

        companion object {
            fun parse(s: String): Manifest {
                val o = JSONObject(s)
                val c = o.getJSONObject("counts")
                return Manifest(o.getInt("format"), o.getString("transferId"), o.getString("fromPackage"), o.getLong("fromVersion"), o.getLong("createdAt"),
                    c.keys().asSequence().associateWith { c.getLong(it) }, o.optInt("binItems"), o.optLong("binBytes"),
                    o.optLong("firstSnapshot"), o.optLong("lastSnapshot"))
            }
        }
    }

    sealed interface Result {
        /** [counts] is what came in, table by table; [keptOwn] is how many of this app's own rows were kept alongside. */
        data class Done(val manifest: Manifest, val counts: Map<String, Long>, val keptOwn: Long) : Result
        data class Already(val at: Long) : Result
        data class Failed(val reason: String) : Result
    }

    // ---- saving ----

    /** Writes a transfer file to [target] and reads it back. Throws with a plain reason if anything fails. */
    fun export(ctx: Context, target: File, now: Long = System.currentTimeMillis()): Manifest {
        val src = Db.get(ctx).raw()
        val tmp = File(ctx.cacheDir, "transfer-out.db").also { deleteDb(it) }
        val counts = LinkedHashMap<String, Long>()
        val out = SQLiteDatabase.openOrCreateDatabase(tmp, null)
        try {
            Db.createSchema(out)
            out.beginTransaction()
            // One consistent read of every table: nothing can write between the first table and the last.
            src.beginTransactionNonExclusive()
            try {
                for (t in Db.TABLES) counts[t] = copyRows(src.rawQuery("SELECT * FROM $t", null), out, t)
                out.setTransactionSuccessful()
            } finally { src.endTransaction(); out.endTransaction() }
        } finally { out.close() }

        val check = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY)
        val (binItems, binBytes) = check.rawQuery("SELECT COUNT(*), COALESCE(SUM(size),0) FROM bin WHERE state=0", null).use { it.moveToFirst(); it.getInt(0) to it.getLong(1) }
        val (first, last) = check.rawQuery("SELECT COALESCE(MIN(time),0), COALESCE(MAX(time),0) FROM snapshots", null).use { it.moveToFirst(); it.getLong(0) to it.getLong(1) }
        check.close()

        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode }.getOrDefault(0)
        val m = Manifest(FORMAT, UUID.randomUUID().toString(), ctx.packageName, version, now, counts, binItems, binBytes, first, last)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        ZipOutputStream(part.outputStream().buffered()).use { z ->
            z.putNextEntry(ZipEntry("manifest.json")); z.write(m.toJson().toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("prefs.json")); z.write(prefsToJson(Prefs(ctx).dump()).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("xray.db")); tmp.inputStream().use { it.copyTo(z) }; z.closeEntry()
        }
        deleteDb(tmp)
        if (target.exists() && !target.delete()) { part.delete(); error("Couldn't replace the old transfer file") }
        if (!part.renameTo(target)) { part.delete(); error("Couldn't save the transfer file") }
        val back = readManifest(target) ?: error("The transfer file didn't read back")
        check(back.transferId == m.transferId && back.counts == m.counts) { "The transfer file didn't read back the same" }
        return m
    }

    fun readManifest(file: File): Manifest? = runCatching {
        ZipFile(file).use { z -> z.getEntry("manifest.json")?.let { e -> Manifest.parse(z.getInputStream(e).bufferedReader().readText()) } }
    }.getOrNull()

    // ---- bringing in ----

    fun import(ctx: Context, file: File, now: Long = System.currentTimeMillis()): Result {
        val prefs = Prefs(ctx)
        val m = readManifest(file) ?: return Result.Failed("This isn't a Storage X-ray transfer file, or it's damaged.")
        if (m.format > FORMAT) return Result.Failed("This file was saved by a newer Storage X-ray. Update this app first.")
        if (m.transferId == prefs.importedTransferId) return Result.Already(prefs.importedAt)
        val tmp = File(ctx.cacheDir, "transfer-in.db").also { deleteDb(it) }
        var settings: Map<String, Any?> = emptyMap()
        try {
            ZipFile(file).use { z ->
                val db = z.getEntry("xray.db") ?: return Result.Failed("The file has no data in it.")
                z.getInputStream(db).use { input -> tmp.outputStream().use { input.copyTo(it) } }
                settings = z.getEntry("prefs.json")?.let { prefsFromJson(z.getInputStream(it).bufferedReader().readText()) } ?: emptyMap()
            }
        } catch (e: Exception) {
            deleteDb(tmp); return Result.Failed("The file is damaged: ${e.message ?: e.javaClass.simpleName}")
        }
        var src: SQLiteDatabase? = null
        return try {
            src = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY)
            val ok = src.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
            if (!ok) return Result.Failed("The data inside the file is damaged.")
            for (t in Db.TABLES) if (count(src, t) != (m.counts[t] ?: -1)) return Result.Failed("The file doesn't match its own contents list ($t).")

            val dst = Db.get(ctx).raw()
            val came = LinkedHashMap<String, Long>()
            var kept = 0L
            synchronized(SafeBin.LOCK) {
                dst.beginTransaction()
                try {
                    val newest = src.rawQuery("SELECT COALESCE(MAX(time),0) FROM snapshots", null).use { it.moveToFirst(); it.getLong(0) }
                    val own = OwnRows.read(dst, newest)
                    for (t in Db.TABLES) dst.delete(t, null, null)
                    runCatching { dst.execSQL("DELETE FROM sqlite_sequence") }
                    for (t in Db.TABLES) {
                        came[t] = copyRows(src.rawQuery("SELECT * FROM $t", null), dst, t)
                        check(came[t] == m.counts[t]) { "$t came in short" }
                    }
                    kept = own.writeBack(dst)
                    for (t in Db.TABLES) check(count(dst, t) >= (m.counts[t] ?: 0)) { "$t is missing rows after bringing it in" }
                    dst.setTransactionSuccessful()
                } finally { dst.endTransaction() }
            }
            prefs.restore(settings)
            prefs.importedTransferId = m.transferId
            prefs.importedAt = now
            prefs.onboarded = true
            Result.Done(m, came, kept)
        } catch (e: Exception) {
            Result.Failed("Nothing was changed. ${e.message ?: e.javaClass.simpleName}")
        } finally {
            src?.close(); deleteDb(tmp)
        }
    }

    /** True while the app with the old id is still on the phone. */
    fun oldAppInstalled(ctx: Context): Boolean = ctx.packageName != OLD_PACKAGE &&
        runCatching { ctx.packageManager.getPackageInfo(OLD_PACKAGE, 0); true }.getOrDefault(false)

    /**
     * Once the old app is gone, the move's own transfer file has done its job: remove it, and the
     * folder if nothing else is in it. Backups the person saved themselves are left alone.
     */
    fun cleanUpAfterMove(ctx: Context): Boolean {
        val id = Prefs(ctx).importedTransferId
        if (id.isEmpty() || oldAppInstalled(ctx)) return false
        var removed = false
        for (f in files()) if (readManifest(f)?.let { it.transferId == id && it.fromPackage == OLD_PACKAGE } == true) removed = f.delete() || removed
        folder().takeIf { it.isDirectory && it.list()?.isEmpty() == true }?.delete()
        return removed
    }

    // ---- helpers ----

    /** Copies every row of [c] into [table] of [dst], leaving out [skip] columns. Returns the count. */
    internal fun copyRows(c: Cursor, dst: SQLiteDatabase, table: String, skip: Set<String> = emptySet()): Long = c.use {
        val cols = c.columnNames.withIndex().filter { it.value !in skip }
        if (cols.isEmpty()) return 0
        val st = dst.compileStatement("INSERT INTO $table(${cols.joinToString(",") { it.value }}) VALUES(${cols.joinToString(",") { "?" }})")
        var n = 0L
        while (c.moveToNext()) {
            st.clearBindings()
            cols.forEachIndexed { pos, (i, _) ->
                val b = pos + 1
                when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> st.bindNull(b)
                    Cursor.FIELD_TYPE_INTEGER -> st.bindLong(b, c.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> st.bindDouble(b, c.getDouble(i))
                    Cursor.FIELD_TYPE_BLOB -> st.bindBlob(b, c.getBlob(i))
                    else -> st.bindString(b, c.getString(i))
                }
            }
            st.executeInsert(); n++
        }
        st.close()
        n
    }

    private fun count(db: SQLiteDatabase, t: String): Long = db.rawQuery("SELECT COUNT(*) FROM $t", null).use { it.moveToFirst(); it.getLong(0) }

    private fun deleteDb(f: File) { for (s in listOf("", "-journal", "-wal", "-shm")) File(f.path + s).delete() }

    internal fun prefsToJson(m: Map<String, Any?>): String {
        val o = JSONObject()
        for ((k, v) in m) when (v) {
            is Boolean -> o.put(k, JSONObject().put("t", "b").put("v", v))
            is Int -> o.put(k, JSONObject().put("t", "i").put("v", v))
            is Long -> o.put(k, JSONObject().put("t", "l").put("v", v))
            is Float -> o.put(k, JSONObject().put("t", "f").put("v", v.toDouble()))
            is String -> o.put(k, JSONObject().put("t", "s").put("v", v))
            is Set<*> -> o.put(k, JSONObject().put("t", "ss").put("v", JSONArray(v.filterIsInstance<String>())))
        }
        return o.toString(2)
    }

    internal fun prefsFromJson(s: String): Map<String, Any?> {
        val o = JSONObject(s)
        return o.keys().asSequence().associateWith { k ->
            val e = o.getJSONObject(k)
            when (e.getString("t")) {
                "b" -> e.getBoolean("v"); "i" -> e.getInt("v"); "l" -> e.getLong("v"); "f" -> e.getDouble("v").toFloat(); "s" -> e.getString("v")
                "ss" -> e.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                else -> null
            }
        }
    }

    /**
     * What this app recorded itself before the file came in, and keeps: newer snapshots, newer events,
     * its own safe bin items and Power log, and rules, budgets and photo checks the file doesn't have.
     */
    private class OwnRows(
        val snaps: List<Pair<Long, ContentValuesRow>>, val appSizes: Map<Long, List<ContentValuesRow>>, val folderSizes: Map<Long, List<ContentValuesRow>>,
        val events: List<ContentValuesRow>, val bin: List<ContentValuesRow>, val powerlog: List<ContentValuesRow>, val rules: List<ContentValuesRow>,
        val budgets: List<ContentValuesRow>, val apps: List<ContentValuesRow>, val prints: List<ContentValuesRow>,
    ) {
        fun writeBack(db: SQLiteDatabase): Long {
            var n = 0L
            for ((oldId, row) in snaps) {
                val id = row.insert(db, "snapshots")
                n++
                appSizes[oldId]?.forEach { it.with("snap", id).insert(db, "app_sizes"); n++ }
                folderSizes[oldId]?.forEach { it.with("snap", id).insert(db, "folder_sizes"); n++ }
            }
            val names = db.rawQuery("SELECT name FROM rules", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
            for (r in events) { r.insert(db, "events"); n++ }
            for (r in bin) { r.insert(db, "bin"); n++ }
            for (r in powerlog) { r.insert(db, "powerlog"); n++ }
            for (r in rules) if (r.values["name"] !in names) { r.insert(db, "rules"); n++ }
            for (r in budgets) if (r.insert(db, "budgets", ignore = true) > 0) n++
            for (r in apps) if (r.insert(db, "apps", ignore = true) > 0) n++
            for (r in prints) if (r.insert(db, "photo_prints", ignore = true) > 0) n++
            return n
        }

        companion object {
            fun read(db: SQLiteDatabase, newest: Long): OwnRows {
                val snaps = ContentValuesRow.read(db, "SELECT * FROM snapshots WHERE time>? ORDER BY time", arrayOf(newest.toString()))
                    .map { (it.values["id"] as Long) to it.without("id") }
                val ids = snaps.map { it.first }
                fun bySnap(t: String) = if (ids.isEmpty()) emptyMap() else
                    ContentValuesRow.read(db, "SELECT * FROM $t WHERE snap IN (${ids.joinToString(",")})", null).groupBy { it.values["snap"] as Long }
                return OwnRows(
                    snaps, bySnap("app_sizes"), bySnap("folder_sizes"),
                    ContentValuesRow.read(db, "SELECT * FROM events WHERE time>?", arrayOf(newest.toString())).map { it.without("id") },
                    ContentValuesRow.read(db, "SELECT * FROM bin WHERE state>=0", null).map { it.without("id") },
                    ContentValuesRow.read(db, "SELECT * FROM powerlog", null).map { it.without("id") },
                    ContentValuesRow.read(db, "SELECT * FROM rules", null).map { it.without("id") },
                    ContentValuesRow.read(db, "SELECT * FROM budgets", null),
                    ContentValuesRow.read(db, "SELECT * FROM apps", null),
                    ContentValuesRow.read(db, "SELECT * FROM photo_prints", null),
                )
            }
        }
    }

    /** One row held in memory, column name to value. */
    private class ContentValuesRow(val values: LinkedHashMap<String, Any?>) {
        fun without(col: String) = ContentValuesRow(LinkedHashMap(values).apply { remove(col) })
        fun with(col: String, v: Any?) = ContentValuesRow(LinkedHashMap(values).apply { put(col, v) })
        fun insert(db: SQLiteDatabase, table: String, ignore: Boolean = false): Long {
            val cv = android.content.ContentValues()
            for ((k, v) in values) when (v) {
                null -> cv.putNull(k); is Long -> cv.put(k, v); is Double -> cv.put(k, v); is ByteArray -> cv.put(k, v); else -> cv.put(k, v.toString())
            }
            return if (ignore) db.insertWithOnConflict(table, null, cv, SQLiteDatabase.CONFLICT_IGNORE) else db.insertOrThrow(table, null, cv)
        }

        companion object {
            fun read(db: SQLiteDatabase, sql: String, args: Array<String>?): List<ContentValuesRow> = db.rawQuery(sql, args).use { c ->
                val out = ArrayList<ContentValuesRow>()
                while (c.moveToNext()) {
                    val m = LinkedHashMap<String, Any?>()
                    for (i in 0 until c.columnCount) m[c.getColumnName(i)] = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                        else -> c.getString(i)
                    }
                    out += ContentValuesRow(m)
                }
                out
            }
        }
    }
}
