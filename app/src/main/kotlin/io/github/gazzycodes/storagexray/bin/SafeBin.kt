package io.github.gazzycodes.storagexray.bin

import android.content.Context
import android.media.MediaScannerConnection
import io.github.gazzycodes.storagexray.core.BinItem
import io.github.gazzycodes.storagexray.core.BinMath
import io.github.gazzycodes.storagexray.core.Candidate
import io.github.gazzycodes.storagexray.core.Units
import io.github.gazzycodes.storagexray.data.Db
import io.github.gazzycodes.storagexray.data.Prefs
import io.github.gazzycodes.storagexray.scan.FileScanner
import io.github.gazzycodes.storagexray.scan.Volumes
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

    fun binDirFor(path: String): File? {
        val vol = Volumes.of(path, Volumes.list(ctx)) ?: return null
        val dir = File(vol.root, FileScanner.BIN_DIR)
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return dir.takeIf { it.isDirectory }
    }

    fun move(items: List<Candidate>, source: String, now: Long = System.currentTimeMillis()): BinResult {
        val keepMs = prefs.binKeepDays.coerceIn(1, 30) * Units.DAY_MS
        var moved = 0; var bytes = 0L
        val failed = mutableListOf<String>()
        val scanned = mutableListOf<String>()
        val ids = mutableListOf<Long>()
        for (c in items) {
            val src = File(c.file.path)
            if (!src.exists()) { failed += c.file.path; continue }
            if (c.file.path.contains("/${FileScanner.BIN_DIR}/")) { failed += c.file.path; continue }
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
        return BinResult(moved, bytes, failed, ids)
    }

    /** Puts an item back where it was. Never overwrites: a clash gets " (restored)" in its name. */
    fun restore(item: BinItem, now: Long = System.currentTimeMillis()): String? {
        val src = File(item.binPath)
        if (!src.exists()) { db.closeBin(item.id, 2, now); return null }
        val target = BinMath.restoreTarget(item.originalPath, { File(it).exists() }, item.isFolder)
        File(target).parentFile?.mkdirs()
        if (!src.renameTo(File(target))) return null
        db.closeBin(item.id, 1, now)
        db.addEvent(now, "restored", "Restored ${target.substringAfterLast('/')}", item.size)
        rescan(listOf(target))
        return target
    }

    /** Deletes for good. Returns bytes freed. */
    fun purge(items: List<BinItem>, now: Long = System.currentTimeMillis()): Long {
        var freed = 0L
        for (it in items) {
            val f = File(it.binPath)
            val ok = !f.exists() || (if (f.isDirectory) f.deleteRecursively() else f.delete())
            if (ok) { db.closeBin(it.id, 2, now); freed += it.size }
        }
        if (freed > 0) {
            prefs.totalFreed += freed
            db.addEvent(now, "freed", "Freed ${Units.bytes(freed)} from the safe bin", freed)
        }
        return freed
    }

    fun purgeExpired(now: Long = System.currentTimeMillis()): Long = purge(BinMath.expired(db.binItems(), now), now)

    fun items(): List<BinItem> = db.binItems()

    /** Repairs half-finished moves and forgets items the user deleted from the bin folder by hand. */
    fun recover(now: Long = System.currentTimeMillis()) {
        for ((id, original) in db.pendingBinRows()) {
            val dir = binDirFor(original)
            val found = dir?.listFiles()?.firstOrNull { it.name.startsWith("${id}__") }
            when {
                found != null -> db.confirmBin(id, found.absolutePath)
                else -> db.dropBinRow(id)
            }
        }
        for (item in db.binItems()) if (!File(item.binPath).exists()) db.closeBin(item.id, 2, now)
    }

    private fun rescan(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching { MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null, null) }
    }
}
