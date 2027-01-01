package com.uruj.storagexray.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.uruj.storagexray.BuildConfig
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.data.Transfer
import com.uruj.storagexray.ui.GhostButton
import com.uruj.storagexray.ui.Kicker
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Panel
import com.uruj.storagexray.ui.PrimaryButton
import com.uruj.storagexray.ui.Screen
import com.uruj.storagexray.ui.SectionHeader
import com.uruj.storagexray.ui.TopBar
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.XrayViewModel.MoveState
import com.uruj.storagexray.ui.theme.X
import java.io.File
import java.text.DateFormat
import java.util.Date

const val RELEASES_URL = "https://github.com/gazzycodes/storage-xray/releases/latest"

/** Opens Android's own uninstall prompt for [pkg]; the person confirms it there. */
fun askToRemove(ctx: Context, pkg: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

fun openReleases(ctx: Context) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun day(t: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))
private fun stamp(t: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(t))

/** What a transfer file holds, in a few lines. */
@Composable
private fun MoveContents(m: Transfer.Manifest) {
    val c = m.counts
    MoveLine("History", if ((c["snapshots"] ?: 0) == 0L) "none yet" else "${c["snapshots"]} snapshots, ${day(m.firstSnapshot)} to ${day(m.lastSnapshot)}")
    MoveLine("Safe bin", if (m.binItems == 0) "empty" else "${Units.count(m.binItems, "item")}, ${Units.bytes(m.binBytes)}")
    MoveLine("Rules", "${c["rules"] ?: 0} rules, ${c["budgets"] ?: 0} budgets")
    MoveLine("Also", "settings, photo checks, timeline and Power log")
}

@Composable
private fun MoveLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = X.Dim, modifier = Modifier.width(96.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MoveStep(done: Boolean, title: String, body: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Icon(if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null, tint = if (done) X.Green else X.Cyan, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            body?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            action?.let { Spacer(Modifier.height(8.dp)); it() }
        }
    }
}

@Composable
fun MoveScreen(vm: XrayViewModel, nav: Nav, askRuntime: (String) -> Unit) {
    val state by vm.move.collectAsState()
    LaunchedEffect(Unit) { vm.checkMove() }
    Column(Modifier.fillMaxWidth()) {
        TopBar(if (BuildConfig.LEGACY) "Moving to URUJ Labs" else "Move and back up", onBack = { if (state !is MoveState.Working) { vm.resetMove(); nav.back() } })
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            if (BuildConfig.LEGACY) HandOverContent(vm, state) else BringInContent(vm, nav, state, askRuntime)
            Spacer(Modifier.height(30.dp))
        }
    }
}

