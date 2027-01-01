package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.theme.pressable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import com.uruj.storagexray.ui.theme.ThemeMode
import com.uruj.storagexray.ui.theme.paletteFor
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
import com.uruj.storagexray.BuildConfig
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.ui.Chip
import com.uruj.storagexray.ui.GhostButton
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Panel
import com.uruj.storagexray.ui.Screen
import com.uruj.storagexray.ui.SectionHeader
import com.uruj.storagexray.ui.TopBar
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.theme.X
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
            SectionHeader("Look")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ThemeMode.entries.forEach { m -> ThemeTile(m, X.mode == m, Modifier.weight(1f)) { vm.setTheme(m) } }
            }
            Text(ThemeMode.entries.first { it == X.mode }.blurb, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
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
                val lastBg = remember(o.snapshots) { vm.db.lastSnapshotAt("background") }
                Text(if (lastBg > 0) "Last background snapshot ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(lastBg))}"
                    else "No background snapshot yet. They run about every 6 hours.", style = MaterialTheme.typography.bodySmall)
                val pm = ctx.getSystemService(android.os.PowerManager::class.java)
                val free = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
                Text(if (free) "Battery use: Unrestricted. Background snapshots can run on time."
                    else "Battery use: Optimized. Android may delay or skip background snapshots.",
                    color = if (free) X.Dim else X.Amber, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                if (!free) GhostButton("Set battery to Unrestricted", Modifier.padding(top = 8.dp), color = X.Amber) {
                    runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + ctx.packageName))) }
                }
                if (p.lastSnapshotError.isNotBlank()) Text("Last problem: ${p.lastSnapshotError}", color = X.Amber, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Timeline") { nav.go(Screen.Timeline) }
                    GhostButton("Clear history", color = X.Red) { wipe = true }
                }
            }
            SectionHeader("Move and back up")
            Panel(onClick = { nav.go(Screen.Move) }) {
                Text(if (BuildConfig.LEGACY) "Move to the new app" else "Back up or bring data in", style = MaterialTheme.typography.bodyLarge)
                Text(if (BuildConfig.LEGACY) "Storage X-ray now comes from URUJ Labs. Save your data for the new app."
                    else "Save everything to one file in Download, or bring in a file from another phone or the old app.",
                    style = MaterialTheme.typography.bodySmall)
            }
            SectionHeader("About")
            Panel {
                Text("Storage X-ray ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · URUJ Labs", style = MaterialTheme.typography.bodyMedium)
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

/** A small preview of a theme: its background, a panel, an accent bar and a line of text. */
@Composable
private fun ThemeTile(m: ThemeMode, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = paletteFor(m)
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.clip(shape).background(X.Panel)
        .border(if (selected) 2.dp else 1.dp, if (selected) X.Cyan else X.Line, shape)
        .pressable(role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(10.dp)).background(p.bg).padding(7.dp)) {
            Box(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(6.dp)).background(p.panel).border(1.dp, p.line, RoundedCornerShape(6.dp)))
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth(0.75f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient(listOf(p.cyan, p.violet))))
            Spacer(Modifier.height(5.dp))
            Box(Modifier.fillMaxWidth(0.5f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.dim.copy(alpha = 0.6f)))
        }
        Spacer(Modifier.height(8.dp))
        Text(m.label, style = MaterialTheme.typography.titleMedium, color = if (selected) X.Cyan else X.Text,
            fontFamily = if (m == ThemeMode.GEEK) androidx.compose.ui.text.font.FontFamily.Monospace else null)
    }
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
        else GhostButton("Turn on") { open() }
    }
}
