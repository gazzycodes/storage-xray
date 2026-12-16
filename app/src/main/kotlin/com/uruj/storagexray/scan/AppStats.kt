package com.uruj.storagexray.scan

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import android.os.storage.StorageManager
import com.uruj.storagexray.core.AppSize
import com.uruj.storagexray.core.Units

/** One installed app as the Apps screen shows it. */
data class AppInfo(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val updatedSystem: Boolean,
    val enabled: Boolean,
    val size: AppSize?,
    val installedAt: Long,
    val updatedAt: Long,
    val versionName: String,
    val versionCode: Long,
)

/** Phone-wide totals from Android's own storage figures (the same numbers as Settings). */
data class StorageTotals(
    val totalBytes: Long,
    val freeBytes: Long,
    /** Sums over all apps. Null without usage access. */
    val appBytes: Long?,
    val dataBytes: Long?,
    val cacheBytes: Long?,
    /** Shared storage by media type. Null without usage access. */
    val imageBytes: Long?,
    val videoBytes: Long?,
    val audioBytes: Long?,
    val sharedTotal: Long?,
)

object AppStats {
    /** Installed apps for this user, with their sizes when usage access is on. Never throws. */
    fun apps(ctx: Context, withSizes: Boolean): List<AppInfo> {
        val pm = ctx.packageManager
        val ssm = ctx.getSystemService(StorageStatsManager::class.java)
        val user = Process.myUserHandle()
        val pkgs = runCatching { pm.getInstalledPackages(0) }.getOrDefault(emptyList())
        return pkgs.mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            val size = if (withSizes) runCatching {
                val s = ssm.queryStatsForPackage(ai.storageUuid ?: StorageManager.UUID_DEFAULT, pi.packageName, user)
                AppSize(pi.packageName, s.appBytes, s.dataBytes, s.cacheBytes)
            }.getOrNull() else null
            AppInfo(
                pkg = pi.packageName,
                label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(pi.packageName).ifBlank { pi.packageName },
                system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                updatedSystem = ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0,
                enabled = ai.enabled,
                size = size,
                installedAt = pi.firstInstallTime,
                updatedAt = pi.lastUpdateTime,
                versionName = pi.versionName ?: "",
                versionCode = pi.longVersionCode,
            )
        }
    }

    /** Install times of apps the user installed (not preinstalled ones). Updates don't change these. */
    fun installTimes(ctx: Context): Map<String, Long> = runCatching {
        ctx.packageManager.getInstalledPackages(0).filter { pi ->
            val f = pi.applicationInfo?.flags ?: return@filter false
            f and ApplicationInfo.FLAG_SYSTEM == 0
        }.associate { it.packageName to it.firstInstallTime }
    }.getOrDefault(emptyMap())

    fun totals(ctx: Context, withStats: Boolean): StorageTotals {
        val ssm = ctx.getSystemService(StorageStatsManager::class.java)
        val uuid = StorageManager.UUID_DEFAULT
        val total = runCatching { ssm.getTotalBytes(uuid) }.getOrDefault(0L)
        val free = runCatching { ssm.getFreeBytes(uuid) }.getOrDefault(0L)
        if (!withStats) return StorageTotals(total, free, null, null, null, null, null, null, null)
        val user = Process.myUserHandle()
        val u = runCatching { ssm.queryStatsForUser(uuid, user) }.getOrNull()
        val e = runCatching { ssm.queryExternalStatsForUser(uuid, user) }.getOrNull()
        return StorageTotals(total, free, u?.appBytes, u?.dataBytes, u?.cacheBytes, e?.imageBytes, e?.videoBytes, e?.audioBytes, e?.totalBytes)
    }

    /** When each app was last opened, from usage stats (needs usage access). Only covers what Android still keeps. */
    fun lastUsed(ctx: Context): Map<String, Long> {
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val now = System.currentTimeMillis()
        return runCatching {
            usm.queryAndAggregateUsageStats(now - 365 * Units.DAY_MS, now).mapValues { it.value.lastTimeUsed }.filterValues { it > 0 }
        }.getOrDefault(emptyMap())
    }

    fun isInstalled(pm: PackageManager, pkg: String): Boolean =
        runCatching { pm.getPackageInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES); true }.getOrDefault(false)

    fun launchIntent(ctx: Context, pkg: String) = ctx.packageManager.getLaunchIntentForPackage(pkg)
}
