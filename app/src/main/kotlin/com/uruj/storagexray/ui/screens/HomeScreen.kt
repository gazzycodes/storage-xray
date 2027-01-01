package com.uruj.storagexray.ui.screens

import com.uruj.storagexray.ui.PrimaryButton
import androidx.compose.ui.graphics.toArgb
import com.uruj.storagexray.share.CardPart
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uruj.storagexray.core.Category
import com.uruj.storagexray.core.ForecastResult
import com.uruj.storagexray.core.Growth
import com.uruj.storagexray.core.Insight
import com.uruj.storagexray.core.InsightKind
import com.uruj.storagexray.core.FolderNames
import com.uruj.storagexray.core.Lessons
import com.uruj.storagexray.core.Point
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.share.CardStats
import com.uruj.storagexray.share.ShareCard
import com.uruj.storagexray.ui.AreaChart
import com.uruj.storagexray.ui.Dot
import com.uruj.storagexray.ui.GhostButton
import com.uruj.storagexray.ui.GlowRing
import com.uruj.storagexray.ui.Kicker
import com.uruj.storagexray.ui.Nav
import com.uruj.storagexray.ui.Panel
import com.uruj.storagexray.ui.ScanCard
import com.uruj.storagexray.ui.Screen
import com.uruj.storagexray.ui.SectionHeader
import com.uruj.storagexray.ui.WeekBars
import com.uruj.storagexray.ui.XrayViewModel
import com.uruj.storagexray.ui.theme.X
import com.uruj.storagexray.ui.theme.motion
import com.uruj.storagexray.ui.theme.pressable
import com.uruj.storagexray.ui.Chevron
import com.uruj.storagexray.ui.ShowMore
import com.uruj.storagexray.ui.WhyLink
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