/** The old app: save everything for the new app and go quiet. */
@Composable
private fun HandOverContent(vm: XrayViewModel, state: MoveState) {
    val ctx = LocalContext.current
    Text("Storage X-ray now comes from URUJ Labs as a new app. Your history, safe bin, rules, budgets and settings come with you.",
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
    when (state) {
        is MoveState.Saved -> {
            // The next step and Done come first, so they're in view without scrolling.
            Spacer(Modifier.height(14.dp))
            Panel(glow = true) {
                Kicker("Saved", color = X.Green)
                Text("Next, install the new Storage X-ray and open it. It's on the same release page as this update, and it sits beside this one, which is now called Old Storage X-ray.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(10.dp))
                PrimaryButton("Open the release page", Modifier.fillMaxWidth()) { openReleases(ctx) }
                Spacer(Modifier.height(8.dp))
                GhostButton("Done", Modifier.fillMaxWidth()) { vm.finishHandOver() }
            }
            SectionHeader("What was saved")
            Panel {
                MoveContents(state.manifest)
                Text("The file is in Download, in the Storage X-ray folder. The new app finds it by itself, checks every part as it comes in, then offers to remove this app.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
            Text("From now on this app stays quiet: no scans, no rules and no emptying the safe bin, so the two apps never touch the same files.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
        }
        else -> {
            Spacer(Modifier.height(14.dp))
            Panel {
                MoveStep(false, "Save your data", "Everything goes into one file in Download. Nothing is deleted.") {
                    val busy = state is MoveState.Working
                    PrimaryButton(if (busy) (state as MoveState.Working).text else "Save my data for the new app", Modifier.fillMaxWidth(), enabled = !busy) { vm.handOver() }
                }
                MoveStep(false, "Install the new Storage X-ray", "From the same release page as this update.")
                MoveStep(false, "Open it and tap Bring it over", "Then it offers to remove this app.")
            }
            if (state is MoveState.Failed) Text(state.reason, color = X.Red, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/** The old app after its data moved: nothing else is shown, so nothing can act on the shared safe bin. */
@Composable
fun MovedAwayScreen(vm: XrayViewModel) {
    val ctx = LocalContext.current
    var undo by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(X.Bg).padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.CheckCircle, null, tint = X.Green, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(16.dp))
            Text("Your data has moved", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("The new Storage X-ray from URUJ Labs has your history, safe bin, rules and settings. Once it shows them, you can remove this app.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            PrimaryButton("Remove this app", Modifier.fillMaxWidth()) { askToRemove(ctx, ctx.packageName) }
            Spacer(Modifier.height(10.dp))
            GhostButton("Get the new app", Modifier.fillMaxWidth()) { openReleases(ctx) }
            Spacer(Modifier.height(10.dp))
            GhostButton("Undo the move", Modifier.fillMaxWidth(), color = X.Dim) { undo = true }
        }
    }
    if (undo) AlertDialog(onDismissRequest = { undo = false }, containerColor = X.Panel,
        title = { Text("Use this app again?") },
        text = { Text("It starts scanning and running rules again. If the new app already brought your data in, it keeps its copy, so only use one of them.") },
        confirmButton = { TextButton(onClick = { undo = false; vm.undoHandOver() }) { Text("Use this app") } },
        dismissButton = { TextButton(onClick = { undo = false }) { Text("Cancel") } })
}

/** The new app: bring the old app's file in, then tidy up. Also saves and brings in backups. */
@Composable
private fun BringInContent(vm: XrayViewModel, nav: Nav, state: MoveState, askRuntime: (String) -> Unit) {
    val ctx = LocalContext.current
    val files by vm.transferFiles.collectAsState()
    val old by vm.oldInstalled.collectAsState()
    val perms by vm.perms.collectAsState()
    var confirm by remember { mutableStateOf<File?>(null) }
    val busy = state is MoveState.Working

    if (state is MoveState.Done) { MoveDone(vm, nav, state.result, old); return }

    // Saving a backup comes first, so it never sits under the list of files.
    SectionHeader("Back up")
    Panel {
        Text("Save everything (history, safe bin list, rules, budgets, settings) to one file in Download, in the Storage X-ray folder.",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        GhostButton(if (busy) "Working…" else "Save a backup now", Modifier.fillMaxWidth()) { if (!busy) vm.saveBackup() }
        if (state is MoveState.Saved && !state.handedOver) Text("Saved as ${state.file.name}.", color = X.Green, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp))
    }

    SectionHeader("Bring data in")
    when {
        !perms.allFiles -> Panel {
            Text("Storage X-ray needs all files access to read the file in Download.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Allow all files access", Modifier.fillMaxWidth()) { openAllFiles(ctx, askRuntime) }
        }
        files.isEmpty() -> Panel {
            if (old) {
                Text("The old Storage X-ray is on this phone but hasn't saved its data yet.", style = MaterialTheme.typography.titleMedium)
                MoveStep(false, "Install its last update", "From the release page, install the old-app update over the old app.") {
                    PrimaryButton("Open the release page", Modifier.fillMaxWidth()) { openReleases(ctx) }
                }
                MoveStep(false, "Open the old app and tap Save my data for the new app")
                MoveStep(false, "Come back here", "This screen finds the file by itself.")
            } else Text("No transfer files or backups in Download, in the Storage X-ray folder.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            GhostButton("Look again", Modifier.fillMaxWidth()) { vm.checkMove() }
        }
        else -> for ((f, m) in files) {
            val fromOld = m.fromPackage == Transfer.OLD_PACKAGE
            Panel(Modifier.padding(bottom = 10.dp), glow = fromOld) {
                Kicker(if (fromOld) "From the old app" else "Backup", color = if (fromOld) X.Amber else X.Cyan)
                Text("Saved ${stamp(m.createdAt)}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                MoveContents(m)
                Spacer(Modifier.height(10.dp))
                if (fromOld) PrimaryButton(if (busy) "Bringing it over…" else "Bring it over", Modifier.fillMaxWidth(), enabled = !busy) { confirm = f }
                else GhostButton(if (busy) "Working…" else "Bring this backup in", Modifier.fillMaxWidth()) { if (!busy) confirm = f }
            }
        }
    }
    when (state) {
        is MoveState.Already -> Text("That file already came in on ${stamp(state.at)}. Nothing changed.", color = X.Amber, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp))
        is MoveState.Failed -> Text(state.reason, color = X.Red, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        is MoveState.Working -> Text(state.text, color = X.Cyan, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        else -> {}
    }

    confirm?.let { f ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = X.Panel,
            title = { Text("Bring this in?") },
            text = { Text("The file's history replaces what this app has recorded so far. Anything in this app's safe bin, and snapshots newer than the file, are kept. The file itself stays where it is.") },
            confirmButton = { TextButton(onClick = { confirm = null; vm.bringIn(f) }) { Text("Bring it in") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
}

@Composable
private fun MoveDone(vm: XrayViewModel, nav: Nav, r: Transfer.Result.Done, old: Boolean) {
    val ctx = LocalContext.current
    val fromOld = r.manifest.fromPackage == Transfer.OLD_PACKAGE
    Spacer(Modifier.height(8.dp))
    Panel(glow = true) {
        Kicker("Everything came over", color = X.Green)
        Spacer(Modifier.height(6.dp))
        MoveContents(r.manifest)
        Text("Checked: every table arrived with the same number of rows as the file lists.", style = MaterialTheme.typography.bodySmall, color = X.Dim,
            modifier = Modifier.padding(top = 8.dp))
    }
    SectionHeader("Still to do")
    Panel {
        if (fromOld) MoveStep(!old, if (old) "Remove the old app" else "Old app removed",
            if (old) "Android asks you to confirm. Your files and the safe bin stay; only the old app goes." else "Its transfer file in Download is removed by itself.") {
            if (old) PrimaryButton("Remove the old app", Modifier.fillMaxWidth()) { askToRemove(ctx, Transfer.OLD_PACKAGE) }
        }
        MoveStep(false, "Add the widget again", "Widgets belong to each app, so the old one went with the old app.") {
            GhostButton("Add the widget", Modifier.fillMaxWidth()) {
                val ok = runCatching {
                    val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
                    mgr.isRequestPinAppWidgetSupported && mgr.requestPinAppWidget(
                        android.content.ComponentName(ctx, com.uruj.storagexray.widget.XrayWidgetReceiver::class.java), null, null)
                }.getOrDefault(false)
                if (!ok) vm.say("Long-press your home screen, tap Widgets, then pick Storage X-ray")
            }
        }
        MoveStep(false, "Shizuku mode, if you used it", "Shizuku allows each app on its own, so turn it on again in Power.") {
            GhostButton("Open Power", Modifier.fillMaxWidth()) { vm.resetMove(); nav.tab(Screen.Power) }
        }
    }
    Spacer(Modifier.height(12.dp))
    GhostButton("Done", Modifier.fillMaxWidth()) { vm.resetMove(); nav.tab(Screen.Home) }
}

