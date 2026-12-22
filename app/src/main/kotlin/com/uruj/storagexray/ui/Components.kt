package com.uruj.storagexray.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uruj.storagexray.core.Point
import com.uruj.storagexray.core.Safety
import com.uruj.storagexray.ui.theme.Motion
import com.uruj.storagexray.ui.theme.X
import com.uruj.storagexray.ui.theme.loopingFloat
import com.uruj.storagexray.ui.theme.motion
import com.uruj.storagexray.ui.theme.pressable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The big ring: used space as coloured arcs inside a dial of tick marks, with a scanning sweep while
 * a refresh runs. It always draws a true circle, centred in whatever space it is given.
 */
@Composable
fun GlowRing(fraction: Float, scanning: Boolean, modifier: Modifier = Modifier, segments: List<Pair<Float, Color>> = emptyList(), content: @Composable () -> Unit) {
    val anim by animateFloatAsState(fraction.coerceIn(0f, 1f), motion(900), label = "ring")
    // The sweep loops only while a scan runs; an idle home screen draws no frames.
    val sweep = if (scanning) loopingFloat(0f, 360f, 1800, still = 0f) else 0f
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val d = size.minDimension
            val c = Offset(size.width / 2, size.height / 2)
            val stroke = d * 0.055f
            val tickOuter = d / 2
            val tickInner = tickOuter - d * 0.025f
            val ringR = tickInner - d * 0.035f - stroke / 2
            val tl = Offset(c.x - ringR, c.y - ringR)
            val arc = Size(ringR * 2, ringR * 2)
            drawCircle(Brush.radialGradient(listOf(X.Cyan.copy(alpha = 0.10f), Color.Transparent), center = c, radius = d / 2), radius = d / 2, center = c)
            // Dial ticks: every 6 degrees, a longer one every 30.
            for (i in 0 until 60) {
                val a = Math.toRadians(i * 6.0 - 90)
                val inner = if (i % 5 == 0) tickInner - d * 0.012f else tickInner
                val lit = i / 60f <= anim
                drawLine(if (lit) X.Cyan.copy(alpha = 0.55f) else X.Line, Offset(c.x + inner * cos(a).toFloat(), c.y + inner * sin(a).toFloat()),
                    Offset(c.x + tickOuter * cos(a).toFloat(), c.y + tickOuter * sin(a).toFloat()), strokeWidth = if (i % 5 == 0) 3f else 1.6f)
            }
            drawArc(X.Line, 0f, 360f, false, tl, arc, style = Stroke(stroke))
            val total = segments.sumOf { it.first.toDouble() }.toFloat()
            if (segments.isNotEmpty() && total > 0f) {
                var start = -90f
                for ((f, col) in segments) {
                    val sw = 360f * f / total * anim
                    if (col != Color.Transparent && sw > 0.3f) drawArc(col, start, (sw - 1.2f).coerceAtLeast(0.4f), false, tl, arc, style = Stroke(stroke, cap = StrokeCap.Butt))
                    start += 360f * f / total * anim
                }
            } else if (anim > 0f) {
                drawArc(Brush.sweepGradient(listOf(X.Cyan, X.Violet, X.Cyan), center = c), -90f, 360f * anim, false, tl, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            if (scanning) {
                val r2 = ringR + stroke
                drawArc(Brush.sweepGradient(listOf(Color.Transparent, X.Cyan.copy(alpha = 0.85f), Color.Transparent), center = c),
                    sweep - 40f, 80f, false, Offset(c.x - r2, c.y - r2), Size(r2 * 2, r2 * 2), style = Stroke(stroke * 0.22f, cap = StrokeCap.Round))
            }
        }
        content()
    }
}

/** A faint engineering grid with a soft glow at the top, drawn behind every screen. */
@Composable
fun GridBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val step = 28.dp.toPx()
        val line = X.Line.copy(alpha = 0.35f)
        var x = 0f
        while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
        var y = 0f
        while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1f); y += step }
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, X.Bg.copy(alpha = 0.6f), X.Bg), startY = 0f, endY = size.height))
        drawCircle(Brush.radialGradient(listOf(X.Violet.copy(alpha = 0.16f), Color.Transparent), center = Offset(size.width * 0.8f, 0f), radius = size.width * 0.9f),
            radius = size.width * 0.9f, center = Offset(size.width * 0.8f, 0f))
        drawCircle(Brush.radialGradient(listOf(X.Cyan.copy(alpha = 0.10f), Color.Transparent), center = Offset(0f, size.height * 0.25f), radius = size.width * 0.7f),
            radius = size.width * 0.7f, center = Offset(0f, size.height * 0.25f))
    }
}

