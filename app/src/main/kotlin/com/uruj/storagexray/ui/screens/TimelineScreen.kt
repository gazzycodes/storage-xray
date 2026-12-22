package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.theme.pressable
import com.uruj.storagexray.ui.Chevron
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.uruj.storagexray.core.Growth
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.ui.Dot
import com.uruj.storagexray.ui.EmptyNote
import com.uruj.storagexray.ui.Kicker
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Screen
import com.uruj.storagexray.ui.TopBar
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.theme.X
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Row2(val time: Long, val title: String, val detail: String, val color: Color, val pkg: String?)

@Composable
fun TimelineScreen(vm: XrayViewModel, nav: Nav) {
    val o by vm.overview.collectAsState()
    var rows by remember { mutableStateOf<List<Row2>?>(null) }
    LaunchedEffect(o) {
        rows = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val history = vm.db.history(now - 90 * Units.DAY_MS, withFolders = false)
            val jumps = Growth.jumps(history, 500 * Units.MB).map { (t, c) ->
                Row2(t, "${vm.label(c.key)} grew ${Units.bytes(c.delta)}", c.parts(), X.Amber, c.key)
            }
            val events = vm.db.events(now - 90 * Units.DAY_MS).map { e ->
                val color = when (e.kind) {
                    "freed", "cache", "shrink" -> X.Green
                    "binned" -> X.Cyan
                    "restored" -> X.Violet
                    "install", "reinstall" -> X.Blue
                    "uninstall" -> X.Faint
                    else -> X.Dim
                }
                Row2(e.time, e.title, if (e.bytes > 0) Units.bytes(e.bytes) else "", color, e.pkg)
            }
            (jumps + events).sortedByDescending { it.time }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        TopBar("Timeline", onBack = { nav.back() })
        val list = rows
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            item { Text("The last 90 days: installs, big jumps and everything you cleaned.", style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(12.dp)) }
            if (list != null && list.isEmpty()) item { EmptyNote("Nothing yet", "Check back after a few days of snapshots.") }
            val byDay = (list ?: emptyList()).groupBy { DateFormat.getDateInstance(DateFormat.FULL).format(Date(it.time)) }
            byDay.forEach { (day, entries) ->
                item(key = "d$day") { Kicker(day, Modifier.padding(top = 14.dp, bottom = 6.dp), color = X.Dim) }
                items(entries.size) { i ->
                    val r = entries[i]
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).let { m -> if (r.pkg != null) m.pressable { nav.go(Screen.App(r.pkg)) } else m }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Dot(r.color)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.title, style = MaterialTheme.typography.bodyLarge)
                            if (r.detail.isNotBlank()) Text(r.detail, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(r.time)), style = MaterialTheme.typography.labelSmall, color = X.Faint)
                        if (r.pkg != null) Chevron(size = 18.dp)
                    }
                }
            }
            item { Spacer(Modifier.height(28.dp)) }
        }
    }
}