@Composable
fun HomeScreen(vm: XrayViewModel, nav: Nav, askRuntime: (String) -> Unit) {
    val ctx = LocalContext.current
    val o by vm.overview.collectAsState()
    val progress by vm.progress.collectAsState()
    val perms by vm.perms.collectAsState()
    val report by vm.report.collectAsState()
    var lesson by remember { mutableStateOf<String?>(null) }
    var allInsights by remember { mutableStateOf(false) }
    val moveHint by vm.moveHint.collectAsState()
    var allWeek by remember { mutableStateOf(false) }
    val shareCard = {
        val l = o.latest
        runCatching {
            // The same parts as the ring on this screen, in the colours of the theme that's on.
            val usedB = l?.usedBytes ?: 0L
            val parts = buildList<CardPart> {
                if (o.appsBytes > 0) add(CardPart("Apps and their data", o.appsBytes, X.Violet.toArgb()))
                report?.byCategory?.entries?.sortedByDescending { it.value }?.forEach { (c, b) -> if (b > 0) add(CardPart(c.label, b, X.category(c).toArgb())) }
                val rest = usedB - sumOf { p: CardPart -> p.bytes }
                if (rest > 0) add(CardPart("System and other", rest, X.Faint.toArgb()))
            }
            ctx.startActivity(ShareCard.share(ctx, CardStats(o.freedTotal, if (l != null && l.totalBytes > 0) l.usedBytes.toFloat() / l.totalBytes else 0f,
                l?.freeBytes ?: 0, "Tracking what fills my phone with Storage X-ray", usedB, l?.totalBytes ?: 0, parts), X.palette))
        }
        Unit
    }

    val live by vm.live.collectAsState()
    val latest = o.latest
    // Before the first snapshot lands, show the live numbers the system gives us at once.
    val total = latest?.totalBytes ?: live?.total ?: 0
    val used = latest?.usedBytes ?: live?.let { it.total - it.free } ?: 0
    val free = latest?.freeBytes ?: live?.free ?: 0
    // Ring parts: apps, then file categories from the last scan, then what's left (system and other).
    val segs = buildList<Pair<Long, Color>> {
        if (o.appsBytes > 0) add(o.appsBytes to X.Violet)
        report?.byCategory?.let { by -> for (c in Category.entries) { val b = by[c] ?: 0L; if (b > 0) add(b to X.category(c)) } }
        val known = sumOf { it.first }
        if (used > known) add((used - known) to X.Faint)
        if (total > used) add((total - used) to Color.Transparent)
    }

    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Kicker("Storage X-ray")
                    Text(if (latest == null) (if (progress != null) "Taking your first snapshot" else "No snapshot yet") else "Snapshot ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(latest.time))} · ${o.snapshots} so far",
                        style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { nav.go(Screen.Settings) }) { Icon(Icons.Filled.Settings, "Settings", tint = X.Dim) }
            }
        }
        // Moving to the URUJ Labs app: one card at the top until the move is finished.
        moveHint?.let { h -> item {
            Spacer(Modifier.height(10.dp))
            Panel(glow = true) {
                when (h) {
                    XrayViewModel.MoveHint.HandOver -> {
                        Kicker("Moving to URUJ Labs", color = X.Amber)
                        Text("Storage X-ray has a new home", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                        Text("Bring your history, safe bin and rules to the new app in about a minute.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton("Start the move", Modifier.fillMaxWidth()) { nav.go(Screen.Move) }
                    }
                    is XrayViewModel.MoveHint.BringIn -> {
                        Kicker("Welcome to the new app", color = X.Amber)
                        Text(if (h.hasFile) "Your old data is ready to come over" else "Bring over your old Storage X-ray data",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                        Text(if (h.hasFile) "History, safe bin, rules, budgets and settings, checked as they arrive."
                            else "The old app saves it first; this shows you how.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton(if (h.hasFile) "Bring it over" else "Show me how", Modifier.fillMaxWidth()) { nav.go(Screen.Move) }
                    }
                    XrayViewModel.MoveHint.RemoveOld -> {
                        Kicker("Almost done", color = X.Green)
                        Text("Your data is here. Remove the old app?", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                        Text("The old Storage X-ray is still installed. Android asks you to confirm, and your files and safe bin stay.",
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton("Remove the old app", Modifier.fillMaxWidth()) {
                            com.uruj.storagexray.ui.screens.askToRemove(ctx, com.uruj.storagexray.data.Transfer.OLD_PACKAGE)
                        }
                    }
                }
            }
        } }
        item {
            GlowRing(
                fraction = if (total > 0) used.toFloat() / total else 0f, scanning = progress != null,
                segments = segs.map { it.first.toFloat() to it.second },
                modifier = Modifier.padding(vertical = 14.dp).size(268.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("USED", style = MaterialTheme.typography.labelSmall, color = X.Dim)
                    Text(if (total > 0) "${(used * 100 / total)}%" else "--", style = MaterialTheme.typography.displayLarge)
                    Text(if (total > 0) "${Units.bytes(used)} of ${Units.bytes(total)}" else "Reading storage", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("${Units.bytes(free)} free", color = X.Cyan, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        item {
            val p = progress
            if (p != null) ScanCard(p, onStop = { vm.cancelRefresh() })
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { GhostButton("Scan now") { vm.refresh() } }
        }
        // Tools sit right under the ring, so they never end up below the growing lists.
        item {
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tool(Icons.Filled.Delete, "Safe bin", if (o.binBytes > 0) Units.bytes(o.binBytes) else "Empty", Modifier.weight(1f)) { nav.go(Screen.Bin) }
                Tool(Icons.Filled.Rule, "Rules", "Auto-clean", Modifier.weight(1f)) { nav.go(Screen.Rules) }
                Tool(Icons.Filled.FolderOpen, "Folders", "Explore", Modifier.weight(1f)) { nav.go(Screen.Explorer(null)) }
                Tool(Icons.Filled.Share, "Share", if (o.freedTotal > 0) "${Units.bytes(o.freedTotal)} freed" else "Your card", Modifier.weight(1f)) { shareCard() }
            }
        }
        if (!perms.usageAccess || !perms.allFiles) item {
            Spacer(Modifier.height(14.dp))
            Panel(glow = true) {
                Kicker("Partial view", color = X.Amber)
                Spacer(Modifier.height(6.dp))
                if (!perms.usageAccess) {
                    Text("Allow usage access to see every app's true size and history.", style = MaterialTheme.typography.bodyLarge)
                    GhostButton("Allow usage access", Modifier.padding(top = 6.dp, bottom = 8.dp)) { openUsageAccess(ctx) }
                }
                if (!perms.usageAccess && android.os.Build.VERSION.SDK_INT >= 33) RestrictedHelp(ctx)
                if (!perms.allFiles) {
                    Text("Allow all files access to map folders and find duplicates.", style = MaterialTheme.typography.bodyLarge)
                    GhostButton("Allow all files access", Modifier.padding(top = 6.dp)) { openAllFiles(ctx, askRuntime) }
                }
            }
        }
        // Legend.
        item {
            SectionHeader("What's inside")
            Panel {
                LegendRow("Apps and their data", o.appsBytes, X.Violet, total) { nav.tab(Screen.Apps) }
                report?.byCategory?.entries?.sortedByDescending { it.value }?.forEach { (c, b) ->
                    LegendRow(c.label, b, X.category(c), total) { nav.go(Screen.Explorer(null)) }
                }
                val rest = (used - o.appsBytes - (report?.byCategory?.values?.sum() ?: 0)).coerceAtLeast(0)
                if (report != null && o.appsBytes > 0 && rest > 0) LegendRow("System and other", rest, X.Faint, total) { lesson = Lessons.SYSTEM.id }
                // Say what the app number already holds, so nothing looks counted twice or missing.
                val notes = buildList {
                    if (o.cacheBytes > 0) add("${Units.bytes(o.cacheBytes)} is cache")
                    report?.appMediaBytes?.takeIf { it >= Units.MB }?.let { add("${Units.bytes(it)} is app media in Android/media, like WhatsApp's") }
                }
                if (notes.isNotEmpty()) Text("Of the apps, ${notes.joinToString(", and ")}. Android counts both inside the apps.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                if (notes.isNotEmpty()) WhyLink("What counts as cache") { lesson = Lessons.CACHE.id }
                report?.otherDriveBytes?.takeIf { it >= Units.MB }?.let {
                    Text("Your SD card holds ${Units.bytes(it)} more. It isn't part of this ring.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        item { SectionHeader("Insights" + if (o.insights.size > 3) " · ${o.insights.size}" else "") }
        if (o.insights.isEmpty()) item {
            Panel {
                Text(if (o.latest == null) "Insights show up after the first scan." else "Nothing needs your attention right now.",
                    style = MaterialTheme.typography.titleMedium)
                Text("I learn how your storage grows from a snapshot each day. Forecasts, apps that refill their cache and folders that only grow appear after a few days.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
        } else {
            items(o.insights.take(if (allInsights) o.insights.size else 3)) { InsightCard(it, Modifier.animateItem(fadeInSpec = motion(), placementSpec = motion(), fadeOutSpec = motion()), onOpen = {
                // Every card opens something: the app, the folder, the bin, the share card, or the timeline.
                when {
                    it.pkg != null -> nav.go(Screen.App(it.pkg!!))
                    it.path != null -> nav.go(Screen.Explorer(it.path))
                    it.kind == InsightKind.PAUSED -> runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + ctx.packageName))) }
                    it.kind == InsightKind.BIN_PENDING -> nav.go(Screen.Bin)
                    it.kind == InsightKind.CLEANED -> shareCard()
                    it.lessonId != null -> lesson = it.lessonId
                    else -> nav.go(Screen.Timeline)
                }
            }, onLesson = { id -> lesson = id }) }
            if (o.insights.size > 3) item(key = "moreInsights") { ShowMore(o.insights.size, 3, allInsights, noun = "insights") { allInsights = !allInsights } }
        }
        item {
            SectionHeader("Grew this week", "Timeline") { nav.go(Screen.Timeline) }
            val apps = o.weekApps.filter { !it.isNew }.take(6)
            val folders = o.weekFolders.take(4)
            val rows = apps.size + folders.size
            // Three rows at first, so the chart and lessons below stay a short scroll away.
            val appCap = if (allWeek) apps.size else minOf(apps.size, 2)
            val folderCap = if (allWeek) folders.size else minOf(folders.size, 3 - appCap)
            Panel(Modifier.animateContentSize(motion())) {
                if (o.weekApps.isEmpty() && o.weekFolders.isEmpty()) Text("This fills in after a few snapshots. Come back tomorrow.", style = MaterialTheme.typography.bodyMedium)
                apps.take(appCap).forEach { c ->
                    val dataName = com.uruj.storagexray.core.KnownApps.tip(c.key)?.cacheInData?.let { "$it in data" } ?: "data"
                    ChangeRow(vm.label(c.key), if (c.isGone) "uninstalled" else c.parts(dataName), c.delta, pkg = c.key) { nav.go(Screen.App(c.key)) }
                }
                folders.take(folderCap).forEach { c ->
                    val name = FolderNames.name(c.key, vm.labels())
                    ChangeRow(if (c.rest) "Other files in $name" else name,
                        if (c.rest) "not in the folders above" else FolderNames.where(c.key, name), c.delta) { nav.go(Screen.Explorer(c.key)) }
                }
                ShowMore(rows, appCap + folderCap, allWeek) { allWeek = !allWeek }
            }
        }
        item {
            SectionHeader("Used space")
            Panel {
                val proj = (o.forecast as? ForecastResult.FillingUp)?.let { f -> Point(minOf(f.fullAt, System.currentTimeMillis() + 60 * Units.DAY_MS), minOf(total, used + f.perDay * ((minOf(f.fullAt, System.currentTimeMillis() + 60 * Units.DAY_MS) - System.currentTimeMillis()) / Units.DAY_MS))) }
                AreaChart(o.used, limit = total.takeIf { it > 0 }, projectTo = proj)
                Spacer(Modifier.height(8.dp))
                Text(forecastLine(o.forecast), style = MaterialTheme.typography.bodyMedium)
                WhyLink("How the forecast works") { lesson = Lessons.FORECAST.id }
            }
        }
        if (o.used.size >= 8) item {
            val wd = Growth.byWeekday(o.used, TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong())
            if (wd.any { it > 0 }) {
                SectionHeader("Which days it grows")
                Panel { WeekBars(wd) }
            }
        }
        item {
            SectionHeader("Learn", "All") { nav.go(Screen.Lessons) }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Lessons.all) { l -> Panel(Modifier.width(200.dp), onClick = { lesson = l.id }) {
                    Text(l.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                } }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    lesson?.let { id -> LessonDialog(vm, id) { lesson = null } }
}

fun forecastLine(f: ForecastResult): String = when (f) {
    is ForecastResult.FillingUp -> if (f.alreadyFull) "Almost no free space left." else
        "At ${Units.bytes(f.perDay)} a day, full around ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(f.fullAt))}."
    is ForecastResult.Steady -> "Steady: used space isn't really growing."
    is ForecastResult.NotEnoughData -> "A full-by date appears after about 3 days of snapshots."
}

@Composable
private fun LegendRow(label: String, bytes: Long, color: Color, total: Long, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).pressable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(color, 10.dp); Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(Units.bytes(bytes), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        if (total > 0) Text("  ${(bytes * 100 / total)}%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(44.dp))
        Chevron(size = 18.dp)
    }
}

@Composable
fun ChangeRow(name: String, detail: String, delta: Long, pkg: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).pressable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pkg != null) { com.uruj.storagexray.ui.AppIcon(pkg, 30.dp); Spacer(Modifier.width(12.dp)) }
        else { Icon(Icons.Filled.FolderOpen, null, tint = X.keyed(name), modifier = Modifier.size(22.dp)); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        Text(Units.delta(delta), color = if (delta > 0) X.Amber else X.Green, fontWeight = FontWeight.SemiBold)
        Chevron(size = 18.dp)
    }
}

@Composable
private fun InsightCard(i: Insight, modifier: Modifier = Modifier, onOpen: () -> Unit, onLesson: (String) -> Unit) {
    Panel(modifier.padding(bottom = 10.dp), onClick = onOpen, glow = i.priority >= 70, chevron = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(i.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            // Anything that isn't a plain measurement says so, so a guess never reads as a fact.
            i.confidence.tag?.let { t ->
                Text(t.uppercase(), style = MaterialTheme.typography.labelSmall, color = X.Amber,
                    modifier = Modifier.padding(start = 8.dp).border(1.dp, X.Amber.copy(alpha = 0.5f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = X.Dim)
        }
        Spacer(Modifier.height(4.dp))
        Text(i.body, style = MaterialTheme.typography.bodyMedium)
        i.lessonId?.let { id -> Lessons.byId(id)?.let { l ->
            WhyLink("Why? ${l.title}") { onLesson(id) }
        } }
    }
}

@Composable
private fun Tool(icon: ImageVector, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(X.Panel).border(1.dp, X.Cyan.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
        .pressable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(X.Cyan.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = X.Cyan, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(title, fontSize = if (X.palette.mono) 11.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        Text(sub, style = MaterialTheme.typography.labelSmall, color = X.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun LessonDialog(vm: XrayViewModel, id: String, onClose: () -> Unit) {
    val l = Lessons.byId(id) ?: return onClose()
    androidx.compose.runtime.LaunchedEffect(id) { vm.prefs.lessonsRead = vm.prefs.lessonsRead + id }
    AlertDialog(onDismissRequest = onClose, containerColor = X.Panel,
        title = { Text(l.title) }, text = { Text(l.body, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { TextButton(onClick = onClose) { Text("Got it") } })
}

