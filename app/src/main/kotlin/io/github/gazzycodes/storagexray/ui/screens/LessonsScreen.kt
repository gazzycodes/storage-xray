package io.github.gazzycodes.storagexray.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.gazzycodes.storagexray.core.Lessons
import io.github.gazzycodes.storagexray.ui.Dot
import io.github.gazzycodes.storagexray.ui.Nav
import io.github.gazzycodes.storagexray.ui.Panel
import io.github.gazzycodes.storagexray.ui.TopBar
import io.github.gazzycodes.storagexray.ui.XrayViewModel
import io.github.gazzycodes.storagexray.ui.theme.X

@Composable
fun LessonsScreen(vm: XrayViewModel, nav: Nav) {
    var open by remember { mutableStateOf<String?>(null) }
    var read by remember { mutableStateOf(vm.prefs.lessonsRead) }
    Column(Modifier.fillMaxWidth()) {
        TopBar("Learn about storage", onBack = { nav.back() })
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            item { Text("Short answers to what fills a phone up, and what's safe to do about it.", style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(12.dp)) }
            items(Lessons.all, key = { it.id }) { l ->
                Panel(Modifier.padding(bottom = 10.dp), onClick = { open = l.id }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(if (l.id in read) X.Faint else X.Cyan)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(l.title, style = MaterialTheme.typography.titleMedium)
                            Text(l.body, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(28.dp)) }
        }
    }
    open?.let { LessonDialog(vm, it) { open = null; read = vm.prefs.lessonsRead } }
}
