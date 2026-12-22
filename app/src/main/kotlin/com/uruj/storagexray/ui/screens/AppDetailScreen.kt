package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.theme.pressable
import com.uruj.storagexray.ui.Chevron
import com.uruj.storagexray.ui.WhyLink
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import com.uruj.storagexray.ui.AppIcon
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.uruj.storagexray.core.AppSize
import com.uruj.storagexray.core.KnownApps
import com.uruj.storagexray.core.Lessons
import com.uruj.storagexray.core.Point
import com.uruj.storagexray.core.RefillVerdict
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.scan.AppStats
import com.uruj.storagexray.scan.Perms
import com.uruj.storagexray.shizuku.ShizukuState
import com.uruj.storagexray.shizuku.ShizukuTools
import com.uruj.storagexray.ui.AreaChart
import com.uruj.storagexray.ui.Chip
import com.uruj.storagexray.ui.GhostButton
import com.uruj.storagexray.ui.Kicker
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Panel
import com.uruj.storagexray.ui.PrimaryButton
import com.uruj.storagexray.ui.SectionHeader
import com.uruj.storagexray.ui.StackBar
import com.uruj.storagexray.ui.TopBar
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.theme.X
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppDetailScreen(vm: XrayViewModel, nav: Nav, pkg: String) {
    val ctx = LocalContext.current
    val apps by vm.apps.collectAsState()
    val shizuku by vm.shizuku.collectAsState()
    val privateSizes by vm.privateSizes.collectAsState()
    val row = apps.firstOrNull { it.info.pkg == pkg }
    var series by remember { mutableStateOf<List<Pair<Long, AppSize>>>(emptyList()) }
    var budgetDialog by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var lesson by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pkg, row?.size) { series = withContext(Dispatchers.IO) { vm.db.appSeries(pkg, System.currentTimeMillis() - 90 * Units.DAY_MS) } }
    val label = row?.info?.label ?: vm.label(pkg)
    val s = row?.size
    val tip = KnownApps.tip(pkg)
    val power = shizuku == ShizukuState.READY && vm.prefs.shizukuMode

    Column(Modifier.fillMaxWidth()) {
    TopBar(label, onBack = { nav.back() })
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg, 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(s?.let { Units.bytes(it.total) } ?: "Size unknown", style = MaterialTheme.typography.headlineMedium)
                    if (row != null && row.weekDelta != 0L) Text("${Units.delta(row.weekDelta)} this week", color = if (row.weekDelta > 0) X.Amber else X.Green, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(pkg + (row?.info?.versionName?.takeIf { it.isNotBlank() }?.let { " · v$it" } ?: ""), style = MaterialTheme.typography.bodySmall,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            if (s != null) {
                StackBar(listOf(s.appBytes to X.Violet, (s.dataBytes - s.cacheBytes).coerceAtLeast(0) to X.Cyan, s.cacheBytes to X.Amber), height = 12.dp)
                Spacer(Modifier.height(10.dp))
                Part("App", s.appBytes, X.Violet, "The program itself, plus any game data it downloaded (obb). Shrinks only if you uninstall updates or the app removes that data.")
                Part("Data", (s.dataBytes - s.cacheBytes).coerceAtLeast(0), X.Cyan,
                    tip?.cacheInData?.let { "Includes its $it: $label keeps it here, so Android can't count it as cache." }
                        ?: "Downloads, offline files, chats, its Android/media folder, and any cache it keeps here.") { lesson = Lessons.DATA.id }
                Part("Cache", s.cacheBytes, X.Amber, "Safe to clear. The app rebuilds it as you use it.") { lesson = Lessons.CACHE.id }
                val extra = privateSizes.filterKeys { it.endsWith("/Android/data/$pkg") || it.endsWith("/Android/obb/$pkg") }.values.sum()
                if (extra > 0) Text("Of its size, ${Units.bytes(extra)} sits in Android/data and Android/obb.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SectionHeader("History")
            Panel {
                AreaChart(series.map { Point(it.first, it.second.total) }, color = X.Cyan)
                if (series.size >= 2) {
                    Spacer(Modifier.height(6.dp))
                    Text("Data", style = MaterialTheme.typography.labelSmall, color = X.Cyan)
                    AreaChart(series.map { Point(it.first, (it.second.dataBytes - it.second.cacheBytes).coerceAtLeast(0)) }, color = X.Cyan)
                    Spacer(Modifier.height(6.dp))
                    Text("Cache", style = MaterialTheme.typography.labelSmall, color = X.Amber)
                    AreaChart(series.map { Point(it.first, it.second.cacheBytes) }, color = X.Amber)
                }
            }
        }
        val watch = row?.watch
        val wt = watch?.let { com.uruj.storagexray.core.InsightEngine.watchText(it, pkg, label, System.currentTimeMillis()) }
        if (watch != null && wt != null) item {
            SectionHeader("Refill watch")
            Panel(glow = true) {
                Text(wt.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                StackBar(listOf((watch.pendingBack * 1000).toLong() to X.Amber, ((1 - watch.pendingBack) * 1000).toLong() to X.Faint), height = 8.dp)
                Spacer(Modifier.height(6.dp))
                Text(wt.body, style = MaterialTheme.typography.bodyMedium)
            }
        }
        val refill = row?.refill
        if (refill != null && refill.verdict != RefillVerdict.UNKNOWN || tip != null) item {
            SectionHeader("What to do about it")
            Panel(glow = refill?.verdict == RefillVerdict.REFILLER) {
                when (refill?.verdict) {
                    RefillVerdict.REFILLER, RefillVerdict.LIKELY_REFILLER -> {
                        val t = com.uruj.storagexray.core.InsightEngine.refillText(refill, pkg, label)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            t.confidence.tag?.let { Text(it.uppercase(), style = MaterialTheme.typography.labelSmall, color = X.Amber) }
                        }
                        Text(t.body, style = MaterialTheme.typography.bodyMedium)
                        Text("Seen: dropped ${refill.events.size} ${if (refill.events.size == 1) "time" else "times"}, came back ${refill.refills}. " +
                            "Watching ${if (refill.bucket == com.uruj.storagexray.core.RefillBucket.DATA) "its data" else "its cache"} in the daily snapshots.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        WhyLink("Why does this happen?") { lesson = Lessons.REFILL.id }
                    }
                    RefillVerdict.CLEARING_HELPS -> Text(if (refill.bucket == com.uruj.storagexray.core.RefillBucket.DATA) "Its data dropped and stayed down for a week, so whatever was removed didn't come back."
                        else "Its cache was cleared and stayed small for a week, so clearing helped.", style = MaterialTheme.typography.bodyMedium)
                    else -> {}
                }
                if (tip != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(tip.why, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(tip.where, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(10.dp))
                    GhostButton("Open $label") { AppStats.launchIntent(ctx, pkg)?.let { runCatching { ctx.startActivity(it) } } }
                }
            }
        }
        item {
            SectionHeader("Actions")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s != null && s.cacheBytes > 0) {
                    if (power && ShizukuTools.canClearOneApp) PrimaryButton("Clear ${Units.bytes(s.cacheBytes)} cache") { vm.clearCache(pkg) }
                    else GhostButton("Clear cache in App info") { runCatching { ctx.startActivity(Perms.appInfoIntent(pkg)) } }
                }
                GhostButton("App info") { runCatching { ctx.startActivity(Perms.appInfoIntent(pkg)) } }
                GhostButton(row?.budget?.let { "Budget ${Units.bytes(it.limit)}" } ?: "Set a budget") { budgetDialog = true }
                if (power) {
                    if (row?.info?.enabled != false) GhostButton("Freeze", color = X.Violet) {
                        confirm = "Freeze $label? It stops running and disappears from your home screen until you turn it back on here. Its data stays." to { vm.powerAction { freeze(pkg, label) } }
                    } else GhostButton("Unfreeze", color = X.Violet) { vm.powerAction { unfreeze(pkg, label) } }
                    GhostButton("Deep sleep", color = X.Violet) {
                        confirm = "Put $label to deep sleep? It rarely runs in the background, so its notifications may arrive late." to { vm.powerAction { autoSleep(pkg, label) } }
                    }
                    if (row?.info?.system == true) GhostButton("Remove for me", color = X.Red) {
                        confirm = "Remove $label for you? This is a preinstalled app. The phone keeps a copy, and Undo in the Power tab brings it back." to { vm.powerAction { uninstallForUser(pkg, label) } }
                    }
                }
            }
            if (!power && s != null && s.cacheBytes > 0) Text("Turn on Shizuku mode in the Power tab to clear caches here in one tap.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
        item {
            SectionHeader("Details")
            Panel {
                row?.let { r ->
                    Line("Installed", DateFormat.getDateInstance().format(Date(r.info.installedAt)))
                    Line("Updated", DateFormat.getDateInstance().format(Date(r.info.updatedAt)))
                    Line("Last opened", r.lastUsed?.let { "${(System.currentTimeMillis() - it) / Units.DAY_MS} days ago" } ?: "Unknown")
                    Line("Type", if (r.info.system) "Preinstalled" else "Installed by you")
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    }

    if (budgetDialog) AlertDialog(onDismissRequest = { budgetDialog = false }, containerColor = X.Panel,
        title = { Text("Budget for $label") },
        text = {
            Column {
                Text("I'll let you know when it grows past this.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val now = s?.total ?: 0
                    listOf(500 * Units.MB, Units.GB, 2 * Units.GB, 5 * Units.GB, 10 * Units.GB, (now * 1.2).toLong()).distinct().filter { it > 0 }.forEach { b ->
                        Chip(Units.bytes(b), row?.budget?.limit == b) { vm.setBudget(pkg, true, b); budgetDialog = false }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { budgetDialog = false }) { Text("Close") } },
        dismissButton = { if (row?.budget != null) TextButton(onClick = { vm.setBudget(pkg, true, null); budgetDialog = false }) { Text("Remove", color = X.Red) } })

    confirm?.let { (msg, act) ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = X.Panel, text = { Text(msg, style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { act(); confirm = null }) { Text("Do it") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
    lesson?.let { LessonDialog(vm, it) { lesson = null } }
}

@Composable
private fun Part(name: String, bytes: Long, color: Color, body: String, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).let { if (onClick != null) it.pressable(onClick = onClick) else it }.padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Kicker(name, color = color)
            Text(body, style = MaterialTheme.typography.bodySmall)
        }
        Text(Units.bytes(bytes), fontWeight = FontWeight.SemiBold)
        if (onClick != null) Chevron(size = 18.dp)
    }
}

@Composable
fun Line(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(k, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(v, style = MaterialTheme.typography.bodyLarge)
    }
}

