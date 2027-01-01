package com.uruj.storagexray.bin

import android.content.Context
import android.media.MediaScannerConnection
import com.uruj.storagexray.core.BinItem
import com.uruj.storagexray.core.BinMath
import com.uruj.storagexray.core.Candidate
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.data.Db
import com.uruj.storagexray.data.Prefs
import com.uruj.storagexray.scan.FileScanner
import com.uruj.storagexray.scan.Perms
import com.uruj.storagexray.scan.Volumes
import java.io.File

data class BinResult(val moved: Int, val bytes: Long, val failed: List<String>, val ids: List<Long> = emptyList())

/**
 * The 7-day safe bin. Files are renamed into a hidden folder on the same drive, so moving is instant and
 * uses no extra space, and nothing is really deleted until the item expires or the user empties it.
 * The bin folder lives outside the app's own folder, so it survives an uninstall.
 *
 * Every move first writes a "reserved" row, then renames, then confirms the row. A crash between the
 * steps is repaired by [recover] on the next start.
 */
class SafeBin(private val ctx: Context) {
    private val db = Db.get(ctx)
    private val prefs = Prefs(ctx)

    companion object {
        /** One lock for every bin change in the process, so a worker's rules and the screen never race. */
        /** Held by every bin change, and by a transfer while it swaps the bin table. */
        val LOCK = Any()

        /** Paths the bin never takes: a drive root, the Android folder, and apps' private folders. */
        fun isProtected(path: String, vols: List<com.uruj.storagexray.scan.Volume>): Boolean {
            val v = Volumes.of(path, vols) ?: return true
            val rel = path.removePrefix(v.root).trimStart('/')
            return rel.isEmpty() || rel.equals("Android", true) ||
                rel.startsWith("Android/data", true) || rel.startsWith("Android/obb", true)
        }
    }

    /** True when the bin's drive is there and readable, so a missing file really is gone. */
    private fun canSee(path: String): Boolean = Perms.allFiles(ctx) && Volumes.of(path, Volumes.list(ctx)) != null

    fun binDirFor(path: String): File? {
        val vol = Volumes.of(path, Volumes.list(ctx)) ?: return null
        val dir = File(vol.root, FileScanner.BIN_DIR)
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return dir.takeIf { it.isDirectory }
    }

    fun move(items: List<Candidate>, source: String, now: Long = System.currentTimeMillis()): BinResult = synchronized(LOCK) {
        val vols = Volumes.list(ctx)
        val keepMs = prefs.binKeepDays.coerceIn(1, 30) * Units.DAY_MS
        var moved = 0; var bytes = 0L
        val failed = mutableListOf<String>()
        val scanned = mutableListOf<String>()
        val ids = mutableListOf<Long>()
        for (c in items) {
            val src = File(c.file.path)
            if (!src.exists()) { failed += c.file.path; continue }
            if (c.file.path.contains("/${FileScanner.BIN_DIR}/")) { failed += c.file.path; continue }
            if (isProtected(c.file.path, vols)) { failed += c.file.path; continue }
            val dir = binDirFor(c.file.path)
            if (dir == null) { failed += c.file.path; continue }
            val size = if (c.isFolder) src.walkTopDown().filter { it.isFile }.sumOf { it.length() } else src.length()
            val id = db.reserveBin(c.file.path, size, now, BinMath.expiry(now, keepMs), source, c.isFolder)
            val dest = File(dir, BinMath.binName(id, src.name))
            if (src.renameTo(dest)) {
                db.confirmBin(id, dest.absolutePath)
                moved++; bytes += size; ids += id
                scanned += c.file.path
            } else {
                db.dropBinRow(id)
                failed += c.file.path
            }
        }
        if (moved > 0) db.addEvent(now, "binned", "Moved $moved ${if (moved == 1) "item" else "items"} to the safe bin ($source)", bytes)
        rescan(scanned)
        BinResult(moved, bytes, failed, ids)
    }

    /** Puts an item back where it was. Never overwrites: a clash gets " (restored)" in its name. */
    fun restore(item: BinItem, now: Long = System.currentTimeMillis()): String? = synchronized(LOCK) {
        val src = File(item.binPath)
        if (!src.exists()) { if (canSee(item.binPath)) db.closeBin(item.id, 2, now); return null }
        val target = BinMath.restoreTarget(item.originalPath, { File(it).exists() }, item.isFolder)
        File(target).parentFile?.mkdirs()
        if (!src.renameTo(File(target))) return null
        db.closeBin(item.id, 1, now)
        db.addEvent(now, "restored", "Restored ${target.substringAfterLast('/')}", item.size)
        rescan(listOf(target))
        target
    }

    /** Deletes for good. Returns bytes freed. */
    fun purge(items: List<BinItem>, now: Long = System.currentTimeMillis()): Long = synchronized(LOCK) {
        var freed = 0L
        for (it in items) {
            val f = File(it.binPath)
            // A drive that's out or access that was taken away hides the file: leave the row for later.
            if (!canSee(it.binPath)) continue
            if (!f.exists()) { db.closeBin(it.id, 2, now); continue } // removed by hand; nothing freed by us
            val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
            if (ok) { db.closeBin(it.id, 2, now); freed += it.size }
        }
        if (freed > 0) {
            prefs.totalFreed += freed
            db.addEvent(now, "freed", "Freed ${Units.bytes(freed)} from the safe bin", freed)
        }
        freed
    }

    fun purgeExpired(now: Long = System.currentTimeMillis()): Long = purge(BinMath.expired(db.binItems(), now), now)

    fun items(): List<BinItem> = db.binItems()

    /** Repairs half-finished moves and forgets items the user deleted from the bin folder by hand. */
    fun recover(now: Long = System.currentTimeMillis()) = synchronized(LOCK) {
        if (!Perms.allFiles(ctx)) return@synchronized
        for ((id, original) in db.pendingBinRows()) {
            val dir = binDirFor(original)
            val found = dir?.listFiles()?.firstOrNull { it.name.startsWith("${id}__") }
            when {
                found != null -> db.confirmBin(id, found.absolutePath)
                else -> db.dropBinRow(id)
            }
        }
        for (item in db.binItems()) if (canSee(item.binPath) && !File(item.binPath).exists()) db.closeBin(item.id, 2, now)
    }

    private fun rescan(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching { MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null, null) }
    }
}
