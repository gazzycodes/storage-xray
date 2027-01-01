package com.uruj.storagexray.data

import android.content.Context
import android.content.SharedPreferences

/** Small settings and flags. */
class Prefs(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("xray", Context.MODE_PRIVATE)

    /** DARK, LIGHT or GEEK. */
    var theme: String
        get() = p.getString("theme", "DARK") ?: "DARK"
        set(v) = p.edit().putString("theme", v).apply()

    var onboarded: Boolean
        get() = p.getBoolean("onboarded", false)
        set(v) = p.edit().putBoolean("onboarded", v).apply()

    var weeklyDigest: Boolean
        get() = p.getBoolean("weekly_digest", true)
        set(v) = p.edit().putBoolean("weekly_digest", v).apply()

    var lastDigestWeek: Long
        get() = p.getLong("last_digest_week", 0)
        set(v) = p.edit().putLong("last_digest_week", v).apply()

    var forecastAlerts: Boolean
        get() = p.getBoolean("forecast_alerts", true)
        set(v) = p.edit().putBoolean("forecast_alerts", v).apply()

    var lastForecastAlert: Long
        get() = p.getLong("last_forecast_alert", 0)
        set(v) = p.edit().putLong("last_forecast_alert", v).apply()

    var lastScanAt: Long
        get() = p.getLong("last_scan_at", 0)
        set(v) = p.edit().putLong("last_scan_at", v).apply()

    var lastSnapshotAttempt: Long
        get() = p.getLong("last_snapshot_attempt", 0)
        set(v) = p.edit().putLong("last_snapshot_attempt", v).apply()

    var lastSnapshotError: String
        get() = p.getString("last_snapshot_error", "") ?: ""
        set(v) = p.edit().putString("last_snapshot_error", v).apply()

    var binKeepDays: Int
        get() = p.getInt("bin_keep_days", 7).coerceIn(1, 30)
        set(v) = p.edit().putInt("bin_keep_days", v.coerceIn(1, 30)).apply()

    var showSystemApps: Boolean
        get() = p.getBoolean("show_system_apps", false)
        set(v) = p.edit().putBoolean("show_system_apps", v).apply()

    var lessonsRead: Set<String>
        get() = p.getStringSet("lessons_read", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("lessons_read", v).apply()

    var presetsSeeded: Boolean
        get() = p.getBoolean("presets_seeded", false)
        set(v) = p.edit().putBoolean("presets_seeded", v).apply()

    /** Pending density change: the value to go back to and when, in case the app dies before the user confirms. */
    var pendingDensityRevert: String
        get() = p.getString("density_revert", "") ?: ""
        set(v) = p.edit().putString("density_revert", v).apply()

    var totalFreed: Long
        get() = p.getLong("total_freed", 0)
        set(v) = p.edit().putLong("total_freed", v).apply()

    /** How many files the last full walk found, to show real progress on the next one. */
    var lastWalkFiles: Int
        get() = p.getInt("last_walk_files", 0)
        set(v) = p.edit().putInt("last_walk_files", v).apply()

    var lastWalkAt: Long
        get() = p.getLong("last_walk_at", 0)
        set(v) = p.edit().putLong("last_walk_at", v).apply()

    var shizukuMode: Boolean
        get() = p.getBoolean("shizuku_mode", false)
        set(v) = p.edit().putBoolean("shizuku_mode", v).apply()

    var lastBudgetCheck: Long
        get() = p.getLong("last_budget_check", 0)
        set(v) = p.edit().putLong("last_budget_check", v).apply()

    var rulesNotify: Boolean
        get() = p.getBoolean("rules_notify", true)
        set(v) = p.edit().putBoolean("rules_notify", v).apply()

    // ---- moving between app ids (com.uruj.storagexray to com.urujlabs.storagexray) ----

    /** Old app only: its data was handed to the new app, so it stays quiet and acts on nothing. */
    var handedOver: Boolean
        get() = p.getBoolean("handed_over", false)
        set(v) = p.edit().putBoolean("handed_over", v).commit().let { }

    /** The transfer file this app last brought in, so the same one is never brought in twice. */
    var importedTransferId: String
        get() = p.getString("imported_transfer_id", "") ?: ""
        set(v) = p.edit().putString("imported_transfer_id", v).commit().let { }

    var importedAt: Long
        get() = p.getLong("imported_at", 0)
        set(v) = p.edit().putLong("imported_at", v).apply()

    /** Every setting with its type, for a transfer file. */
    fun dump(): Map<String, Any?> = p.all

    /** Writes settings from a transfer file, except the ones that belong to this install. */
    fun restore(values: Map<String, Any?>) {
        val e = p.edit()
        for ((k, v) in values) {
            if (k in LOCAL_ONLY) continue
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is String -> e.putString(k, v)
                is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
        }
        e.commit()
    }

    companion object {
        /**
         * Settings that describe this install, not the person: whether onboarding ran, Shizuku access
         * (granted to each app separately), a pending screen-size undo, the move itself, and timers
         * that should start fresh.
         */
        val LOCAL_ONLY = setOf("onboarded", "shizuku_mode", "density_revert", "handed_over", "imported_transfer_id", "imported_at",
            "last_snapshot_attempt", "last_snapshot_error", "last_scan_at", "last_walk_at", "last_walk_files")
    }
}
