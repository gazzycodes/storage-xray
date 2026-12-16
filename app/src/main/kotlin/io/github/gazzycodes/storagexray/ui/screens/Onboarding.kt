package io.github.gazzycodes.storagexray.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.gazzycodes.storagexray.scan.Perms
import io.github.gazzycodes.storagexray.ui.GhostButton
import io.github.gazzycodes.storagexray.ui.GlowRing
import io.github.gazzycodes.storagexray.ui.GridBackdrop
import io.github.gazzycodes.storagexray.ui.Kicker
import io.github.gazzycodes.storagexray.ui.Panel
import io.github.gazzycodes.storagexray.ui.PrimaryButton
import io.github.gazzycodes.storagexray.ui.XrayViewModel
import io.github.gazzycodes.storagexray.ui.theme.X

private data class Page(val kicker: String, val title: String, val body: String)

private val pages = listOf(
    Page("01 / See it", "See what fills your phone",
        "Storage X-ray takes a snapshot every few hours and remembers. You'll see which app grew, which folder only ever grows, and when your phone will be full."),
    Page("02 / Decide", "Clean without the fear",
        "Every suggestion says how safe it is and why. Anything you clean goes to a safe bin for 7 days first, so you can always put it back."),
    Page("03 / Allow", "Two permissions, both on-device",
        "Nothing leaves your phone. No account, no cloud, no ads."),
)

@Composable
fun Onboarding(vm: XrayViewModel, askRuntime: (String) -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var page by remember { mutableIntStateOf(0) }
    val perms by vm.perms.collectAsState()
    Box(Modifier.fillMaxSize().background(X.Bg)) {
        GridBackdrop(Modifier.fillMaxWidth().height(520.dp))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            // Top line: brand and step.
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Kicker("Storage X-ray", Modifier.weight(1f))
                Text("${page + 1}/3", style = MaterialTheme.typography.labelSmall, color = X.Dim)
            }
            // Middle: hero and copy, centred in the space that's left, scrolls on small screens.
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
            ) {
                Spacer(Modifier.height(20.dp))
                if (page < 2) {
                    GlowRing(fraction = (page + 1) / 3f, scanning = true, modifier = Modifier.size(200.dp).align(Alignment.CenterHorizontally)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (page == 0) "X" else "7d", style = MaterialTheme.typography.displayLarge, color = X.Cyan)
                            Text(if (page == 0) "SNAPSHOTS" else "SAFE BIN", style = MaterialTheme.typography.labelSmall, color = X.Dim)
                        }
                    }
                    Spacer(Modifier.height(36.dp))
                }
                val p = pages[page]
                Kicker(p.kicker)
                Spacer(Modifier.height(8.dp))
                Text(p.title, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(10.dp))
                Text(p.body, style = MaterialTheme.typography.bodyLarge, color = X.Dim)
                if (page == 2) {
                    Spacer(Modifier.height(20.dp))
                    PermRow("Usage access", "Shows every app's true size, its cache, and when you last opened it.", perms.usageAccess) {
                        openUsageAccess(ctx)
                    }
                    if (!perms.usageAccess && Build.VERSION.SDK_INT >= 33) {
                        Spacer(Modifier.height(8.dp))
                        RestrictedHelp(ctx)
                    }
                    Spacer(Modifier.height(10.dp))
                    PermRow("All files access", "Maps every folder, finds duplicates and lets the safe bin move files.", perms.allFiles) {
                        openAllFiles(ctx, askRuntime)
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        Spacer(Modifier.height(10.dp))
                        PermRow("Notifications", "Optional. A Sunday summary, and a warning before you run out of space.", perms.notifications) { askRuntime("notifications") }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            // Bottom: dots and buttons, always in the same place.
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.Center) {
                repeat(3) { i -> Box(Modifier.padding(3.dp).size(if (i == page) 22.dp else 6.dp, 6.dp).clip(RoundedCornerShape(50)).background(if (i == page) X.Cyan else X.Line)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
                if (page > 0) GhostButton("Back", Modifier.weight(1f)) { page-- }
                if (page < 2) PrimaryButton("Next", Modifier.weight(2f)) { page++ }
                else PrimaryButton(if (perms.usageAccess || perms.allFiles) "Start X-ray" else "Start without them", Modifier.weight(2f)) { onDone() }
            }
        }
    }
}

/** Android 13+ blocks Usage access for apps installed outside the Play Store until the user allows restricted settings. */
@Composable
fun RestrictedHelp(ctx: android.content.Context) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(X.Amber.copy(alpha = 0.08f)).padding(12.dp)) {
        Text("Seeing \"App was denied access\"?", style = MaterialTheme.typography.titleSmall, color = X.Amber)
        Spacer(Modifier.height(4.dp))
        Text("Android does this for apps installed from a file. Open App info, tap the three dots at the top right, pick Allow restricted settings, then come back and tap Allow again.",
            style = MaterialTheme.typography.bodySmall, color = X.Dim)
        Text("Open App info", color = X.Cyan, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable { openAppInfo(ctx) }.padding(vertical = 6.dp))
    }
}

fun openAppInfo(ctx: android.content.Context) {
    runCatching {
        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}"))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
private fun PermRow(title: String, body: String, granted: Boolean, onClick: () -> Unit) {
    Panel(onClick = if (granted) null else onClick, glow = !granted) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (granted) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null, tint = if (granted) X.Green else X.Cyan)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
            if (!granted) Text("Allow", color = X.Cyan, modifier = Modifier.clickable(onClick = onClick).padding(8.dp))
        }
    }
}

fun openUsageAccess(ctx: android.content.Context) {
    runCatching { ctx.startActivity(Perms.usageAccessIntent(ctx)) }.onFailure { runCatching { ctx.startActivity(Perms.usageAccessFallback()) } }
}

fun openAllFiles(ctx: android.content.Context, askRuntime: (String) -> Unit) {
    if (Build.VERSION.SDK_INT >= 30) {
        runCatching { ctx.startActivity(Perms.allFilesIntent(ctx)!!) }.onFailure { runCatching { Perms.allFilesFallback()?.let { f -> ctx.startActivity(f) } } }
    } else askRuntime("files")
}
