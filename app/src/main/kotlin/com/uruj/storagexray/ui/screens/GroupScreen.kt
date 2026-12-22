package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.theme.pressable
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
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
import com.uruj.storagexray.core.Candidate
import com.uruj.storagexray.core.FinderKind
import com.uruj.storagexray.core.MediaType
import com.uruj.storagexray.core.Classifier
import com.uruj.storagexray.core.Safety
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.scan.ScanResult
import com.uruj.storagexray.ui.Chip
import com.uruj.storagexray.ui.EmptyNote
import com.uruj.storagexray.ui.GhostButton
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.PrimaryButton
import com.uruj.storagexray.ui.SafetyBadge
import com.uruj.storagexray.ui.Screen
import com.uruj.storagexray.ui.Thumb
import com.uruj.storagexray.ui.TopBar
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.rememberOpener
import com.uruj.storagexray.ui.theme.X

/** Path shown to people: relative to the storage it is on, with "SD card" in front when it isn't the phone. */
fun shownPath(path: String, scan: ScanResult?): String {
    val v = scan?.volumes?.firstOrNull { path == it.root || path.startsWith(it.root + "/") } ?: return path
    val rel = path.removePrefix(v.root).trimStart('/')
    return if (v.primary) rel.ifEmpty { "Phone storage" } else "${v.label}/$rel"
}

fun isShrinkable(path: String): Boolean {
    val ext = path.substringAfterLast('.', "").lowercase()
    return ext in setOf("jpg", "jpeg", "webp") || Classifier.mediaType(ext) == MediaType.VIDEO
}

