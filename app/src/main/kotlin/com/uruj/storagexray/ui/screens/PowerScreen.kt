package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.theme.motion
import com.uruj.storagexray.ui.theme.pressable
import com.uruj.storagexray.ui.ShowMore
import com.uruj.storagexray.ui.Chevron
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.data.PowerChange
import com.uruj.storagexray.shizuku.ShizukuState
import com.uruj.storagexray.ui.AppRow
import com.uruj.storagexray.ui.Chip
import com.uruj.storagexray.ui.GhostButton
import com.uruj.storagexray.ui.Kicker
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Panel
import com.uruj.storagexray.ui.PrimaryButton
import com.uruj.storagexray.ui.Screen
import com.uruj.storagexray.ui.SectionHeader
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.theme.X
import java.text.DateFormat
import java.util.Date

private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"

/** Runtime permissions an app holds that can be taken back. */
fun grantedDangerous(ctx: Context, pkg: String): List<String> = runCatching {
    val pm = ctx.packageManager
    val pi: PackageInfo = if (android.os.Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
    val req = pi.requestedPermissions ?: return@runCatching emptyList()
    val flags = pi.requestedPermissionsFlags ?: return@runCatching emptyList()
    req.indices.filter { i -> flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }.map { req[it] }.filter { p ->
        runCatching { pm.getPermissionInfo(p, 0).protection == PermissionInfo.PROTECTION_DANGEROUS }.getOrDefault(false)
    }
}.getOrDefault(emptyList())

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PowerScreen(vm: XrayViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val state by vm.shizuku.collectAsState()
    val apps by vm.apps.collectAsState()
    val log by vm.powerLog.collectAsState()
    val privateSizes by vm.privateSizes.collectAsState()
    val o by vm.overview.collectAsState()
    val busy by vm.busy.collectAsState()
    var mode by remember { mutableStateOf(vm.prefs.shizukuMode) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val densityLeft by vm.densityLeft.collectAsState()
    LaunchedEffect(Unit) { vm.checkShizuku(); vm.loadPowerLog() }
    LaunchedEffect(state, mode) { if (state == ShizukuState.READY && mode) vm.loadPrivateSizes() }
    val ready = state == ShizukuState.READY && mode
    val now = System.currentTimeMillis()
    var allLog by remember { mutableStateOf(false) }
    var allUnused by remember { mutableStateOf(false) }
    val unused = apps.filter { !it.info.system && it.lastUsed != null && now - it.lastUsed > 30 * Units.DAY_MS && it.info.pkg != ctx.packageName }
        .sortedByDescending { it.size?.total ?: 0 }.take(12)

    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        item {
            Kicker("Power", Modifier.padding(top = 14.dp))
            Text("Shizuku mode", style = MaterialTheme.typography.headlineMedium)
            Text("Shizuku lets this app use the same tools a computer gets over USB: clear any app's cache, read hidden app folders, freeze apps and tune the phone. No root. Everything here can be undone.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Panel(glow = ready) {
                when (state) {
                    ShizukuState.NOT_RUNNING -> {
                        Text("Shizuku isn't running", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text("1. Install Shizuku from the Play Store.\n2. Open it and tap Start under Wireless debugging. It walks you through pairing once.\n3. Come back here. After a restart, open Shizuku and tap Start again.",
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val launch = ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PKG)
                            if (launch != null) PrimaryButton("Open Shizuku") { runCatching { ctx.startActivity(launch) } }
                            else PrimaryButton("Get Shizuku") {
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$SHIZUKU_PKG"))) }
                                    .onFailure { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$SHIZUKU_PKG"))) } }
                            }
                            GhostButton("Check again") { vm.checkShizuku() }
                        }
                    }
                    ShizukuState.NEEDS_PERMISSION -> {
                        Text("Shizuku is running", style = MaterialTheme.typography.titleMedium)
                        Text("Allow Storage X-ray to use it.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton("Allow") { vm.setShizukuMode(true); mode = true }
                    }
                    ShizukuState.READY -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (mode) "On" else "Ready", style = MaterialTheme.typography.titleMedium, color = if (mode) X.Cyan else X.Text)
                            Text("Shizuku is running and allowed.", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(mode, { vm.setShizukuMode(it); mode = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = X.Cyan, checkedThumbColor = X.Bg, uncheckedTrackColor = X.Panel2, uncheckedBorderColor = X.Line))
                    }
                }
            }
        }
        // Undo comes first: it must never be buried under the lists further down.
        if (log.isNotEmpty()) {
            item { SectionHeader("Changes you made · undo any") }
            items(log.take(if (allLog) 30 else 3), key = { "l${it.id}" }) { c ->
                Box(Modifier.animateItem(fadeInSpec = motion(), placementSpec = motion(), fadeOutSpec = motion())) { LogRow(c) { vm.undoPower(c) } }
            }
            if (log.size > 3) item(key = "moreLog") { ShowMore(minOf(log.size, 30), 3, allLog, noun = "changes") { allLog = !allLog } }
        }
        if (ready) {
            item {
                SectionHeader("Caches")
                Panel {
                    Text("Every app's cache: ${Units.bytes(o.cacheBytes)}", style = MaterialTheme.typography.titleMedium)
                    Text("Apps rebuild cache as you use them, so this is a quick win, not a lasting one. The Apps tab shows which apps refill fast.",
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton(if (busy) "Working…" else "Clear all caches", enabled = !busy) {
                        confirm = "Clear the cache of every app? Apps may load a little slower the first time you open them. Nothing you saved is removed." to { vm.clearAllCaches() }
                    }
                }
            }
            if (privateSizes.isNotEmpty()) item {
                SectionHeader("Hidden app folders")
                Panel {
                    Text("Android/data and Android/obb, which normal apps can't see.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    privateSizes.entries.sortedByDescending { it.value }.take(10).forEach { (path, size) ->
                        val pkg = path.substringAfterLast('/')
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).pressable { nav.go(Screen.App(pkg)) }.padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(vm.label(pkg), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(path.substringBeforeLast('/').substringAfterLast("/Android/").let { "Android/$it" }, style = MaterialTheme.typography.labelSmall, color = X.Faint)
                            }
                            Text(Units.bytes(size), style = MaterialTheme.typography.bodyMedium)
                            Chevron(size = 18.dp)
                        }
                    }
                }
            }
            item {
                SectionHeader("Make it feel faster")
                Panel {
                    Text("Animation speed", style = MaterialTheme.typography.bodyLarge)
                    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Off", false) { vm.powerAction { animations(0f) } }
                        Chip("Fast 0.5x", false) { vm.powerAction { animations(0.5f) } }
                        Chip("Normal", false) { vm.powerAction { animations(1f) } }
                    }
                    Spacer(Modifier.height(12.dp))
                    val modes = remember { runCatching { ctx.display?.supportedModes?.map { it.refreshRate }?.distinct()?.sorted() }.getOrNull() ?: emptyList() }
                    val max = modes.maxOrNull()
                    if (max != null && max > 61f) {
                        Text("Refresh rate", style = MaterialTheme.typography.bodyLarge)
                        Text("Some phones ignore this.", style = MaterialTheme.typography.bodySmall)
                        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Always ${max.toInt()} Hz", false) { vm.powerAction { refreshRate(max, max) } }
                            Chip("Up to ${max.toInt()} Hz", false) { vm.powerAction { refreshRate(max, 0f) } }
                            Chip("60 Hz, saves battery", false) { vm.powerAction { refreshRate(60f, 0f) } }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Text("Screen size", style = MaterialTheme.typography.bodyLarge)
                    Text("Smaller fits more on screen. If it looks wrong, it goes back by itself after 15 seconds.", style = MaterialTheme.typography.bodySmall)
                    val dpi = ctx.resources.displayMetrics.densityDpi
                    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Smaller", false) { vm.setDensity((dpi * 0.9).toInt()) }
                        Chip("A bit smaller", false) { vm.setDensity((dpi * 0.95).toInt()) }
                        Chip("Default", false) { vm.powerAction { resetDensity() } }
                    }
                }
            }
            item {
                SectionHeader("Network and screen")
                Panel {
                    Text("Private DNS", style = MaterialTheme.typography.bodyLarge)
                    Text("Ad blocking for every app, set at the phone level.", style = MaterialTheme.typography.bodySmall)
                    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Block ads (AdGuard)", false) { vm.powerAction { privateDns("dns.adguard-dns.com") } }
                        Chip("Cloudflare", false) { vm.powerAction { privateDns("one.one.one.one") } }
                        Chip("Automatic", false) { vm.powerAction { privateDns(null) } }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Screen on while charging", style = MaterialTheme.typography.bodyLarge)
                    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("On", false) { vm.powerAction { stayAwake(true) } }
                        Chip("Off", false) { vm.powerAction { stayAwake(false) } }
                    }
                }
            }
            if (unused.isNotEmpty()) {
                item {
                    SectionHeader("Apps you haven't opened in a month")
                    Text("Deep sleep stops them running in the background. Freeze turns them off until you need them. Taking back permissions stops them reading your location, camera and so on.",
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                }
                items(unused.take(if (allUnused) unused.size else 3), key = { "u" + it.info.pkg }) { a ->
                    Box(Modifier.animateItem(fadeInSpec = motion(), placementSpec = motion(), fadeOutSpec = motion())) { UnusedRow(vm, a, now) { msg, act -> confirm = msg to act } }
                }
                if (unused.size > 3) item(key = "moreUnused") { ShowMore(unused.size, 3, allUnused, noun = "apps") { allUnused = !allUnused } }
            }
        }
        item { Spacer(Modifier.height(28.dp)) }
    }

    confirm?.let { (msg, act) ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = X.Panel, text = { Text(msg, style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { act(); confirm = null }) { Text("Do it") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
    if (densityLeft > 0) AlertDialog(onDismissRequest = {}, containerColor = X.Panel,
        title = { Text("Keep this size?") },
        text = { Text("Going back in $densityLeft seconds.", style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { TextButton(onClick = { vm.keepDensity() }) { Text("Keep") } },
        dismissButton = { TextButton(onClick = { vm.revertDensity() }) { Text("Go back") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnusedRow(vm: XrayViewModel, a: AppRow, now: Long, ask: (String, () -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val label = a.info.label
    Panel(Modifier.padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text("Last opened ${(now - (a.lastUsed ?: now)) / Units.DAY_MS} days ago" + (a.size?.let { " · ${Units.bytes(it.total)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Deep sleep", color = X.Violet) { ask("Put $label to deep sleep? Its notifications may arrive late.") { vm.powerAction { autoSleep(a.info.pkg, label) } } }
            if (a.info.enabled) GhostButton("Freeze", color = X.Violet) {
                ask("Freeze $label? It disappears from your home screen until you turn it back on. Its data stays.") { vm.powerAction { freeze(a.info.pkg, label) } }
            }
            GhostButton("Take back permissions", color = X.Violet) {
                val perms = grantedDangerous(ctx, a.info.pkg)
                if (perms.isEmpty()) vm.say("$label has no permissions to take back")
                else ask("Take back ${perms.size} permissions from $label? It will ask again next time it needs them.") { vm.powerAction { revokePermissions(a.info.pkg, label, perms) } }
            }
        }
    }
}

@Composable
private fun LogRow(c: PowerChange, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(c.description, style = MaterialTheme.typography.bodyMedium, color = if (c.undone) X.Faint else X.Text)
            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(c.time)) + if (c.undone) " · undone" else "",
                style = MaterialTheme.typography.labelSmall, color = X.Faint)
        }
        Spacer(Modifier.width(8.dp))
        if (!c.undone) TextButton(onClick = onUndo) { Text("Undo", color = X.Cyan) }
    }
}
