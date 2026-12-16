package io.github.gazzycodes.storagexray.data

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
}
