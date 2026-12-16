package io.github.gazzycodes.storagexray.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.gazzycodes.storagexray.core.ChatApp
import io.github.gazzycodes.storagexray.core.FinderKind
import io.github.gazzycodes.storagexray.core.Safety
import io.github.gazzycodes.storagexray.core.Units
import io.github.gazzycodes.storagexray.ui.Dot
import io.github.gazzycodes.storagexray.ui.EmptyNote
import io.github.gazzycodes.storagexray.ui.GhostButton
import io.github.gazzycodes.storagexray.ui.Kicker
import io.github.gazzycodes.storagexray.ui.ScanCard
import io.github.gazzycodes.storagexray.ui.SkeletonPanel
import io.github.gazzycodes.storagexray.ui.Nav
import io.github.gazzycodes.storagexray.ui.Panel
import io.github.gazzycodes.storagexray.ui.PrimaryButton
import io.github.gazzycodes.storagexray.ui.Screen
import io.github.gazzycodes.storagexray.ui.SectionHeader
import io.github.gazzycodes.storagexray.ui.StackBar
import io.github.gazzycodes.storagexray.ui.XrayViewModel
import io.github.gazzycodes.storagexray.ui.theme.X

@Composable
fun CleanScreen(vm: XrayViewModel, nav: Nav, askRuntime: (String) -> Unit) {
    val ctx = LocalContext.current
    val report by vm.report.collectAsState()
    val perms by vm.perms.collectAsState()
    val progress by vm.progress.collectAsState()
    val o by vm.overview.collectAsState()
    val r = report
    val safe = r?.groups?.sumOf { it.preselectedBytes } ?: 0
    val all = r?.groups?.filter { it.kind != FinderKind.CHAT_MEDIA }?.sumOf { it.totalBytes } ?: 0

    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        item {
            Kicker("Clean", Modifier.padding(top = 14.dp))
            if (!perms.allFiles) {
                Spacer(Modifier.height(8.dp))
                Panel(glow = true) {
                    Text("Allow access to your files", style = MaterialTheme.typography.titleMedium)
                    Text("Cleaning needs All files access so I can find copies, blurry photos and leftovers, and move them to the safe bin. Nothing leaves your phone.",
                        style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton("Allow access") { openAllFiles(ctx, askRuntime) }
                }
                return@item
            }
            val p = progress
            if (p != null) {
                Spacer(Modifier.height(10.dp))
                ScanCard(p, onStop = { vm.cancelRefresh() })
                Spacer(Modifier.height(14.dp))
            }
            when {
                r == null && p != null -> {
                    Text("Looking for copies, leftovers and blurry shots", style = MaterialTheme.typography.titleMedium)
                    Text("Results show here as soon as each check finishes.", style = MaterialTheme.typography.bodySmall)
                    repeat(4) { Spacer(Modifier.height(10.dp)); SkeletonPanel() }
                }
                r == null -> {
                    Text("Find what's safe to remove", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton("Scan now") { vm.refresh("clean") }
                }
                else -> {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(Units.bytes(safe), style = MaterialTheme.typography.displayLarge, color = X.Green)
                        if (p != null) Text("  so far", style = MaterialTheme.typography.bodyMedium, color = X.Dim, modifier = Modifier.padding(bottom = 10.dp))
                    }
                    Text("safe to remove now, out of ${Units.bytes(all)} I found worth a look", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("Everything you remove waits ${vm.prefs.binKeepDays} days in the safe bin first.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (perms.allFiles && r != null) {
            if (r.groups.isEmpty() && progress == null) item { Spacer(Modifier.height(16.dp)); EmptyNote("All clear", "No copies, leftovers or old downloads right now.") }
            items(r.groups.filter { it.kind != FinderKind.CHAT_MEDIA }, key = { it.kind.name }) { g ->
                Spacer(Modifier.height(10.dp))
                Panel(onClick = { nav.go(Screen.Group(g.kind)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.kind.title, style = MaterialTheme.typography.titleMedium)
                            Text(g.subtitle, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(if (g.totalBytes == 0L) "Tidy" else Units.bytes(g.totalBytes), fontWeight = FontWeight.SemiBold,
                                color = if (g.totalBytes == 0L) X.Dim else X.Text)
                            Text("${g.candidates.size} ${if (g.candidates.size == 1) "item" else "items"}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val by = g.candidates.groupBy { it.safety }.mapValues { e -> e.value.sumOf { it.file.size } }
                    StackBar(listOf((by[Safety.SAFE] ?: 0L) to X.Green, (by[Safety.CHECK] ?: 0L) to X.Amber, (by[Safety.CAREFUL] ?: 0L) to X.Red), height = 6.dp)
                    if (g.preselectedBytes > 0) Text("${Units.bytes(g.preselectedBytes)} marked safe", color = X.Green, style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (r.chats.isNotEmpty()) item {
                SectionHeader("Chat media", "Open") { nav.go(Screen.Group(FinderKind.CHAT_MEDIA)) }
                Panel(onClick = { nav.go(Screen.Group(FinderKind.CHAT_MEDIA)) }) {
                    r.chats.forEach { (app, kinds) ->
                        val total = kinds.values.sum()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(app.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text(Units.bytes(total), fontWeight = FontWeight.SemiBold)
                        }
                        val sent = r.chatSentBytes[app] ?: 0
                        if (sent > 0) Text("${Units.bytes(sent)} of it is media you sent, so others have it too", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        kinds.entries.sortedByDescending { it.value }.take(5).forEach { (k, b) ->
                            Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Dot(if (app == ChatApp.TELEGRAM) X.Blue else X.Green, 6.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(k.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(Units.bytes(b), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
            item {
                SectionHeader("More tools")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Browse folders", Modifier.weight(1f)) { nav.go(Screen.Explorer(null)) }
                    GhostButton("Safe bin" + if (o.binBytes > 0) " · ${Units.bytes(o.binBytes)}" else "", Modifier.weight(1f)) { nav.go(Screen.Bin) }
                }
                Spacer(Modifier.height(8.dp))
                GhostButton("Auto-clean rules", Modifier.fillMaxWidth()) { nav.go(Screen.Rules) }
                if (r.photosAnalysed > 0) Text("Checked ${r.photosAnalysed} photos for blur and look-alikes, all on your phone.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}
