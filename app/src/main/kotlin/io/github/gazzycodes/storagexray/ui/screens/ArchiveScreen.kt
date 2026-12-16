package io.github.gazzycodes.storagexray.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gazzycodes.storagexray.core.Candidate
import io.github.gazzycodes.storagexray.core.FileEntry
import io.github.gazzycodes.storagexray.core.Safety
import io.github.gazzycodes.storagexray.core.Units
import io.github.gazzycodes.storagexray.ui.GhostButton
import io.github.gazzycodes.storagexray.ui.Kicker
import io.github.gazzycodes.storagexray.ui.MeterBar
import io.github.gazzycodes.storagexray.ui.Nav
import io.github.gazzycodes.storagexray.ui.Panel
import io.github.gazzycodes.storagexray.ui.PrimaryButton
import io.github.gazzycodes.storagexray.ui.TopBar
import io.github.gazzycodes.storagexray.ui.XrayViewModel
import io.github.gazzycodes.storagexray.ui.theme.X

@Composable
fun ArchiveScreen(vm: XrayViewModel, nav: Nav, files: List<FileEntry>) {
    val flow by vm.archive.collectAsState()
    val st by flow.collectAsState()
    val total = files.sumOf { it.size }
    var moved by remember { mutableStateOf(setOf<String>()) }
    val doneFiles = files.filter { it.path in st.done }
    val toBin = doneFiles.filter { it.path !in moved }
    // The server only runs while this screen is open.
    DisposableEffect(Unit) { onDispose { vm.stopArchive() } }

    Column(Modifier.fillMaxWidth()) {
        TopBar("Copy to computer", onBack = { nav.back() })
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            item {
                Text("${Units.count(files.size, "file")} · ${Units.bytes(total)}", style = MaterialTheme.typography.headlineMedium)
                Text("Your computer downloads them over Wi-Fi with a browser. Nothing goes through the internet.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(14.dp))
                if (!st.running) {
                    if (st.error.isNotBlank()) Text(st.error, color = X.Amber, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
                    PrimaryButton(if (st.done.isEmpty()) "Start sharing" else "Share again", Modifier.fillMaxWidth()) { vm.startArchive(files) }
                    Text("Your phone and computer need to be on the same Wi-Fi, or the computer on your phone's hotspot.", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp))
                } else Panel(glow = true) {
                    Kicker("On your computer, open")
                    Text(st.url, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 22.sp), color = X.Cyan)
                    Spacer(Modifier.height(10.dp))
                    Kicker("Then type this code")
                    Text(st.code.chunked(3).joinToString(" "), style = MaterialTheme.typography.displayLarge.copy(fontFamily = FontFamily.Monospace), color = X.Text)
                    Spacer(Modifier.height(10.dp))
                    MeterBar(if (total > 0) (doneFiles.sumOf { it.size }.toFloat() / total) else 0f, color = X.Green, modifier = Modifier.fillMaxWidth())
                    Text("${doneFiles.size} of ${files.size} downloaded · ${Units.bytes(st.sentBytes)} sent", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(10.dp))
                    GhostButton("Stop sharing", color = X.Dim) { vm.stopArchive() }
                }
                if (toBin.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Move ${toBin.size} copied to safe bin · ${Units.bytes(toBin.sumOf { it.size })}", Modifier.fillMaxWidth()) {
                        vm.moveToBin(toBin.map { Candidate(it, Safety.SAFE, "Copied to your computer") }, "Copied to computer")
                        moved = moved + toBin.map { it.path }
                    }
                    Text("Only files your computer finished downloading. Check they open on the computer first.", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(16.dp))
            }
            items(files, key = { it.path }) { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.CheckCircle, null, tint = if (f.path in st.done) X.Green else X.Line)
                    Text(f.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(Units.bytes(f.size), style = MaterialTheme.typography.bodySmall)
                }
            }
            item { Spacer(Modifier.height(30.dp)) }
        }
    }
}
