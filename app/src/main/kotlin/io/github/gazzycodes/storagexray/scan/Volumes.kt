package io.github.gazzycodes.storagexray.scan

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File

/** A storage drive: internal storage, an SD card or a USB drive. */
data class Volume(
    val root: String,
    val label: String,
    val primary: Boolean,
    val removable: Boolean,
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0)
}

object Volumes {
    /** Mounted drives the app can see. The first is always internal storage. */
    fun list(ctx: Context): List<Volume> {
        val sm = ctx.getSystemService(StorageManager::class.java)
        val out = mutableListOf<Volume>()
        val primaryRoot = Environment.getExternalStorageDirectory().absolutePath
        out += make(primaryRoot, "Internal storage", primary = true, removable = false)
        // Every mounted drive gets an app folder in Android/data, which tells us its root path on all versions.
        val dirs = runCatching { ctx.getExternalFilesDirs(null).filterNotNull() }.getOrDefault(emptyList())
        for (d in dirs) {
            val root = d.absolutePath.substringBefore("/Android/data", "")
            if (root.isEmpty() || root == primaryRoot) continue
            val sv = runCatching { sm.getStorageVolume(File(root)) }.getOrNull()
            val label = sv?.getDescription(ctx) ?: "SD card"
            out += make(root, label, primary = false, removable = sv?.isRemovable ?: true)
        }
        return out.filter { it.totalBytes > 0 }
    }

    private fun make(root: String, label: String, primary: Boolean, removable: Boolean): Volume {
        val st = runCatching { StatFs(root) }.getOrNull()
        return Volume(root, label, primary, removable, st?.totalBytes ?: 0, st?.availableBytes ?: 0)
    }

    /** The drive a path is on, or null. */
    fun of(path: String, vols: List<Volume>): Volume? = vols.filter { path == it.root || path.startsWith(it.root + "/") }.maxByOrNull { it.root.length }

    fun relative(path: String, vols: List<Volume>): String {
        val v = of(path, vols) ?: return path.trimStart('/')
        return path.removePrefix(v.root).trimStart('/')
    }
}
