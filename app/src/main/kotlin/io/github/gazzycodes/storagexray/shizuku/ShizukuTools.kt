package io.github.gazzycodes.storagexray.shizuku

import android.os.Build
import android.os.Environment
import io.github.gazzycodes.storagexray.shizuku.ShizukuShell.q

/** Storage jobs that need Shizuku. */
object ShizukuTools {
    private val root get() = Environment.getExternalStorageDirectory().absolutePath

    /** Sizes of every app's folder in Android/data and Android/obb, which normal apps can't open on Android 11+. */
    suspend fun privateFolderSizes(): Map<String, Long> {
        val r = ShizukuShell.run("du -sk ${q("$root/Android/data")}/* ${q("$root/Android/obb")}/* 2>/dev/null", timeoutSec = 120)
        if (r.out.isBlank()) return emptyMap()
        return r.out.lines().mapNotNull { line ->
            val tab = line.indexOf('\t').takeIf { it > 0 } ?: line.indexOf(' ').takeIf { it > 0 } ?: return@mapNotNull null
            val kb = line.substring(0, tab).trim().toLongOrNull() ?: return@mapNotNull null
            line.substring(tab + 1).trim() to kb * 1024
        }.toMap()
    }

    /** True when this Android version can clear a single app's cache from the shell. */
    val canClearOneApp get() = Build.VERSION.SDK_INT >= 34

    /** Clears one app's cache, internal and external. Returns an error message, or null when it worked. */
    suspend fun clearCache(pkg: String): String? {
        val ext = "$root/Android/data/$pkg/cache"
        val r = if (canClearOneApp) ShizukuShell.run("pm clear --cache-only ${q(pkg)}; rm -rf ${q(ext)}/* 2>/dev/null; true")
        else ShizukuShell.run("rm -rf ${q(ext)}/* 2>/dev/null; true")
        return if (r.code < 0) r.err.ifBlank { "Shizuku stopped" } else if (r.out.contains("Exception") || r.err.contains("Exception")) r.err.ifBlank { r.out } else null
    }

    /** Asks Android to clear caches of every app until there is plenty of free space. */
    suspend fun clearAllCaches(): String? {
        val r = ShizukuShell.run("pm trim-caches 999G", timeoutSec = 180)
        return if (r.ok) null else r.err.ifBlank { "Android refused (code ${r.code})" }
    }

    /** Deletes a folder that normal apps can't reach, only inside Android/data or Android/obb. */
    suspend fun deletePrivateFolder(path: String): String? {
        val okRoot = path.startsWith("$root/Android/data/") || path.startsWith("$root/Android/obb/")
        if (!okRoot || path.contains("/../") || path.count { it == '/' } < root.count { it == '/' } + 3) return "Not an app folder"
        val r = ShizukuShell.run("rm -rf ${q(path)}")
        return if (r.ok) null else r.err.ifBlank { "Couldn't delete" }
    }
}
