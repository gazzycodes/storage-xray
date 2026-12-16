package io.github.gazzycodes.storagexray

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.gazzycodes.storagexray.shizuku.ShizukuShell
import io.github.gazzycodes.storagexray.ui.XrayRoot
import io.github.gazzycodes.storagexray.ui.XrayViewModel
import io.github.gazzycodes.storagexray.ui.theme.XrayTheme
import kotlinx.coroutines.flow.MutableStateFlow
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private val vm: XrayViewModel by viewModels()
    private var shizukuListener: Shizuku.OnRequestPermissionResultListener? = null
    val route = MutableStateFlow("")

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so the status and navigation bars always get light icons,
        // even when the phone itself uses a light theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        route.value = intent?.getStringExtra(EXTRA_ROUTE) ?: ""
        shizukuListener = runCatching { ShizukuShell.addPermissionListener { vm.checkShizuku(); if (it) vm.loadPrivateSizes() } }.getOrNull()
        setContent { XrayTheme { XrayRoot(vm, route, ::askRuntime) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        route.value = intent.getStringExtra(EXTRA_ROUTE) ?: ""
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    override fun onDestroy() {
        shizukuListener?.let { ShizukuShell.removePermissionListener(it) }
        super.onDestroy()
    }

    /** Android 10 file permissions and Android 13+ notifications use the normal permission dialog. */
    fun askRuntime(which: String) {
        val perms = when (which) {
            "files" -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            "notifications" -> if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
            else -> emptyArray()
        }
        if (perms.isNotEmpty()) requestPermissions(perms, 10)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        vm.onResume()
    }

    companion object { const val EXTRA_ROUTE = "route" }
}
