package io.github.gazzycodes.storagexray.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import io.github.gazzycodes.storagexray.core.Units
import java.io.File

/** Numbers on the card. Nothing personal: no file names, no app names unless the user picked them. */
data class CardStats(val freed: Long, val usedFraction: Float, val freeBytes: Long, val line: String)

/** Draws a 9:16 card in the app's look and shares it. Every line is measured so nothing is cut off. */
object ShareCard {
    private const val W = 1080
    private const val H = 1920
    private const val CYAN = 0xFF3DF5FF.toInt()
    private const val VIOLET = 0xFF8A7DFF.toInt()
    private const val DIM = 0xFF8B93A7.toInt()
    private const val TEXT = 0xFFE8ECF4.toInt()
    private const val PANEL = 0xFF0E1220.toInt()
    private const val LINE = 0xFF1F2740.toInt()

    fun render(s: CardStats): Bitmap {
        val w = W.toFloat(); val h = H.toFloat()
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, 0xFF07090F.toInt(), 0xFF0B1022.toInt(), Shader.TileMode.CLAMP) })

        // Faint grid that fades out towards the bottom, like the app's backdrop.
        val grid = Paint().apply { strokeWidth = 1.5f }
        var y = 0f
        while (y < h) { grid.color = argb((0x1C * (1 - y / h)).toInt(), CYAN); c.drawLine(0f, y, w, y, grid); y += 72f }
        var x = 0f
        while (x < w) { grid.shader = LinearGradient(0f, 0f, 0f, h, argb(0x1C, CYAN), argb(0, CYAN), Shader.TileMode.CLAMP); c.drawLine(x, 0f, x, h, grid); x += 72f }
        val cy = 830f
        c.drawCircle(w / 2, cy, 640f, Paint().apply { shader = RadialGradient(w / 2, cy, 640f, argb(0x44, CYAN), argb(0, CYAN), Shader.TileMode.CLAMP) })
        c.drawCircle(w - 120f, 260f, 420f, Paint().apply { shader = RadialGradient(w - 120f, 260f, 420f, argb(0x30, VIOLET), argb(0, VIOLET), Shader.TileMode.CLAMP) })

        val margin = 84f
        // Header: brand on the left, date on the right.
        val brand = paint(34f, CYAN, bold = true, spacing = 0.18f, align = Paint.Align.LEFT)
        c.drawText("STORAGE X-RAY", margin, 190f, brand)
        val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date())
        c.drawText(date, w - margin, 190f, paint(30f, DIM, mono = true, align = Paint.Align.RIGHT))
        c.drawLine(margin, 230f, w - margin, 230f, Paint().apply { color = LINE; strokeWidth = 2f })

        // Dial: 60 ticks, lit up to the used share, then the ring itself.
        val r = 300f
        val used = s.usedFraction.coerceIn(0f, 1f)
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 4f; strokeCap = Paint.Cap.ROUND }
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90)
            val long = i % 5 == 0
            val r1 = r + 52f; val r2 = r1 + if (long) 30f else 16f
            tick.color = if (i / 60f < used) argb(if (long) 0xFF else 0xAA, CYAN) else LINE
            c.drawLine(w / 2 + (r1 * Math.cos(a)).toFloat(), cy + (r1 * Math.sin(a)).toFloat(), w / 2 + (r2 * Math.cos(a)).toFloat(), cy + (r2 * Math.sin(a)).toFloat(), tick)
        }
        val ring = RectF(w / 2 - r, cy - r, w / 2 + r, cy + r)
        c.drawArc(ring, 0f, 360f, false, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 34f; color = 0xFF161C2E.toInt() })
        c.drawArc(ring, -90f, 360f * used, false, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 34f; strokeCap = Paint.Cap.ROUND
            shader = android.graphics.SweepGradient(w / 2, cy, intArrayOf(CYAN, VIOLET, CYAN), floatArrayOf(0f, 0.6f, 1f))
        })

        // Inside the dial: the headline number, shrunk until it fits.
        val inner = r * 2 - 120f
        val freed = s.freed > 0
        c.drawText(if (freed) "FREED" else "USED", w / 2, cy - 90f, paint(32f, DIM, spacing = 0.2f))
        val big = if (freed) Units.bytes(s.freed) else "${(used * 100).toInt()}%"
        c.drawText(big, w / 2, cy + 50f, fit(paint(150f, 0xFFFFFFFF.toInt(), bold = true), big, inner))
        val sub = if (freed) "with the safe bin" else "${Units.bytes(s.freeBytes)} free"
        c.drawText(sub, w / 2, cy + 120f, fit(paint(36f, CYAN), sub, inner))

        // Two stat tiles under the dial.
        val tileTop = 1290f; val tileH = 190f; val gap = 28f
        val tileW = (w - margin * 2 - gap) / 2
        tile(c, margin, tileTop, tileW, tileH, "USED", "${(used * 100).toInt()}%")
        tile(c, margin + tileW + gap, tileTop, tileW, tileH, "FREE", Units.bytes(s.freeBytes))

        // Footer: wrapped to the card's width, never clipped.
        val foot = paint(34f, TEXT)
        var fy = 1600f
        for (line in wrap(s.line, foot, w - margin * 2)) { c.drawText(line, w / 2, fy, foot); fy += 48f }
        val note = paint(28f, DIM, mono = true)
        fy += 16f
        for (line in wrap("Safe bin keeps everything 7 days · Nothing leaves the phone", note, w - margin * 2)) { c.drawText(line, w / 2, fy, note); fy += 40f }
        return bmp
    }

    private fun tile(c: Canvas, x: Float, y: Float, tw: Float, th: Float, label: String, value: String) {
        val rect = RectF(x, y, x + tw, y + th)
        c.drawRoundRect(rect, 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PANEL })
        c.drawRoundRect(rect, 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f; color = LINE })
        c.drawText(label, x + 40f, y + 64f, paint(26f, DIM, mono = true, spacing = 0.15f, align = Paint.Align.LEFT))
        c.drawText(value, x + 40f, y + 140f, fit(paint(64f, TEXT, bold = true, align = Paint.Align.LEFT), value, tw - 80f))
    }

    private fun paint(size: Float, color: Int, bold: Boolean = false, mono: Boolean = false, spacing: Float = 0f, align: Paint.Align = Paint.Align.CENTER) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; textAlign = align; letterSpacing = spacing
            typeface = Typeface.create(if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    /** Shrinks [p] until [t] fits in [max] pixels. */
    private fun fit(p: Paint, t: String, max: Float): Paint {
        while (p.measureText(t) > max && p.textSize > 12f) p.textSize *= 0.94f
        return p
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

    fun share(ctx: Context, s: CardStats): Intent {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val f = File(dir, "storage-xray.png")
        f.outputStream().use { render(s).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
