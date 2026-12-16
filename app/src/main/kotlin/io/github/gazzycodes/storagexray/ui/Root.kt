package io.github.gazzycodes.storagexray.ui

import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import io.github.gazzycodes.storagexray.core.FileEntry
import io.github.gazzycodes.storagexray.core.FinderKind
import io.github.gazzycodes.storagexray.ui.screens.AppDetailScreen
import io.github.gazzycodes.storagexray.ui.screens.AppsScreen
import io.github.gazzycodes.storagexray.ui.screens.ArchiveScreen
import io.github.gazzycodes.storagexray.ui.screens.BinScreen
import io.github.gazzycodes.storagexray.ui.screens.CleanScreen
import io.github.gazzycodes.storagexray.ui.screens.ExplorerScreen
import io.github.gazzycodes.storagexray.ui.screens.GroupScreen
import io.github.gazzycodes.storagexray.ui.screens.HomeScreen
import io.github.gazzycodes.storagexray.ui.screens.LessonsScreen
import io.github.gazzycodes.storagexray.ui.screens.Onboarding
import io.github.gazzycodes.storagexray.ui.screens.PowerScreen
import io.github.gazzycodes.storagexray.ui.screens.RulesScreen
import io.github.gazzycodes.storagexray.ui.screens.SettingsScreen
import io.github.gazzycodes.storagexray.ui.screens.TimelineScreen
import io.github.gazzycodes.storagexray.ui.theme.X
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface Screen {
    data object Home : Screen
    data object Apps : Screen
    data object Clean : Screen
    data object Power : Screen
    data class App(val pkg: String) : Screen
    data class Group(val kind: FinderKind) : Screen
    data class Explorer(val path: String?) : Screen
    data class Archive(val files: List<FileEntry>) : Screen
    data object Bin : Screen
    data object Rules : Screen
    data object Lessons : Screen
    data object Settings : Screen
    data object Timeline : Screen
}

/** A tiny back stack. Tabs reset the stack; detail screens push onto it. */
class Nav(start: Screen) {
    var stack by mutableStateOf(listOf(start))
    val top get() = stack.last()
    fun go(s: Screen) { stack = stack + s }
    fun tab(s: Screen) { stack = listOf(s) }
    fun back(): Boolean = if (stack.size > 1) { stack = stack.dropLast(1); true } else if (top != Screen.Home) { stack = listOf(Screen.Home); true } else false
}

/** Opens a file in another app, for a closer look. */
fun openFile(ctx: android.content.Context, path: String): Boolean = try {
    val f = File(path)
    val uri: Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (e: Exception) { false }

@Composable
fun XrayRoot(vm: XrayViewModel, route: MutableStateFlow<String>, askRuntime: (String) -> Unit) {
    var onboarded by remember { mutableStateOf(vm.prefs.onboarded) }
    if (!onboarded) {
        Onboarding(vm, askRuntime) { vm.finishOnboarding(); onboarded = true }
        return
    }
    val nav = remember { Nav(Screen.Home) }
    val r by route.collectAsState()
    LaunchedEffect(r) {
        when {
            r == "bin" -> nav.go(Screen.Bin)
            r == "rules" -> nav.go(Screen.Rules)
            r.startsWith("app/") -> nav.go(Screen.App(r.removePrefix("app/")))
        }
        if (r.isNotEmpty()) route.value = ""
    }
    BackHandler(enabled = nav.stack.size > 1 || nav.top != Screen.Home) { nav.back() }

    val snack = remember { SnackbarHostState() }
    val toast by vm.toast.collectAsState()
    LaunchedEffect(toast) {
        val t = toast ?: return@LaunchedEffect
        vm.toastShown()
        val res = snack.showSnackbar(t.text, actionLabel = if (t.undoBin.isNotEmpty()) "Undo" else null,
            duration = if (t.undoBin.isNotEmpty()) SnackbarDuration.Long else SnackbarDuration.Short)
        if (res == SnackbarResult.ActionPerformed) vm.undoBin(t.undoBin)
    }

    val tabs = listOf(Screen.Home to ("X-ray" to Icons.Filled.DonutLarge), Screen.Apps to ("Apps" to Icons.Filled.Apps),
        Screen.Clean to ("Clean" to Icons.Filled.AutoAwesome), Screen.Power to ("Power" to Icons.Filled.Bolt))
    val isTab = nav.stack.size == 1
    Box(Modifier.fillMaxSize().background(X.Bg)) {
    GridBackdrop(Modifier.fillMaxWidth().height(460.dp))
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (isTab) NavigationBar(containerColor = X.Panel.copy(alpha = 0.96f), tonalElevation = 0.dp) {
                for ((s, l) in tabs) NavigationBarItem(
                    selected = nav.top == s, onClick = { nav.tab(s) },
                    icon = { Icon(l.second, l.first) }, label = { Text(l.first) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = X.Bg, indicatorColor = X.Cyan,
                        unselectedIconColor = X.Dim, selectedTextColor = X.Cyan, unselectedTextColor = X.Dim),
                )
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).statusBarsPadding().let { if (!isTab) it.navigationBarsPadding() else it }) {
            AnimatedContent(nav.top, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
                Column(Modifier.fillMaxSize()) {
                    when (s) {
                        Screen.Home -> HomeScreen(vm, nav, askRuntime)
                        Screen.Apps -> AppsScreen(vm, nav)
                        Screen.Clean -> CleanScreen(vm, nav, askRuntime)
                        Screen.Power -> PowerScreen(vm, nav)
                        is Screen.App -> AppDetailScreen(vm, nav, s.pkg)
                        is Screen.Group -> GroupScreen(vm, nav, s.kind)
                        is Screen.Explorer -> ExplorerScreen(vm, nav, s.path)
                        is Screen.Archive -> ArchiveScreen(vm, nav, s.files)
                        Screen.Bin -> BinScreen(vm, nav)
                        Screen.Rules -> RulesScreen(vm, nav)
                        Screen.Lessons -> LessonsScreen(vm, nav)
                        Screen.Settings -> SettingsScreen(vm, nav)
                        Screen.Timeline -> TimelineScreen(vm, nav)
                    }
                }
            }
        }
    }
    }
}

/** Used by screens to open a file; shows a message when no app can open it. */
@Composable
fun rememberOpener(vm: XrayViewModel): (String) -> Unit {
    val ctx = LocalContext.current
    return remember { { p: String -> if (!openFile(ctx, p)) vm.say("No app here can open this file") } }
}
