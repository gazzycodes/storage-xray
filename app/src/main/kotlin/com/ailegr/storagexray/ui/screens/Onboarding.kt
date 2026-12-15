package com.ailegr.storagexray.ui.screens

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
import com.ailegr.storagexray.scan.Perms
import com.ailegr.storagexray.ui.GhostButton
import com.ailegr.storagexray.ui.GlowRing
import com.ailegr.storagexray.ui.Kicker
import com.ailegr.storagexray.ui.Panel
import com.ailegr.storagexray.ui.PrimaryButton
import com.ailegr.storagexray.ui.XrayViewModel
import com.ailegr.storagexray.ui.theme.X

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
    Column(Modifier.fillMaxSize().background(X.Bg).statusBarsPadding().navigationBarsPadding().padding(24.dp).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(24.dp))
        GlowRing(fraction = (page + 1) / 3f, scanning = true, modifier = Modifier.size(170.dp).align(Alignment.CenterHorizontally)) {
            Text("X", style = MaterialTheme.typography.displayLarge, color = X.Cyan)
        }
        Spacer(Modifier.height(32.dp))
        val p = pages[page]
        Kicker(p.kicker)
        Spacer(Modifier.height(8.dp))
        Text(p.title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))
        Text(p.body, style = MaterialTheme.typography.bodyLarge, color = X.Dim)
        Spacer(Modifier.height(20.dp))
        if (page == 2) {
            PermRow("Usage access", "Shows every app's true size, its cache, and when you last opened it.", perms.usageAccess) {
                openUsageAccess(ctx)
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
        Spacer(Modifier.weight(1f, fill = false))
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            if (page > 0) GhostButton("Back", Modifier.weight(1f)) { page-- }
            if (page < 2) PrimaryButton("Next", Modifier.weight(2f)) { page++ }
            else PrimaryButton(if (perms.usageAccess || perms.allFiles) "Start X-ray" else "Start without them", Modifier.weight(2f)) { onDone() }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(3) { i -> Box(Modifier.padding(3.dp).size(if (i == page) 18.dp else 6.dp, 6.dp).clip(RoundedCornerShape(50)).background(if (i == page) X.Cyan else X.Line)) }
        }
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
