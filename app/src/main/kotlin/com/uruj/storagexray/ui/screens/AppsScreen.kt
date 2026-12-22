package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.theme.pressable
import com.uruj.storagexray.ui.Chevron
import com.uruj.storagexray.ui.theme.motion
import androidx.compose.foundation.layout.Box
import com.uruj.storagexray.ui.Dot
import com.uruj.storagexray.ui.AppIcon
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uruj.storagexray.core.RefillVerdict
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.ui.AppRow
import com.uruj.storagexray.ui.Chip
import com.uruj.storagexray.ui.EmptyNote
import com.uruj.storagexray.ui.Kicker
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Screen
import com.uruj.storagexray.ui.StackBar
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.theme.X

private enum class AppSort(val label: String) { SIZE("Biggest"), GROWTH("Grew this week"), CACHE("Most cache"), UNUSED("Least used") }

@Composable
fun AppsScreen(vm: XrayViewModel, nav: Nav) {
    val apps by vm.apps.collectAsState()
    val perms by vm.perms.collectAsState()
    var sort by rememberSaveable { mutableStateOf(AppSort.SIZE) }
    var query by rememberSaveable { mutableStateOf("") }
    var system by remember { mutableStateOf(vm.prefs.showSystemApps) }
    val shown = remember(apps, sort, query, system) {
        apps.asSequence()
            .filter { system || !it.info.system || it.info.updatedSystem || (it.size?.total ?: 0) > 200 * Units.MB }
            .filter { query.isBlank() || it.info.label.contains(query, true) || it.info.pkg.contains(query, true) }
            .sortedByDescending {
                when (sort) {
                    AppSort.SIZE -> it.size?.total ?: 0
                    AppSort.GROWTH -> it.weekDelta
                    AppSort.CACHE -> it.size?.cacheBytes ?: 0
                    AppSort.UNUSED -> -(it.lastUsed ?: Long.MAX_VALUE)
                }
            }.toList()
    }
    val max = shown.maxOfOrNull { it.size?.total ?: 0 }?.coerceAtLeast(1) ?: 1
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        item {
            Kicker("Apps", Modifier.padding(top = 14.dp))
            Text("${shown.size} apps · ${Units.bytes(shown.sumOf { it.size?.total ?: 0 })}", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(query, { query = it }, placeholder = { Text("Search apps") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = X.Line, focusedBorderColor = X.Cyan))
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AppSort.entries) { s -> Chip(s.label, sort == s) { sort = s } }
                item { Chip("System apps", system) { system = !system; vm.prefs.showSystemApps = system } }
            }
            Spacer(Modifier.height(12.dp))
            BarLegend()
            Spacer(Modifier.height(6.dp))
            if (!perms.usageAccess) EmptyNote("Sizes need usage access", "Allow it from the X-ray tab to see each app's size, data and cache.")
        }
        items(shown, key = { it.info.pkg }) { row -> Box(Modifier.animateItem(fadeInSpec = motion(), placementSpec = motion(), fadeOutSpec = motion())) { AppListRow(row, max) { nav.go(Screen.App(row.info.pkg)) } } }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun AppListRow(r: AppRow, max: Long, onClick: () -> Unit) {
    val s = r.size
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).pressable(onClick = onClick).padding(vertical = 9.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AppIcon(r.info.pkg, 42.dp, Modifier.alpha(if (r.info.enabled) 1f else 0.4f))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.info.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val tags = buildList {
                        if (r.watch != null && r.refill?.isRefiller != true) add("watching for a refill")
                        if (r.refill?.isRefiller == true) add(if (r.refill.bucket == com.uruj.storagexray.core.RefillBucket.DATA) "refills its data" else "refills its cache")
                        if (!r.info.enabled) add("frozen")
                        if (r.budget?.over == true) add("over budget")
                        r.lastUsed?.let { val d = (System.currentTimeMillis() - it) / Units.DAY_MS; if (d >= 30) add("unused $d days") }
                    }
                    if (tags.isNotEmpty()) Text(tags.joinToString(" · "), color = X.Amber, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(s?.let { Units.bytes(it.total) } ?: "--", fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                    if (r.weekDelta != 0L) Text(Units.delta(r.weekDelta), color = if (r.weekDelta > 0) X.Amber else X.Green, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
                Chevron(size = 18.dp)
            }
            if (s != null) {
                Spacer(Modifier.height(6.dp))
                Row { StackBar(listOf(s.appBytes to X.Violet, (s.dataBytes - s.cacheBytes).coerceAtLeast(0) to X.Cyan, s.cacheBytes to X.Amber),
                    Modifier.fillMaxWidth((s.total.toFloat() / max).coerceIn(0.02f, 1f)), height = 4.dp) }
            }
        }
    }
}

@Composable
private fun BarLegend() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for ((l, c) in listOf("App" to X.Violet, "Data" to X.Cyan, "Cache" to X.Amber)) Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(c, 7.dp); Spacer(Modifier.width(5.dp)); Text(l, fontSize = 11.sp, color = X.Dim, fontFamily = FontFamily.Monospace)
        }
    }
}