/** A moving highlight for placeholders while something loads. */
@Composable
fun shimmer(): Brush {
    val x = loopingFloat(-400f, 1400f, 1300, still = -400f)
    return Brush.linearGradient(listOf(X.Panel, X.Panel2, X.Panel), start = Offset(x, 0f), end = Offset(x + 400f, 0f))
}

/** A grey placeholder bar that shimmers. */
@Composable
fun SkeletonLine(width: Float = 1f, height: Dp = 12.dp, brush: Brush = shimmer()) =
    Box(Modifier.fillMaxWidth(width).height(height).clip(RoundedCornerShape(6.dp)).background(brush))

/** A placeholder panel the size of a real one, for lists still loading. */
@Composable
fun SkeletonPanel(lines: Int = 2) {
    val b = shimmer()
    Panel(Modifier.padding(bottom = 10.dp)) {
        SkeletonLine(0.45f, 16.dp, b)
        repeat(lines) { Spacer(Modifier.height(10.dp)); SkeletonLine(if (it == lines - 1) 0.7f else 1f, 10.dp, b) }
    }
}

/** An app's own launcher icon, loaded off the main thread and cached. */
object AppIcons {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
    fun cached(pkg: String): Bitmap? = cache.get(pkg)
    fun load(ctx: android.content.Context, pkg: String, px: Int): Bitmap? {
        cache.get(pkg)?.let { return it }
        val bmp = runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(px, px) }.getOrNull() ?: return null
        cache.put(pkg, bmp)
        return bmp
    }
}

@Composable
fun AppIcon(pkg: String, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    var bmp by remember(pkg) { mutableStateOf(AppIcons.cached(pkg)) }
    if (bmp == null) LaunchedEffect(pkg) { bmp = withContext(Dispatchers.IO) { AppIcons.load(ctx, pkg, px) } }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.size(size))
        else Box(Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(X.Panel2))
    }
}

/** A panel with a hairline border. */
/** A panel with a hairline border. One that opens something shows a chevron and reacts to the press. */
@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, glow: Boolean = false, chevron: Boolean = onClick != null,
          content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val m = modifier.fillMaxWidth().clip(shape).background(X.Panel)
        .border(1.dp, if (glow) Brush.linearGradient(listOf(X.Cyan.copy(alpha = 0.7f), X.Violet.copy(alpha = 0.4f))) else Brush.linearGradient(listOf(X.Line, X.Line)), shape)
        .let { if (onClick != null) it.pressable(onClick = onClick) else it }
        .padding(16.dp)
    if (chevron) Row(m, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), content = content)
        Spacer(Modifier.width(8.dp))
        Chevron()
    } else Column(m, content = content)
}

/** A small "learn why" link: an outlined pill with an info mark, so it reads as tappable, not as plain text. */
@Composable
fun WhyLink(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).border(1.dp, X.Cyan.copy(alpha = 0.35f), RoundedCornerShape(50))
        .pressable(onClick = onClick).padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Info, null, tint = X.Cyan, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = X.Cyan, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The "this opens something" mark at the end of a row or card. */
@Composable
fun Chevron(color: Color = X.Dim, size: Dp = 20.dp) =
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = color, modifier = Modifier.size(size))

/**
 * The row under a shortened list: "Show all 12" or "Show less", with an arrow that turns.
 * Long lists start short so whatever sits under them stays in reach.
 */
@Composable
fun ShowMore(total: Int, shown: Int, expanded: Boolean, modifier: Modifier = Modifier, noun: String = "", onToggle: () -> Unit) {
    if (total <= shown && !expanded) return
    val turn by animateFloatAsState(if (expanded) 180f else 0f, motion(Motion.MEDIUM), label = "turn")
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).pressable(onClick = onToggle).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Text(if (expanded) "Show less" else "Show all $total${if (noun.isNotEmpty()) " $noun" else ""}", color = X.Cyan,
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Filled.KeyboardArrowDown, null, tint = X.Cyan, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn })
    }
}

@Composable
fun Kicker(text: String, modifier: Modifier = Modifier, color: Color = X.Cyan) =
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = color, modifier = modifier)

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Kicker(title, Modifier.weight(1f))
        if (action != null && onAction != null) Row(Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, X.Cyan.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .pressable(onClick = onAction).padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(action, color = X.Cyan, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            Chevron(X.Cyan, 16.dp)
        }
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = X.Text) }
        else Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun SafetyBadge(s: Safety) {
    val c = X.safety(s)
    Text(s.label, color = c, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(c.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(text, color = if (selected) X.Bg else X.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) X.Cyan else X.Panel2)
            .border(1.dp, if (selected) X.Cyan else X.Line, RoundedCornerShape(50)).pressable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp))
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

/** A stacked horizontal bar of parts. */
@Composable
fun StackBar(parts: List<Pair<Long, Color>>, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val total = parts.sumOf { it.first }.coerceAtLeast(1)
    Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(X.Line)) {
        for ((v, c) in parts) if (v > 0) Box(Modifier.weight(v.toFloat() / total).height(height).background(c))
    }
}

