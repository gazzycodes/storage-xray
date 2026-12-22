package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.theme.pressable
import com.uruj.storagexray.ui.Chevron
import com.uruj.storagexray.ui.theme.motion
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uruj.storagexray.core.Candidate
import com.uruj.storagexray.core.FileEntry
import com.uruj.storagexray.core.Point
import com.uruj.storagexray.core.Safety
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.scan.FileScanner
import com.uruj.storagexray.ui.AreaChart
import com.uruj.storagexray.ui.Chip
import com.uruj.storagexray.ui.EmptyNote
import com.uruj.storagexray.ui.GhostButton
import com.uruj.storagexray.ui.MeterBar
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Panel
import com.uruj.storagexray.ui.PrimaryButton
import com.uruj.storagexray.ui.Screen
import com.uruj.storagexray.ui.Thumb
import com.uruj.storagexray.ui.TopBar
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.rememberOpener
import com.uruj.storagexray.ui.theme.X
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Entry(val path: String, val name: String, val size: Long, val folder: Boolean, val count: Int, val modified: Long)

/** Folders that hold a whole part of the phone. Picking one asks twice. */
private val bigRoots = setOf("Android", "DCIM", "Pictures", "Download", "Documents", "Music", "Movies", "WhatsApp", "Telegram")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ExplorerScreen(vm: XrayViewModel, nav: Nav, path: String?) {
    val scan by vm.scan.collectAsState()
    val o by vm.overview.collectAsState()
    val open = rememberOpener(vm)
    val s = scan
    var picked by remember(path) { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var budget by remember { mutableStateOf(false) }
    var history by remember(path) { mutableStateOf<List<Point>>(emptyList()) }
    LaunchedEffect(path, o.snapshots) {
        history = if (path == null) emptyList() else withContext(Dispatchers.IO) { vm.db.folderSeries(path, System.currentTimeMillis() - 90 * Units.DAY_MS) }
    }

    val entries = remember(s, path) {
        if (s == null) emptyList()
        else if (path == null) s.volumes.map { Entry(it.root, it.label, s.folderSizes[it.root] ?: it.usedBytes, true, s.folderCounts[it.root] ?: 0, 0) }
        else {
            val folders = s.childrenOf(path).filter { !it.endsWith("/" + FileScanner.BIN_DIR) }
                .map { Entry(it, it.substringAfterLast('/'), s.folderSizes[it] ?: 0, true, s.folderCounts[it] ?: 0, 0) }
            val files = (s.filesByDir[path] ?: emptyList()).map { Entry(it.path, it.name, it.size, false, 0, it.modified) }
            (folders + files).sortedByDescending { it.size }
        }
    }
    val total = if (path == null) entries.sumOf { it.size } else s?.folderSizes?.get(path) ?: entries.sumOf { it.size }
    val closed = s?.closedFolders?.filter { path != null && it.substringBeforeLast('/') == path } ?: emptyList()
    val chosen = entries.filter { it.path in picked }
    val title = path?.let { shownPath(it, s).substringAfterLast('/').ifEmpty { "Storage" } } ?: "Folders"
    val folderBudget = remember(path, o) { path?.let { p -> vm.db.budgets().firstOrNull { it.key == p } } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(title, onBack = { nav.back() })
            if (s == null) { Box(Modifier.padding(18.dp)) { EmptyNote("No scan yet", "Scan from the X-ray tab first.") }; return@Column }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp)) {
                item {
                    Column(Modifier.padding(horizontal = 4.dp)) {
                        if (path != null) Text(shownPath(path, s), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        Text(Units.bytes(total), style = MaterialTheme.typography.headlineMedium)
                        if (history.size >= 2) {
                            Spacer(Modifier.height(8.dp))
                            Panel {
                                val d = history.last().value - history.first().value
                                Text("${Units.delta(d)} since ${java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(history.first().time))}",
                                    style = MaterialTheme.typography.bodySmall, color = if (d > 0) X.Amber else X.Green)
                                AreaChart(history, limit = folderBudget?.limit)
                            }
                        }
                        if (path != null && path !in (s.volumes.map { it.root })) {
                            Spacer(Modifier.height(8.dp))
                            GhostButton(folderBudget?.let { "Budget ${Units.bytes(it.limit)}" } ?: "Warn me when this folder grows") { budget = true }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                closed.forEach { c ->
                    item(key = "closed$c") {
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Lock, null, tint = X.Faint, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("${c.substringAfterLast('/')}: Android keeps this folder closed to other apps. Its size is counted under each app in the Apps tab, and Shizuku mode can read it.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                items(entries, key = { it.path }) { e ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .animateItem(fadeInSpec = motion(), placementSpec = motion(), fadeOutSpec = motion())
                        .pressable { if (e.folder) nav.go(Screen.Explorer(e.path)) else open(e.path) }.padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (path != null) Checkbox(e.path in picked, { picked = if (e.path in picked) picked - e.path else picked + e.path },
                            colors = CheckboxDefaults.colors(checkedColor = X.Cyan, uncheckedColor = X.Faint, checkmarkColor = X.Bg))
                        if (e.folder) Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(X.Panel2), contentAlignment = Alignment.Center) {
                            Icon(if (path == null) (if (s.volumes.firstOrNull { it.root == e.path }?.primary == true) Icons.Filled.PhoneAndroid else Icons.Filled.SdCard) else Icons.Filled.Folder,
                                null, tint = X.Cyan)
                        } else Thumb(e.path, sizeDp = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (e.folder) "${Units.count(e.count, "file")}" else java.text.DateFormat.getDateInstance().format(java.util.Date(e.modified)),
                                style = MaterialTheme.typography.bodySmall)
                            MeterBar(if (total > 0) (e.size.toFloat() / total) else 0f, color = if (e.folder) X.Cyan else X.Violet,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp), height = 3.dp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(Units.bytes(e.size), style = MaterialTheme.typography.bodyMedium)
                        if (e.folder) Chevron(size = 18.dp) else Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open", tint = X.Dim, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                    }
                }
                if (entries.isEmpty() && closed.isEmpty()) item { EmptyNote("Empty", "Nothing in this folder.") }
                item { Spacer(Modifier.height(120.dp)) }
            }
        }
        if (chosen.isNotEmpty()) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(X.Panel).navigationBarsPadding().padding(14.dp)) {
            PrimaryButton("Move ${chosen.size} to safe bin · ${Units.bytes(chosen.sumOf { it.size })}", Modifier.fillMaxWidth()) { confirm = true }
            val files = chosen.filter { !it.folder }
            if (files.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                GhostButton("Copy to computer", Modifier.fillMaxWidth()) { nav.go(Screen.Archive(files.map { FileEntry(it.path, it.size, it.modified) })) }
            }
        }
    }

    if (confirm) {
        val vols = s?.volumes?.map { it.root } ?: emptyList()
        val big = chosen.filter { e -> e.folder && vols.any { e.path == "$it/${e.name}" } && e.name in bigRoots }
        AlertDialog(onDismissRequest = { confirm = false }, containerColor = X.Panel,
            title = { Text("Move ${chosen.size} to the safe bin?") },
            text = {
                Text((if (big.isNotEmpty()) "${big.joinToString { it.name }} ${if (big.size == 1) "is a main folder" else "are main folders"} that apps rely on. Removing it can confuse those apps. " else "") +
                    "Everything stays in the bin for ${vm.prefs.binKeepDays} days, so you can put it back.", style = MaterialTheme.typography.bodyMedium)
            },
            confirmButton = { TextButton(onClick = {
                vm.moveToBin(chosen.map { Candidate(FileEntry(it.path, it.size, it.modified), Safety.CHECK, "Picked in folders", isFolder = it.folder) }, "Folders") { vm.refresh("explorer") }
                picked = emptySet(); confirm = false
            }) { Text(if (big.isNotEmpty()) "Move anyway" else "Move them", color = if (big.isNotEmpty()) X.Red else X.Cyan) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
    }

    if (budget && path != null) AlertDialog(onDismissRequest = { budget = false }, containerColor = X.Panel,
        title = { Text("Warn me when $title grows past") },
        text = {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(500 * Units.MB, Units.GB, 2 * Units.GB, 5 * Units.GB, 10 * Units.GB, (total * 1.25).toLong()).filter { it > 0 }.distinct().forEach { b ->
                    Chip(Units.bytes(b), folderBudget?.limit == b) { vm.setBudget(path, false, b); budget = false }
                }
            }
        },
        confirmButton = { TextButton(onClick = { budget = false }) { Text("Close") } },
        dismissButton = { if (folderBudget != null) TextButton(onClick = { vm.setBudget(path, false, null); budget = false }) { Text("Remove", color = X.Red) } })
}
