package io.github.gazzycodes.storagexray.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.draw.clip
import io.github.gazzycodes.storagexray.ui.RuleRunState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import io.github.gazzycodes.storagexray.core.Rule
import io.github.gazzycodes.storagexray.core.RuleAction
import io.github.gazzycodes.storagexray.core.RuleTarget
import io.github.gazzycodes.storagexray.core.SentFilter
import io.github.gazzycodes.storagexray.core.Units
import io.github.gazzycodes.storagexray.data.Db
import io.github.gazzycodes.storagexray.ui.Chip
import io.github.gazzycodes.storagexray.ui.EmptyNote
import io.github.gazzycodes.storagexray.ui.GhostButton
import io.github.gazzycodes.storagexray.ui.Kicker
import io.github.gazzycodes.storagexray.ui.Nav
import io.github.gazzycodes.storagexray.ui.Panel
import io.github.gazzycodes.storagexray.ui.TopBar
import io.github.gazzycodes.storagexray.ui.XrayViewModel
import io.github.gazzycodes.storagexray.ui.theme.X
import java.text.DateFormat
import java.util.Date

@Composable
fun RulesScreen(vm: XrayViewModel, nav: Nav) {
    val rules by vm.rules.collectAsState()
    val runs by vm.ruleRuns.collectAsState()
    val scanning by vm.progress.collectAsState()
    var editing by remember { mutableStateOf<Rule?>(null) }
    var deleting by remember { mutableStateOf<Db.RuleRow?>(null) }
    LaunchedEffect(Unit) { vm.reload() }

    Column(Modifier.fillMaxWidth()) {
        TopBar("Auto-clean rules", onBack = { nav.back() }) {
            IconButton(onClick = { editing = Rule(name = "", target = RuleTarget.WHATSAPP_VIDEOS, olderThanDays = 30, enabled = true) }) {
                Icon(Icons.Filled.Add, "Add a rule", tint = X.Cyan)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            item {
                Text("Rules run on their own a few times a day. Whatever they remove goes to the safe bin first, so nothing is lost for ${vm.prefs.binKeepDays} days.",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
            }
            if (rules.isEmpty()) item { EmptyNote("No rules yet", "Tap + to add one.") }
            items(rules, key = { it.rule.id }) { row ->
                val r = row.rule
                Panel(Modifier.padding(bottom = 10.dp), onClick = { editing = r }, glow = r.enabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name.ifBlank { r.target.label }, style = MaterialTheme.typography.titleMedium)
                            // The name already says what it matches, so the line under it only says what happens.
                            val d = describe(r)
                            Text(if (r.name.isNotBlank()) d.substringAfterLast(": ").replaceFirstChar { it.uppercase() } else d,
                                style = MaterialTheme.typography.bodySmall, color = if (d.endsWith("only tell me")) X.Dim else X.Amber)
                        }
                        Switch(r.enabled, { vm.saveRule(r.copy(enabled = it)) },
                            colors = SwitchDefaults.colors(checkedTrackColor = X.Cyan, checkedThumbColor = X.Bg, uncheckedTrackColor = X.Panel2, uncheckedBorderColor = X.Line))
                    }
                    if (row.lastRun > 0) Text("Last ran ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(row.lastRun))}: " +
                        if (row.lastCount == 0) "nothing matched" else "${Units.count(row.lastCount, "file")}, ${Units.bytes(row.lastBytes)}",
                        style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = X.Dim, modifier = Modifier.padding(top = 8.dp))
                    val run = runs[r.id]
                    if (run != null) RunStatus(run, onUndo = { ids -> vm.undoRuleRun(r.id, ids) }, onDismiss = { vm.clearRuleRun(r.id) })
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val busy = run == RuleRunState.Waiting || run == RuleRunState.Running
                        GhostButton(when (run) { RuleRunState.Waiting -> "Waiting…"; RuleRunState.Running -> "Running…"; else -> "Run now" },
                            color = if (busy) X.Dim else X.Cyan) { if (!busy) vm.runRuleNow(r.id) }
                        GhostButton("Delete", color = X.Dim) { deleting = row }
                    }
                    if (run == null && scanning != null) Text("A scan is running. Run now will wait for it, so the rule sees fresh files.",
                        style = MaterialTheme.typography.bodySmall, color = X.Dim, modifier = Modifier.padding(top = 6.dp))
                }
            }
            item { Spacer(Modifier.height(28.dp)) }
        }
    }

    editing?.let { RuleEditor(vm, it, onClose = { editing = null }) }
    deleting?.let { row ->
        AlertDialog(onDismissRequest = { deleting = null }, containerColor = X.Panel,
            title = { Text("Delete this rule?") }, text = { Text(row.rule.name.ifBlank { row.rule.target.label }) },
            confirmButton = { TextButton(onClick = { vm.deleteRule(row.rule.id); deleting = null }) { Text("Delete", color = X.Red) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun RunStatus(run: RuleRunState, onUndo: (List<Long>) -> Unit, onDismiss: () -> Unit) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val tint = when (run) {
        RuleRunState.Waiting -> X.Amber
        RuleRunState.Running -> X.Cyan
        is RuleRunState.Done -> if (run.found) X.Green else X.Dim
    }
    Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(shape).background(tint.copy(alpha = 0.10f))
        .border(1.dp, tint.copy(alpha = 0.35f), shape).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (run !is RuleRunState.Done) CircularProgressIndicator(color = tint, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        else Icon(if (run.found) Icons.Filled.CheckCircle else Icons.Filled.Info, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(when (run) {
            RuleRunState.Waiting -> "Waiting for the scan to finish, then this rule runs"
            RuleRunState.Running -> "Running this rule now"
            is RuleRunState.Done -> run.text
        }, style = MaterialTheme.typography.bodyMedium, color = if (run is RuleRunState.Done && !run.found) X.Dim else X.Text, modifier = Modifier.weight(1f))
        if (run is RuleRunState.Done) {
            if (run.undo.isNotEmpty()) TextButton(onClick = { onUndo(run.undo) }) { Text("Undo", color = X.Cyan) }
            else IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) { Icon(Icons.Filled.Close, "Dismiss", tint = X.Faint, modifier = Modifier.size(16.dp)) }
        }
    }
}

fun describe(r: Rule): String = buildString {
    append(r.target.label.replaceFirstChar { it.uppercase() })
    if (r.target == RuleTarget.FOLDER && r.folder.isNotBlank()) append(" ${r.folder}")
    if (r.sent != SentFilter.ANY) append(", ${r.sent.label.lowercase()}")
    append(" older than ${r.olderThanDays} days")
    if (r.minBytes > 0) append(", over ${Units.bytes(r.minBytes)}")
    append(if (r.action == RuleAction.BIN) ": move to safe bin" else ": only tell me")
}

private val chatTargets = setOf(RuleTarget.WHATSAPP_VIDEOS, RuleTarget.WHATSAPP_IMAGES, RuleTarget.WHATSAPP_DOCUMENTS, RuleTarget.WHATSAPP_VOICE, RuleTarget.WHATSAPP_ALL)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditor(vm: XrayViewModel, start: Rule, onClose: () -> Unit) {
    var r by remember { mutableStateOf(start) }
    var preview by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var checking by remember { mutableStateOf(false) }
    val valid = r.target != RuleTarget.FOLDER || r.folder.isNotBlank()
    AlertDialog(onDismissRequest = onClose, containerColor = X.Panel,
        title = { Text(if (start.id == 0L) "New rule" else "Edit rule") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(r.name, { r = r.copy(name = it); preview = null }, label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Kicker("What", Modifier.padding(top = 12.dp, bottom = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RuleTarget.entries.forEach { t -> Chip(t.label, r.target == t) { r = r.copy(target = t, sent = if (t in chatTargets) r.sent else SentFilter.ANY); preview = null } }
                }
                if (r.target == RuleTarget.FOLDER) OutlinedTextField(r.folder, { r = r.copy(folder = it.trim().trim('/')); preview = null },
                    label = { Text("Folder, like Movies/Edits") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                if (r.target in chatTargets) {
                    Kicker("Whose", Modifier.padding(top = 12.dp, bottom = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SentFilter.entries.forEach { s -> Chip(s.label, r.sent == s) { r = r.copy(sent = s); preview = null } }
                    }
                }
                Kicker("Older than", Modifier.padding(top = 12.dp, bottom = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7, 14, 30, 60, 90, 180, 365).forEach { d -> Chip("$d days", r.olderThanDays == d) { r = r.copy(olderThanDays = d); preview = null } }
                }
                Kicker("Bigger than", Modifier.padding(top = 12.dp, bottom = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0L, 1 * Units.MB, 10 * Units.MB, 50 * Units.MB, 100 * Units.MB).forEach { b ->
                        Chip(if (b == 0L) "Any size" else Units.bytes(b), r.minBytes == b) { r = r.copy(minBytes = b); preview = null }
                    }
                }
                Kicker("Then", Modifier.padding(top = 12.dp, bottom = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RuleAction.entries.forEach { a -> Chip(a.label, r.action == a) { r = r.copy(action = a) } }
                }
                Spacer(Modifier.height(12.dp))
                Text(describe(r), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                GhostButton(if (checking) "Checking…" else "What would it match now?") {
                    if (!checking && valid) { checking = true; vm.previewRule(r) { n, b -> preview = n to b; checking = false } }
                }
                preview?.let { (n, b) ->
                    Text(when { n < 0 -> "Scan first to see what it matches"; n == 0 -> "Nothing matches right now"; else -> "$n files, ${Units.bytes(b)}" },
                        color = if (n > 0) X.Amber else X.Dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { vm.saveRule(r); onClose() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}
