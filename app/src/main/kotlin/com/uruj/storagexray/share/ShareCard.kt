package com.uruj.storagexray.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.ui.theme.DarkPalette
import com.uruj.storagexray.ui.theme.Palette
import java.io.File

/** One coloured part of the ring and the legend, such as "Photos". */
data class CardPart(val label: String, val bytes: Long, val color: Int)

/**
 * Numbers on the card. Nothing personal: no file names and no app names, only totals and the
 * same broad parts the home ring shows.
 */
data class CardStats(
    val freed: Long,
    val usedFraction: Float,
    val freeBytes: Long,
    val line: String,
    val usedBytes: Long = 0,
    val totalBytes: Long = 0,
    val parts: List<CardPart> = emptyList(),
)

/**
 * Draws a 9:16 card that looks like the app's home screen, in whichever theme is on (Dark, Light
 * or Geek), and shares it. Every line is measured and shrunk or wrapped so nothing is cut off.
 */
object ShareCard {
    const val W = 1080
    const val H = 1920

    private class Ink(p: Palette) {
        val bg = p.bg.toArgb(); val panel = p.panel.toArgb(); val panel2 = p.panel2.toArgb(); val line = p.line.toArgb()
        val text = p.text.toArgb(); val dim = p.dim.toArgb(); val faint = p.faint.toArgb()
        val cyan = p.cyan.toArgb(); val violet = p.violet.toArgb(); val amber = p.amber.toArgb(); val green = p.green.toArgb()
        val light = p.light
        val face: Typeface = if (p.mono) Typeface.MONOSPACE else Typeface.SANS_SERIF
    }

    fun render(s: CardStats, palette: Palette = DarkPalette): Bitmap {
        val k = Ink(palette)
        val w = W.toFloat(); val h = H.toFloat()
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val margin = 72f

        // Backdrop, as behind every screen in the app: the grid, fading out, with two soft glows.
        c.drawRect(0f, 0f, w, h, Paint().apply { color = k.bg })
        val grid = Paint().apply { strokeWidth = 1.5f }
        var y = 0f
        while (y < h) { grid.color = argb((0x55 * (1 - y / h * 1.3f)).toInt().coerceAtLeast(0), k.line); c.drawLine(0f, y, w, y, grid); y += 64f }
        var x = 0f
        val vgrid = Paint().apply { strokeWidth = 1.5f; shader = LinearGradient(0f, 0f, 0f, h * 0.75f, argb(0x55, k.line), argb(0, k.line), Shader.TileMode.CLAMP) }
        while (x < w) { c.drawLine(x, 0f, x, h, vgrid); x += 64f }
        val glowA = if (k.light) 0x22 else 0x33
        c.drawCircle(w * 0.85f, 0f, w * 0.9f, Paint().apply { shader = RadialGradient(w * 0.85f, 0f, w * 0.9f, argb(glowA, k.violet), argb(0, k.violet), Shader.TileMode.CLAMP) })
        c.drawCircle(0f, h * 0.3f, w * 0.7f, Paint().apply { shader = RadialGradient(0f, h * 0.3f, w * 0.7f, argb(glowA, k.cyan), argb(0, k.cyan), Shader.TileMode.CLAMP) })

        // Header: the app's mark and name on the left, the date on the right.
        drawMark(c, margin + 34f, 132f, 34f, k)
        c.drawText("STORAGE X-RAY", margin + 86f, 145f, paint(k, 34f, k.cyan, bold = true, spacing = 0.16f, align = Paint.Align.LEFT))
        val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date())
        c.drawText(date, w - margin, 145f, paint(k, 28f, k.dim, align = Paint.Align.RIGHT))