/** A single proportional bar. */
@Composable
fun MeterBar(fraction: Float, color: Color = X.Cyan, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), motion(600), label = "meter")
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(X.Line)) {
        Box(Modifier.fillMaxWidth(f.coerceAtLeast(0.002f)).height(height).clip(RoundedCornerShape(50)).background(color))
    }
}

/**
 * A smooth area chart of a series, optionally extended with a dashed forecast line to [projectTo]
 * and a horizontal limit line (such as the phone's capacity).
 */
@Composable
fun AreaChart(points: List<Point>, modifier: Modifier = Modifier, color: Color = X.Cyan, limit: Long? = null, projectTo: Point? = null) {
    if (points.size < 2) {
        Box(modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
            Text("The chart fills in as snapshots build up (one every 6 hours).", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    Canvas(modifier.fillMaxWidth().height(140.dp)) {
        val all = points + listOfNotNull(projectTo)
        val t0 = all.minOf { it.time }; val t1 = all.maxOf { it.time }.coerceAtLeast(t0 + 1)
        val maxV = maxOf(all.maxOf { it.value }, limit ?: 0)
        val minV = (all.minOf { it.value } * 0.9).toLong().coerceAtMost(maxV - 1)
        fun x(t: Long) = (t - t0).toFloat() / (t1 - t0) * size.width
        fun y(v: Long) = size.height - (v - minV).toFloat() / (maxV - minV).coerceAtLeast(1) * size.height * 0.92f
        val line = Path()
        points.forEachIndexed { i, p -> if (i == 0) line.moveTo(x(p.time), y(p.value)) else line.lineTo(x(p.time), y(p.value)) }
        val area = Path().apply { addPath(line); lineTo(x(points.last().time), size.height); lineTo(x(points.first().time), size.height); close() }
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(line, color, style = Stroke(5f, cap = StrokeCap.Round))
        if (limit != null) drawLine(X.Red.copy(alpha = 0.6f), Offset(0f, y(limit)), Offset(size.width, y(limit)), 2f,
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
        if (projectTo != null) drawLine(X.Violet, Offset(x(points.last().time), y(points.last().value)), Offset(x(projectTo.time), y(projectTo.value)), 4f,
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
        drawCircle(color, 7f, Offset(x(points.last().time), y(points.last().value)))
    }
}

/** Seven bars, Monday to Sunday. */
@Composable
fun WeekBars(values: LongArray, modifier: Modifier = Modifier) {
    val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    Row(modifier.fillMaxWidth().height(70.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, d ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val f = (values[i].coerceAtLeast(0).toFloat() / max).coerceIn(0.03f, 1f)
                Box(Modifier.fillMaxWidth().height((50 * f).dp).clip(RoundedCornerShape(4.dp)).background(if (values[i] == max) X.Cyan else X.Panel2))
                Text(d, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun EmptyNote(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(14.dp))
        .background(if (enabled) X.Glow else Brush.linearGradient(listOf(X.Panel2, X.Panel2)))
        .pressable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (enabled) X.Bg else X.Faint, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, color: Color = X.Cyan, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.08f)).border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
        .pressable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(text, color = color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

/** Small thumbnails for photos and videos, decoded off the main thread and cached. */
object Thumbs {
    val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }

    fun load(path: String, px: Int): Bitmap? {
        cache.get(path)?.let { return it }
        val ext = path.substringAfterLast('.', "").lowercase()
        val bmp = try {
            if (ext in setOf("mp4", "mkv", "mov", "3gp", "webm", "m4v")) {
                val r = android.media.MediaMetadataRetriever()
                try { r.setDataSource(path); r.getScaledFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, px, px) } finally { r.release() }
            } else {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, o)
                var s = 1; while (minOf(o.outWidth, o.outHeight) / (s * 2) >= px) s *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
            }
        } catch (e: Throwable) { null }
        if (bmp != null) cache.put(path, bmp)
        return bmp
    }
}

@Composable
fun Thumb(path: String, modifier: Modifier = Modifier, sizeDp: Dp = 52.dp) {
    val ext = path.substringAfterLast('.', "").lowercase()
    val visual = ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "mp4", "mkv", "mov", "3gp", "webm", "m4v")
    var bmp by remember(path) { mutableStateOf(Thumbs.cache.get(path)) }
    if (visual && bmp == null) LaunchedEffect(path) { bmp = withContext(Dispatchers.IO) { Thumbs.load(path, 160) } }
    Box(modifier.size(sizeDp).clip(RoundedCornerShape(10.dp)).background(X.Panel2), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.size(sizeDp), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.InsertDriveFile, null, tint = X.Faint, modifier = Modifier.size(sizeDp / 2))
    }
}
