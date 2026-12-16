package com.uruj.storagexray.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.uruj.storagexray.MainActivity
import com.uruj.storagexray.core.Forecast
import com.uruj.storagexray.core.ForecastResult
import com.uruj.storagexray.core.Growth
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.data.Db
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class WidgetData(val used: Long, val total: Long, val line1: String, val line2: String)

/** Home-screen widget: how full the phone is, the forecast and this week's biggest grower. */
class XrayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val d = withContext(Dispatchers.IO) { load(context) }
        provideContent { Content(d) }
    }

    private fun load(ctx: Context): WidgetData {
        val db = Db.get(ctx)
        val now = System.currentTimeMillis()
        val h = runCatching { db.history(now - 21 * Units.DAY_MS, withFolders = false) }.getOrDefault(emptyList())
        val latest = h.lastOrNull() ?: return WidgetData(0, 0, "Open Storage X-ray", "to take the first snapshot")
        val f = when (val r = Forecast.forecast(h)) {
            is ForecastResult.FillingUp -> {
                val d = (r.fullAt - now) / Units.DAY_MS
                if (r.alreadyFull || d < 1) "Nearly full" else "Full in about $d days"
            }
            is ForecastResult.Steady -> if (latest.totalBytes > 0 && latest.usedBytes * 100 / latest.totalBytes >= 85) "Nearly full, steady" else "Steady, not filling up"
            is ForecastResult.NotEnoughData -> "${Units.bytes(latest.freeBytes)} free"
        }
        val labels = runCatching { db.appMeta() }.getOrDefault(emptyMap())
        val top = Growth.recentAppChanges(h, 7 * Units.DAY_MS).firstOrNull { !it.isNew && it.delta > 20 * Units.MB }
        val l2 = top?.let { "${labels[it.key]?.label ?: it.key} ${Units.delta(it.delta)} this week" } ?: "${Units.bytes(latest.freeBytes)} free"
        return WidgetData(latest.usedBytes, latest.totalBytes, f, l2)
    }

    @androidx.compose.runtime.Composable
    private fun Content(d: WidgetData) {
        val frac = if (d.total > 0) d.used.toFloat() / d.total else 0f
        Column(
            GlanceModifier.fillMaxSize().background(Color(0xFF0B0F1A)).cornerRadius(22.dp).padding(14.dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Text("STORAGE X-RAY", style = TextStyle(color = ColorProvider(Color(0xFF3DF5FF)), fontSize = 10.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.height(4.dp))
            Text(if (d.total > 0) "${(frac * 100).toInt()}% used" else "--",
                style = TextStyle(color = ColorProvider(Color.White), fontSize = 22.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.height(6.dp))
            LinearProgressIndicator(progress = frac, modifier = GlanceModifier.fillMaxWidth().height(6.dp),
                color = ColorProvider(if (frac > 0.9f) Color(0xFFF87171) else Color(0xFF3DF5FF)), backgroundColor = ColorProvider(Color(0xFF1C2333)))
            Spacer(GlanceModifier.height(8.dp))
            Text(d.line1, style = TextStyle(color = ColorProvider(Color(0xFFE5E9F0)), fontSize = 13.sp))
            Text(d.line2, style = TextStyle(color = ColorProvider(Color(0xFF8B93A7)), fontSize = 12.sp), maxLines = 2)
        }
    }

    companion object {
        suspend fun refresh(ctx: Context) = XrayWidget().updateAll(ctx)
    }
}

class XrayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = XrayWidget()
}