        // The dial, drawn like the home ring: lit ticks, then the coloured parts on a track.
        val cx = w / 2; val cy = 660f; val r = 270f
        val used = s.usedFraction.coerceIn(0f, 1f)
        c.drawCircle(cx, cy, r + 90f, Paint().apply { shader = RadialGradient(cx, cy, r + 90f, argb(if (k.light) 0x18 else 0x26, k.cyan), argb(0, k.cyan), Shader.TileMode.CLAMP) })
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90)
            val long = i % 5 == 0
            val r2 = r + 74f; val r1 = r2 - if (long) 30f else 18f
            tick.strokeWidth = if (long) 5f else 3.5f
            tick.color = if (i / 60f <= used) argb(0xBB, k.cyan) else k.line
            c.drawLine(cx + (r1 * Math.cos(a)).toFloat(), cy + (r1 * Math.sin(a)).toFloat(), cx + (r2 * Math.cos(a)).toFloat(), cy + (r2 * Math.sin(a)).toFloat(), tick)
        }
        val ring = RectF(cx - r, cy - r, cx + r, cy + r)
        val stroke = 34f
        c.drawArc(ring, 0f, 360f, false, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; color = k.line })
        val total = s.totalBytes.coerceAtLeast(1)
        if (s.parts.isNotEmpty() && s.totalBytes > 0) {
            var start = -90f
            val seg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.BUTT }
            for (p in s.parts) {
                val sweep = 360f * p.bytes / total
                if (sweep > 0.4f) { seg.color = p.color; c.drawArc(ring, start, (sweep - 1.2f).coerceAtLeast(0.4f), false, seg) }
                start += sweep
            }
        } else if (used > 0f) {
            c.drawArc(ring, -90f, 360f * used, false, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
                shader = SweepGradient(cx, cy, intArrayOf(k.cyan, k.violet, k.cyan), floatArrayOf(0f, 0.6f, 1f))
            })
        }
        // Inside the dial: the same four lines as the home screen, each shrunk to fit.
        val inner = r * 2 - 110f
        c.drawText("USED", cx, cy - 92f, paint(k, 28f, k.dim, spacing = 0.2f))
        val pct = "${(used * 100).toInt()}%"
        c.drawText(pct, cx, cy + 30f, fit(paint(k, 138f, k.text, bold = true), pct, inner))
        val of = if (s.totalBytes > 0) "${Units.bytes(s.usedBytes)} of ${Units.bytes(s.totalBytes)}" else ""
        if (of.isNotEmpty()) c.drawText(of, cx, cy + 82f, fit(paint(k, 32f, k.dim), of, inner))
        val free = "${Units.bytes(s.freeBytes)} free"
        c.drawText(free, cx, cy + 134f, fit(paint(k, 38f, k.cyan, bold = true), free, inner))

        // "What's inside": up to four parts, the rest folded into one line, like the home legend.
        var top = 1085f
        val rows = legendRows(s.parts, k.faint)
        if (rows.isNotEmpty()) {
            val rowH = 66f
            val ph = 92f + rows.size * rowH + 18f
            panel(c, margin, top, w - margin, top + ph, k)
            c.drawText("WHAT'S INSIDE", margin + 40f, top + 62f, paint(k, 24f, k.cyan, bold = true, spacing = 0.18f, align = Paint.Align.LEFT))
            var ry = top + 92f + rowH / 2
            val pctW = 110f; val bytesW = 210f
            for (p in rows) {
                c.drawCircle(margin + 52f, ry, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.color })
                val labelMax = (w - margin - 40f - pctW - bytesW) - (margin + 82f)
                c.drawText(ellipsize(p.label, paint(k, 34f, k.text, align = Paint.Align.LEFT), labelMax), margin + 82f, ry + 12f, paint(k, 34f, k.text, align = Paint.Align.LEFT))
                val b = Units.bytes(p.bytes)
                c.drawText(b, w - margin - 40f - pctW, ry + 12f, fit(paint(k, 34f, k.text, bold = true, align = Paint.Align.RIGHT), b, bytesW - 16f))
                val share = if (s.totalBytes > 0) "${(p.bytes * 100 / total)}%" else ""
                c.drawText(share, w - margin - 40f, ry + 12f, paint(k, 28f, k.dim, align = Paint.Align.RIGHT))
                ry += rowH
            }
            top += ph + 30f
        }

        // Two tiles: what the safe bin freed, and what's free now.
        val tileH = 176f; val gap = 24f
        val tileW = (w - margin * 2 - gap) / 2
        tile(c, margin, top, tileW, tileH, "FREED", if (s.freed > 0) Units.bytes(s.freed) else "0 B", if (s.freed > 0) k.green else k.dim, k)
        tile(c, margin + tileW + gap, top, tileW, tileH, "FREE NOW", Units.bytes(s.freeBytes), k.cyan, k)
        top += tileH + 56f

        // Footer: wrapped to the card's width and kept above the bottom edge.
        val foot = paint(k, 32f, k.text)
        val note = paint(k, 24f, k.dim)
        val footLines = wrap(s.line, foot, w - margin * 2).take(3)
        val noteLines = wrap("Cleaned files wait in a safe bin first · Nothing leaves the phone", note, w - margin * 2).take(2)
        val need = footLines.size * 44f + 14f + noteLines.size * 34f
        // Sits at the bottom of the card, or just under the tiles if they reach that far.
        var fy = maxOf(top, h - 80f - need) + 32f
        for (l in footLines) { c.drawText(l, w / 2, fy, foot); fy += 44f }
        fy += 14f
        for (l in noteLines) { c.drawText(l, w / 2, fy, note); fy += 34f }
        return bmp
    }

    /** The four largest parts, then everything else in one "Other" row. */
    internal fun legendRows(parts: List<CardPart>, otherColor: Int = 0xFF5A6277.toInt()): List<CardPart> {
        val real = parts.filter { it.bytes > 0 && it.color != 0 }
        if (real.size <= 4) return real.sortedByDescending { it.bytes }
        val sorted = real.sortedByDescending { it.bytes }
        val rest = sorted.drop(3)
        return sorted.take(3) + CardPart("Other", rest.sumOf { it.bytes }, otherColor)
    }

    /** The app's mark: a short dial with a scan sweep and three bars, as on the launcher icon. */
    private fun drawMark(c: Canvas, x: Float, y: Float, size: Float, ink: Ink) {
        val r = size * 0.72f
        val ring = RectF(x - r, y - r, x + r, y + r)
        val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = size * 0.17f; strokeCap = Paint.Cap.ROUND }
        s.color = ink.line; c.drawArc(ring, 0f, 360f, false, s)
        s.color = ink.cyan; c.drawArc(ring, -82f, 224f, false, s)
        s.color = ink.violet; c.drawArc(ring, 154f, 56f, false, s)
        s.color = ink.amber; c.drawArc(ring, 222f, 36f, false, s)
        val wedge = Path().apply { moveTo(x, y); arcTo(RectF(x - r * 0.85f, y - r * 0.85f, x + r * 0.85f, y + r * 0.85f), -70f, 65f); close() }
        c.drawPath(wedge, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb(0x40, ink.cyan) })
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = size * 0.14f; strokeCap = Paint.Cap.ROUND }
        val left = x - size * 0.31f; val step = size * 0.22f
        bar.color = ink.text; c.drawLine(left, y - step, x + size * 0.31f, y - step, bar)
        bar.color = ink.cyan; c.drawLine(left, y, x + size * 0.12f, y, bar)
        bar.color = ink.violet; c.drawLine(left, y + step, x - size * 0.09f, y + step, bar)
    }

    private fun panel(c: Canvas, l: Float, t: Float, r: Float, b: Float, k: Ink) {
        val rect = RectF(l, t, r, b)
        c.drawRoundRect(rect, 44f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb(if (k.light) 0xF2 else 0xE6, k.panel) })
        c.drawRoundRect(rect, 44f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f; color = k.line })
    }

    private fun tile(c: Canvas, x: Float, y: Float, tw: Float, th: Float, label: String, value: String, valueColor: Int, k: Ink) {
        panel(c, x, y, x + tw, y + th, k)
        c.drawText(label, x + 40f, y + 60f, paint(k, 24f, k.dim, bold = true, spacing = 0.18f, align = Paint.Align.LEFT))
        c.drawText(value, x + 40f, y + 132f, fit(paint(k, 60f, valueColor, bold = true, align = Paint.Align.LEFT), value, tw - 80f))
    }

    private fun paint(k: Ink, size: Float, color: Int, bold: Boolean = false, spacing: Float = 0f, align: Paint.Align = Paint.Align.CENTER) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; textAlign = align; letterSpacing = spacing
            typeface = Typeface.create(k.face, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    /** Shrinks [p] until [t] fits in [max] pixels. */
    private fun fit(p: Paint, t: String, max: Float): Paint {
        while (p.measureText(t) > max && p.textSize > 12f) p.textSize *= 0.94f
        return p
    }

    /** Cuts [t] with an ellipsis so it fits in [max] pixels. */
    private fun ellipsize(t: String, p: Paint, max: Float): String {
        if (p.measureText(t) <= max) return t
        var s = t
        while (s.isNotEmpty() && p.measureText("$s…") > max) s = s.dropLast(1)
        return s.trimEnd() + "…"
    }

    /** Breaks [t] into lines no wider than [max]. */
    internal fun wrap(t: String, p: Paint, max: Float): List<String> {
        val out = mutableListOf<String>(); var cur = ""
        for (word in t.split(' ')) {
            val next = if (cur.isEmpty()) word else "$cur $word"
            if (p.measureText(next) <= max || cur.isEmpty()) cur = next else { out += cur; cur = word }
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    private fun argb(alpha: Int, rgb: Int) = (alpha.coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)

    /** Renders the card in [palette] (the theme that's on) and returns a share sheet for it. */
    fun share(ctx: Context, s: CardStats, palette: Palette = DarkPalette): Intent {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val f = File(dir, "storage-xray.png")
        f.outputStream().use { render(s, palette).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