@Composable
fun GroupScreen(vm: XrayViewModel, nav: Nav, kind: FinderKind) {
    val report by vm.report.collectAsState()
    val scan by vm.scan.collectAsState()
    val shrinking by vm.shrinking.collectAsState()
    val open = rememberOpener(vm)
    val group = report?.group(kind)
    val all = group?.candidates ?: emptyList()
    var filter by remember { mutableStateOf<Safety?>(null) }
    var selected by remember(kind) { mutableStateOf(all.filter { it.preselected }.map { it.file.path }.toSet()) }
    var confirmBin by remember { mutableStateOf(false) }
    var askShrink by remember { mutableStateOf(false) }
    val shown = all.filter { filter == null || it.safety == filter }
    val chosen = all.filter { it.file.path in selected }
    val chosenBytes = chosen.sumOf { it.file.size }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(kind.title, onBack = { nav.back() })
            if (group == null || all.isEmpty()) {
                Box(Modifier.padding(18.dp)) { EmptyNote("Nothing here now", "Run a new scan to look again.") }
                return@Column
            }
            Column(Modifier.padding(horizontal = 18.dp)) {
                Text(group.subtitle, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("All ${all.size}", filter == null) { filter = null }
                    Safety.entries.forEach { s ->
                        val n = all.count { it.safety == s }
                        if (n > 0) Chip("${s.label} $n", filter == s) { filter = s }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${chosen.size} picked · ${Units.bytes(chosenBytes)}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { selected = selected + shown.map { it.file.path } }) { Text("Pick all", color = X.Cyan) }
                    TextButton(onClick = { selected = selected - shown.map { it.file.path }.toSet() }) { Text("None", color = X.Dim) }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
                items(shown, key = { it.file.path }) { c ->
                    CandidateRow(c, shownPath(c.file.path, scan), c.file.path in selected,
                        onToggle = { selected = if (c.file.path in selected) selected - c.file.path else selected + c.file.path },
                        onOpen = { if (c.isFolder) nav.go(Screen.Explorer(c.file.path)) else open(c.file.path) })
                }
                item { Spacer(Modifier.height(140.dp)) }
            }
        }
        if (group != null && all.isNotEmpty()) Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(X.Panel).navigationBarsPadding().padding(14.dp)) {
            shrinking?.let {
                Text(it.step, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
            }
            PrimaryButton(if (chosen.isEmpty()) "Pick something to remove" else "Move ${chosen.size} to safe bin · ${Units.bytes(chosenBytes)}",
                Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty()) {
                if (chosen.any { it.safety != Safety.SAFE }) confirmBin = true
                else { vm.moveToBin(chosen, kind.title); selected = selected - chosen.map { it.file.path }.toSet() }
            }
            val files = chosen.filter { !it.isFolder }
            if (files.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Copy to computer", Modifier.weight(1f)) { nav.go(Screen.Archive(files.map { it.file })) }
                    if (files.any { isShrinkable(it.file.path) } && shrinking == null)
                        GhostButton("Shrink", Modifier.weight(1f), color = X.Violet) { askShrink = true }
                }
            }
        }
    }

    if (confirmBin) {
        val careful = chosen.count { it.safety == Safety.CAREFUL }
        val check = chosen.count { it.safety == Safety.CHECK }
        AlertDialog(onDismissRequest = { confirmBin = false }, containerColor = X.Panel,
            title = { Text("Move ${chosen.size} to the safe bin?") },
            text = {
                Text(buildString {
                    if (careful > 0) append("$careful could be the only copy of something personal. ")
                    if (check > 0) append("$check are worth a quick look. ")
                    append("They stay in the bin for ${vm.prefs.binKeepDays} days and you can put them back any time before that.")
                }, style = MaterialTheme.typography.bodyMedium)
            },
            confirmButton = { TextButton(onClick = {
                vm.moveToBin(chosen, kind.title); selected = selected - chosen.map { it.file.path }.toSet(); confirmBin = false
            }) { Text("Move them") } },
            dismissButton = { TextButton(onClick = { confirmBin = false }) { Text("Cancel") } })
    }

    if (askShrink) {
        val items = chosen.filter { !it.isFolder && isShrinkable(it.file.path) }.map { it.file }
        val videos = items.count { Classifier.mediaType(it.extension) == MediaType.VIDEO }
        AlertDialog(onDismissRequest = { askShrink = false }, containerColor = X.Panel,
            title = { Text("Shrink ${items.size} ${if (items.size == 1) "file" else "files"}?") },
            text = {
                Text("Photos are saved again at high quality. " +
                    (if (videos > 0) "Videos are made smaller, which takes a while and works best while charging. " else "") +
                    "Each original goes to the safe bin, and a file that wouldn't get at least 20% smaller is left alone.",
                    style = MaterialTheme.typography.bodyMedium)
            },
            confirmButton = {
                Row {
                    if (videos > 0) TextButton(onClick = { vm.shrink(items, 720); askShrink = false }) { Text("Smaller (720p)") }
                    TextButton(onClick = { vm.shrink(items, 1080); askShrink = false }) { Text(if (videos > 0) "Sharp (1080p)" else "Shrink") }
                }
            },
            dismissButton = { TextButton(onClick = { askShrink = false }) { Text("Cancel") } })
    }
}

@Composable
private fun CandidateRow(c: Candidate, shown: String, checked: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).pressable(role = androidx.compose.ui.semantics.Role.Checkbox, onClick = onToggle).padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, { onToggle() }, colors = CheckboxDefaults.colors(checkedColor = X.Cyan, uncheckedColor = X.Faint, checkmarkColor = X.Bg))
        // The picture opens the file; the corner mark says so.
        Box(Modifier.clip(RoundedCornerShape(12.dp)).pressable(onClick = onOpen)) {
            if (c.isFolder) Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(X.Panel2), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Folder, null, tint = X.Dim)
            } else Thumb(c.file.path)
            Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(18.dp).clip(RoundedCornerShape(6.dp)).background(X.Bg.copy(alpha = 0.75f)),
                contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open", tint = X.Cyan, modifier = Modifier.size(12.dp)) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(shown.substringBeforeLast('/', ""), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                SafetyBadge(c.safety)
                Spacer(Modifier.width(6.dp))
                Text(c.reason, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(Units.bytes(c.file.size), style = MaterialTheme.typography.bodyMedium)
    }
}
