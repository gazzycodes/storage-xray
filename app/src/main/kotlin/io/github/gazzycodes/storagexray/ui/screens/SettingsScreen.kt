package io.github.gazzycodes.storagexray.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.gazzycodes.storagexray.BuildConfig
import io.github.gazzycodes.storagexray.core.Units
import io.github.gazzycodes.storagexray.ui.Chip
import io.github.gazzycodes.storagexray.ui.GhostButton
import io.github.gazzycodes.storagexray.ui.Nav
import io.github.gazzycodes.storagexray.ui.Panel
import io.github.gazzycodes.storagexray.ui.Screen
import io.github.gazzycodes.storagexray.ui.SectionHeader
import io.github.gazzycodes.storagexray.ui.TopBar
import io.github.gazzycodes.storagexray.ui.XrayViewModel
import io.github.gazzycodes.storagexray.ui.theme.X
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(vm: XrayViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val perms by vm.perms.collectAsState()
    val o by vm.overview.collectAsState()
    val p = vm.prefs
    var digest by remember { mutableStateOf(p.weeklyDigest) }
    var forecast by remember { mutableStateOf(p.forecastAlerts) }
    var rules by remember { mutableStateOf(p.rulesNotify) }
    var keep by remember { mutableStateOf(p.binKeepDays) }
    var system by remember { mutableStateOf(p.showSystemApps) }
    var wipe by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        TopBar("Settings", onBack = { nav.back() })
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            SectionHeader("Access")
            Panel {
                Access("Usage access", "True app sizes and when you last opened each app", perms.usageAccess) { openUsageAccess(ctx) }
                Access("All files access", "Folders, copies, cleanup and the safe bin", perms.allFiles) { openAllFiles(ctx) { } }
                Access("Notifications", "Budgets, the full-by warning and the weekly summary", perms.notifications) {
                    runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
                }
            }
            SectionHeader("Alerts")
            Panel {
                Toggle("Weekly summary", "Sunday evening: what grew and what you freed", digest) { digest = it; p.weeklyDigest = it }
                Toggle("Running out warning", "When storage looks full within two weeks", forecast) { forecast = it; p.forecastAlerts = it }
                Toggle("Rule results", "A note when a rule moves files to the bin", rules) { rules = it; p.rulesNotify = it }
            }
            SectionHeader("Safe bin")
            Panel {
                Text("Keep removed things for", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3, 7, 14, 30).forEach { d -> Chip("$d days", keep == d) { keep = d; p.binKeepDays = d } }
                }
                Text("Applies to things you remove from now on.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
            SectionHeader("Apps list")
            Panel { Toggle("Show all preinstalled apps", "Off hides small system parts you can't change", system) { system = it; p.showSystemApps = it } }
            SectionHeader("History")
            Panel {
                Text("${o.snapshots} snapshots" + if (o.firstSnapshot > 0) " since ${DateFormat.getDateInstance().format(Date(o.firstSnapshot))}" else "",
                    style = MaterialTheme.typography.bodyMedium)
                if (p.lastSnapshotAttempt > 0) Text("Last background check ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(p.lastSnapshotAttempt))}",
                    style = MaterialTheme.typography.bodySmall)
                if (p.lastSnapshotError.isNotBlank()) Text("Last problem: ${p.lastSnapshotError}", color = X.Amber, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Timeline") { nav.go(Screen.Timeline) }
                    GhostButton("Clear history", color = X.Red) { wipe = true }
                }
            }
            SectionHeader("About")
            Panel {
                Text("Storage X-ray ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium)
                Text("Everything stays on this phone. No account, no ads, no tracking. The app only goes online when you share files to your own computer over Wi-Fi.",
                    style = MaterialTheme.typography.bodySmall)
                if (o.freedTotal > 0) Text("Freed so far: ${Units.bytes(o.freedTotal)}", color = X.Green, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(8.dp))
                GhostButton("Learn about storage") { nav.go(Screen.Lessons) }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
    if (wipe) AlertDialog(onDismissRequest = { wipe = false }, containerColor = X.Panel,
        title = { Text("Clear all history?") },
        text = { Text("Charts, growth and the refill detector start over. Your files, rules and the safe bin stay.", style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = { vm.clearHistory(); wipe = false }) { Text("Clear", color = X.Red) } },
        dismissButton = { TextButton(onClick = { wipe = false }) { Text("Cancel") } })
}

@Composable
private fun Toggle(title: String, body: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(10.dp))
        Switch(on, set, colors = SwitchDefaults.colors(checkedTrackColor = X.Cyan, checkedThumbColor = X.Bg, uncheckedTrackColor = X.Panel2, uncheckedBorderColor = X.Line))
    }
}

@Composable
private fun Access(title: String, body: String, granted: Boolean, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(10.dp))
        if (granted) Text("On", color = X.Green, style = MaterialTheme.typography.labelLarge)
        else TextButton(onClick = open) { Text("Turn on", color = X.Cyan) }
    }
}
