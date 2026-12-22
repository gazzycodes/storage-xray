package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.theme.pressable
import com.uruj.storagexray.ui.theme.motion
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uruj.storagexray.core.BinMath
import com.uruj.storagexray.core.Lessons
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.ui.EmptyNote
import com.uruj.storagexray.ui.GhostButton
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Panel
import com.uruj.storagexray.ui.PrimaryButton
import com.uruj.storagexray.ui.Thumb
import com.uruj.storagexray.ui.TopBar
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.theme.X
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

@Composable
fun BinScreen(vm: XrayViewModel, nav: Nav) {
    val items by vm.binItems.collectAsState()
    val scan by vm.scan.collectAsState()
    var picked by remember { mutableStateOf(setOf<Long>()) }
    var confirmEmpty by remember { mutableStateOf<List<com.uruj.storagexray.core.BinItem>?>(null) }
    var lesson by remember { mutableStateOf<String?>(null) }
    val now = System.currentTimeMillis()
    val sorted = items.sortedByDescending { it.binnedAt }
    val chosen = sorted.filter { it.id in picked }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar("Safe bin", onBack = { nav.back() }) {
                TextButton(onClick = { lesson = Lessons.SAFE_BIN.id }) { Text("How it works", color = X.Cyan) }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp)) {
                item {
                    Column(Modifier.padding(horizontal = 4.dp)) {
                        Text(Units.bytes(items.sumOf { it.size }), style = MaterialTheme.typography.displayLarge)
                        Text("waiting in the bin. Each item is deleted for good after ${vm.prefs.binKeepDays} days.", style = MaterialTheme.typography.bodyMedium)
                        val days = BinMath.freesByDay(items, TimeZone.getDefault().getOffset(now).toLong())
                        if (days.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Panel {
                                days.entries.take(5).forEach { (day, b) ->
                                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                        Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(day)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                        Text("frees ${Units.bytes(b)}", style = MaterialTheme.typography.bodyMedium, color = X.Green)
                                    }
                                }
                            }
                        }
                        if (items.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GhostButton(if (picked.size == items.size) "Pick none" else "Pick all", Modifier.weight(1f)) {
                                    picked = if (picked.size == items.size) emptySet() else items.map { it.id }.toSet()
                                }
                                GhostButton("Empty now", Modifier.weight(1f), color = X.Red) { confirmEmpty = items }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (items.isEmpty()) item { EmptyNote("The bin is empty", "Things you remove wait here so you can change your mind.") }
                items(sorted, key = { it.id }) { b ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).animateItem(fadeInSpec = motion(), placementSpec = motion(), fadeOutSpec = motion())
                        .pressable(role = androidx.compose.ui.semantics.Role.Checkbox) { picked = if (b.id in picked) picked - b.id else picked + b.id }
                        .padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(b.id in picked, { picked = if (b.id in picked) picked - b.id else picked + b.id },
                            colors = CheckboxDefaults.colors(checkedColor = X.Cyan, uncheckedColor = X.Faint, checkmarkColor = X.Bg))
                        if (!b.isFolder) Thumb(b.binPath, sizeDp = 44.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(b.originalPath.substringAfterLast('/'), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(shownPath(b.originalPath, scan).substringBeforeLast('/', ""), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val left = ((b.expiresAt - now) / Units.DAY_MS).coerceAtLeast(0)
                            Text("${b.source} · ${if (left == 0L) "goes today" else "$left days left"}", style = MaterialTheme.typography.labelSmall,
                                color = if (left <= 1) X.Amber else X.Dim)
                        }
                        Text(Units.bytes(b.size), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item { Spacer(Modifier.height(120.dp)) }
            }
        }
        if (chosen.isNotEmpty()) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(X.Panel).navigationBarsPadding().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Put back ${chosen.size}", Modifier.weight(1f)) { vm.restore(chosen); picked = emptySet() }
            GhostButton("Delete for good", Modifier.weight(1f), color = X.Red) { confirmEmpty = chosen }
        }
    }

    confirmEmpty?.let { list ->
        AlertDialog(onDismissRequest = { confirmEmpty = null }, containerColor = X.Panel,
            title = { Text("Delete ${list.size} for good?") },
            text = { Text("This frees ${Units.bytes(list.sumOf { it.size })} and can't be undone.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { vm.purge(list); picked = picked - list.map { it.id }.toSet(); confirmEmpty = null }) { Text("Delete", color = X.Red) } },
            dismissButton = { TextButton(onClick = { confirmEmpty = null }) { Text("Cancel") } })
    }
    lesson?.let { LessonDialog(vm, it) { lesson = null } }
}
