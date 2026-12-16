package io.github.gazzycodes.storagexray.shizuku

import android.content.pm.PackageManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

enum class ShizukuState { NOT_RUNNING, NEEDS_PERMISSION, READY }

data class ShellResult(val code: Int, val out: String, val err: String) {
    val ok get() = code == 0
}

/**
 * Runs shell commands with Shizuku, which the user starts themselves (wireless debugging, no root).
 * Commands run as the shell user, the same as adb, so they can read app folders and change settings
 * that normal apps can't. Nothing here runs unless the user turned Shizuku mode on and approved it.
 */
object ShizukuShell {
    const val REQUEST_CODE = 4711

    fun state(): ShizukuState = try {
        when {
            !Shizuku.pingBinder() -> ShizukuState.NOT_RUNNING
            Shizuku.isPreV11() -> ShizukuState.NOT_RUNNING
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuState.NEEDS_PERMISSION
            else -> ShizukuState.READY
        }
    } catch (e: Throwable) { ShizukuState.NOT_RUNNING }

    fun requestPermission() = runCatching { Shizuku.requestPermission(REQUEST_CODE) }.isSuccess

    fun isShellUid(): Boolean = runCatching { Shizuku.getUid() == 2000 }.getOrDefault(false)

    fun addPermissionListener(onResult: (Boolean) -> Unit): Shizuku.OnRequestPermissionResultListener {
        val l = Shizuku.OnRequestPermissionResultListener { code, result -> if (code == REQUEST_CODE) onResult(result == PackageManager.PERMISSION_GRANTED) }
        Shizuku.addRequestPermissionResultListener(l)
        return l
    }

    fun removePermissionListener(l: Shizuku.OnRequestPermissionResultListener) = runCatching { Shizuku.removeRequestPermissionResultListener(l) }

    private val newProcess by lazy {
        Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            .apply { isAccessible = true }
    }

    /** Runs [cmd] through sh -c. Times out after [timeoutSec]. */
    suspend fun run(cmd: String, timeoutSec: Long = 60): ShellResult = withContext(Dispatchers.IO) {
        if (state() != ShizukuState.READY) return@withContext ShellResult(-1, "", "Shizuku isn't ready")
        try {
            val p = newProcess.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val out = StringBuilder(); val err = StringBuilder()
            val t1 = Thread { runCatching { p.inputStream.bufferedReader().forEachLine { out.appendLine(it) } } }.apply { start() }
            val t2 = Thread { runCatching { p.errorStream.bufferedReader().forEachLine { err.appendLine(it) } } }.apply { start() }
            val done = p.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!done) { p.destroy(); return@withContext ShellResult(-2, out.toString(), "Timed out") }
            t1.join(2000); t2.join(2000)
            ShellResult(p.exitValue(), out.toString().trim(), err.toString().trim())
        } catch (e: Throwable) {
            ShellResult(-1, "", (e.cause ?: e).message ?: e.toString())
        }
    }

    /** Quotes one shell argument. */
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
