package io.github.gazzycodes.storagexray.power

import android.content.Context
import io.github.gazzycodes.storagexray.data.Db
import io.github.gazzycodes.storagexray.data.PowerChange
import io.github.gazzycodes.storagexray.shizuku.ShizukuShell
import io.github.gazzycodes.storagexray.shizuku.ShizukuShell.q

/**
 * Phone tweaks through Shizuku. Every change is logged with the exact command that undoes it, and the
 * Power tab lists them with an Undo button. Nothing here needs root.
 */
class PowerPack(ctx: Context) {
    private val db = Db.get(ctx)

    data class Outcome(val ok: Boolean, val message: String, val logId: Long = 0)

    private suspend fun apply(kind: String, target: String, description: String, cmd: String, undo: String): Outcome {
        val r = ShizukuShell.run(cmd)
        val failed = !r.ok || r.out.contains("Failure") || r.out.contains("Error:") || r.err.contains("Exception")
        if (failed) return Outcome(false, r.err.ifBlank { r.out }.ifBlank { "Android refused this change" }.take(200))
        val id = db.logPower(System.currentTimeMillis(), kind, target, description, undo)
        return Outcome(true, description, id)
    }

    suspend fun undo(change: PowerChange): Outcome {
        if (change.undone) return Outcome(true, "Already undone")
        val r = ShizukuShell.run(change.undo)
        if (!r.ok) return Outcome(false, r.err.ifBlank { "Couldn't undo" })
        db.markUndone(change.id)
        return Outcome(true, "Undone: ${change.description}")
    }

    // ---- apps ----

    /** Turns an app off without removing it. Its data stays; it can't run until turned back on. */
    suspend fun freeze(pkg: String, label: String) =
        apply("freeze", pkg, "Froze $label", "pm disable-user --user 0 ${q(pkg)}", "pm enable --user 0 ${q(pkg)}")

    suspend fun unfreeze(pkg: String, label: String) =
        apply("unfreeze", pkg, "Turned $label back on", "pm enable --user 0 ${q(pkg)}", "pm disable-user --user 0 ${q(pkg)}")

    /** Removes a preinstalled app for this user only. The phone keeps a copy, so it can be brought back. */
    suspend fun uninstallForUser(pkg: String, label: String) =
        apply("debloat", pkg, "Removed $label for you", "pm uninstall -k --user 0 ${q(pkg)}", "cmd package install-existing --user 0 ${q(pkg)}")

    /** Puts an app in the restricted standby bucket, so it rarely runs in the background. */
    suspend fun autoSleep(pkg: String, label: String): Outcome {
        val before = ShizukuShell.run("am get-standby-bucket ${q(pkg)}").out.trim().toIntOrNull()
        val back = when (before) { 10 -> "active"; 20 -> "working_set"; 30 -> "frequent"; 40 -> "rare"; else -> "active" }
        return apply("sleep", pkg, "Put $label to deep sleep", "am set-standby-bucket ${q(pkg)} restricted", "am set-standby-bucket ${q(pkg)} $back")
    }

    /** Takes back runtime permissions from an app. Each is logged so it can be given back. */
    suspend fun revokePermissions(pkg: String, label: String, perms: List<String>): Outcome {
        if (perms.isEmpty()) return Outcome(false, "No permissions to take back")
        val cmd = perms.joinToString("; ") { "pm revoke ${q(pkg)} ${q(it)} 2>/dev/null" } + "; true"
        val undo = perms.joinToString("; ") { "pm grant ${q(pkg)} ${q(it)} 2>/dev/null" } + "; true"
        return apply("revoke", pkg, "Took back ${perms.size} permissions from $label", cmd, undo)
    }

    // ---- phone settings ----

    suspend fun current(namespace: String, key: String): String =
        ShizukuShell.run("settings get $namespace $key").out.trim().let { if (it == "null") "" else it }

    private fun restore(namespace: String, key: String, old: String) =
        if (old.isBlank()) "settings delete $namespace $key" else "settings put $namespace $key ${q(old)}"

    suspend fun setSetting(namespace: String, key: String, value: String, description: String): Outcome {
        val old = current(namespace, key)
        return apply("setting", "$namespace/$key", description, "settings put $namespace $key ${q(value)}", restore(namespace, key, old))
    }

    /** Sets all three animation speeds at once (1 is normal, 0.5 is twice as fast, 0 is off). */
    suspend fun animations(scale: Float): Outcome {
        val keys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
        val old = keys.map { current("global", it) }
        val v = scale.toString()
        val cmd = keys.joinToString("; ") { "settings put global $it $v" }
        val undo = keys.zip(old).joinToString("; ") { (k, o) -> restore("global", k, o) }
        return apply("setting", "animations", "Set animation speed to ${v}x", cmd, undo)
    }

    /** Changes screen density (how big everything looks). The caller must offer a timed revert. */
    suspend fun density(dpi: Int): Outcome {
        val old = ShizukuShell.run("wm density").out.lines().lastOrNull { it.contains("Override density") }?.substringAfter(':')?.trim()
        val undo = if (old.isNullOrBlank()) "wm density reset" else "wm density ${q(old)}"
        return apply("density", "screen", "Set screen density to $dpi", "wm density $dpi", undo)
    }

    suspend fun resetDensity(): Outcome = apply("density", "screen", "Reset screen density", "wm density reset", "wm density reset")

    suspend fun privateDns(host: String?): Outcome {
        val oldMode = current("global", "private_dns_mode")
        val oldHost = current("global", "private_dns_specifier")
        val undo = restore("global", "private_dns_mode", oldMode) + "; " + restore("global", "private_dns_specifier", oldHost)
        return if (host.isNullOrBlank()) apply("setting", "private_dns", "Turned Private DNS to automatic",
            "settings put global private_dns_mode opportunistic", undo)
        else apply("setting", "private_dns", "Set Private DNS to $host",
            "settings put global private_dns_specifier ${q(host)}; settings put global private_dns_mode hostname", undo)
    }

    /** Keeps the screen on while charging (handy when the phone is docked). */
    suspend fun stayAwake(on: Boolean) = setSetting("global", "stay_on_while_plugged_in", if (on) "7" else "0",
        if (on) "Screen stays on while charging" else "Screen sleeps while charging")

    /** Refresh rate limits, where the phone respects them. */
    suspend fun refreshRate(peak: Float?, min: Float?): Outcome {
        val oldPeak = current("system", "peak_refresh_rate")
        val oldMin = current("system", "min_refresh_rate")
        val parts = mutableListOf<String>()
        if (peak != null) parts += "settings put system peak_refresh_rate ${peak}"
        if (min != null) parts += "settings put system min_refresh_rate ${min}"
        if (parts.isEmpty()) return Outcome(false, "Nothing to change")
        val undo = restore("system", "peak_refresh_rate", oldPeak) + "; " + restore("system", "min_refresh_rate", oldMin)
        return apply("setting", "refresh", "Set refresh rate${peak?.let { " up to ${it.toInt()} Hz" } ?: ""}${min?.let { ", at least ${it.toInt()} Hz" } ?: ""}",
            parts.joinToString("; "), undo)
    }
}
