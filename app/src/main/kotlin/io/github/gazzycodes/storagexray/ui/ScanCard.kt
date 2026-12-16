package io.github.gazzycodes.storagexray.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gazzycodes.storagexray.core.Units
import io.github.gazzycodes.storagexray.ui.theme.X

/**
 * What a refresh is doing right now: the four stages as a stepper, a live line, running counts and,
 * for the photo stage, a real progress bar with time left. Built so a long scan never looks frozen.
 */
@Composable
fun ScanCard(p: Progress, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val glow by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "glow")
    val current = p.phase?.ordinal ?: 0
    Panel(modifier, glow = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Scanning", Modifier.weight(1f))
            Text("STOP", color = X.Red, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, X.Red.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                    .clickable(onClick = onStop).padding(horizontal = 10.dp, vertical = 5.dp))
        }
        Spacer(Modifier.height(14.dp))
        // Stepper.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Phase.entries.forEachIndexed { i, ph ->
                val done = i < current
                val now = i == current
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(58.dp)) {
                    Box(Modifier.size(14.dp).clip(CircleShape)
                        .background(when { done -> X.Cyan; now -> X.Cyan.copy(alpha = glow); else -> X.Panel2 })
                        .border(1.dp, if (done || now) X.Cyan else X.Line, CircleShape))
                    Spacer(Modifier.height(6.dp))
                    Text(ph.label.uppercase(), fontSize = 10.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace, color = if (done || now) X.Text else X.Faint)
                }
                if (i < Phase.entries.size - 1) Box(Modifier.weight(1f).padding(bottom = 18.dp).height(2.dp).background(if (i < current) X.Cyan else X.Line))
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stepLine(p), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        val f = p.fraction
        if (f != null) MeterBar(f, X.Cyan, height = 6.dp) else IndeterminateBar()
        Spacer(Modifier.height(10.dp))
        Row {
            Stat("FILES", if (p.files > 0) "%,d".format(p.files) else "--", Modifier.weight(1f))
            Stat("READ", if (p.bytes > 0) Units.bytes(p.bytes) else "--", Modifier.weight(1f))
            if (p.phase == Phase.PHOTOS && p.total > 0) Stat("PHOTOS", "%,d / %,d".format(p.done, p.total), Modifier.weight(1.4f))
        }
        p.etaMs?.let { eta ->
            Spacer(Modifier.height(8.dp))
            Text(if (p.phase == Phase.FILES) "About ${etaText(eta)} left to read files." else "About ${etaText(eta)} left. You can keep using the app; results fill in as they come.",
                style = MaterialTheme.typography.bodySmall)
        } ?: if (p.phase == Phase.FILES) {
            Spacer(Modifier.height(8.dp))
            Text("First scans take a minute or two. Later ones only look at what changed.", style = MaterialTheme.typography.bodySmall)
        } else Unit
    }
}

private fun stepLine(p: Progress): String = when (p.phase) {
    Phase.APPS -> "Measuring every app's size and cache"
    Phase.FILES -> "Reading ${p.step}"
    Phase.FINDERS -> p.step
    Phase.PHOTOS -> p.step
    null -> p.step
}

fun etaText(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> "${s.coerceAtLeast(5)} sec"
        s < 3600 -> "${(s + 30) / 60} min"
        else -> "${s / 3600} h ${(s % 3600) / 60} min"
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = X.Faint, letterSpacing = 1.sp)
        Text(value, fontSize = 15.sp, fontFamily = FontFamily.Monospace, color = X.Text, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A bar with a light running along it, for stages whose length isn't known. */
@Composable
fun IndeterminateBar(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "bar")
    val x by t.animateFloat(-0.3f, 1.3f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "x")
    Canvas(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(X.Cyan.copy(alpha = 0.12f))) {
        // Two lights half a lap apart, so one is always in view.
        val w = size.width * 0.35f
        for (shift in listOf(0f, 0.8f)) {
            val pos = ((x + 0.3f + shift) % 1.6f) - 0.3f
            val start = pos * size.width - w / 2
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, X.Cyan, Color.Transparent), startX = start, endX = start + w),
                topLeft = Offset(start, 0f), size = androidx.compose.ui.geometry.Size(w, size.height))
        }
    }
}
