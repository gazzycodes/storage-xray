package com.ailegr.storagexray.share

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
import com.ailegr.storagexray.core.Units
import java.io.File

/** Numbers on the card. Nothing personal: no file names, no app names unless the user picked them. */
data class CardStats(val freed: Long, val usedFraction: Float, val freeBytes: Long, val line: String)

/** Draws a 9:16 "I freed X" card and shares it. */
object ShareCard {
    fun render(s: CardStats): Bitmap {
        val w = 1080; val h = 1920
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF05070D.toInt(), 0xFF101634.toInt(), Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val glow = Paint().apply { shader = RadialGradient(w / 2f, 820f, 620f, 0x553DF5FF, 0x003DF5FF, Shader.TileMode.CLAMP) }
        c.drawCircle(w / 2f, 820f, 620f, glow)

        // Grid lines for the x-ray look.
        val grid = Paint().apply { color = 0x143DF5FF; strokeWidth = 2f }
        var y = 0f; while (y < h) { c.drawLine(0f, y, w.toFloat(), y, grid); y += 80f }
        var x = 0f; while (x < w) { c.drawLine(x, 0f, x, h.toFloat(), grid); x += 80f }

        val ring = RectF(w / 2f - 330, 820f - 330, w / 2f + 330, 820f + 330)
        c.drawArc(ring, 0f, 360f, false, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 46f; color = 0xFF1A2137.toInt() })
        c.drawArc(ring, -90f, 360f * s.usedFraction.coerceIn(0f, 1f), false, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 46f; strokeCap = Paint.Cap.ROUND
            shader = LinearGradient(ring.left, ring.top, ring.right, ring.bottom, 0xFF3DF5FF.toInt(), 0xFF8A7DFF.toInt(), Shader.TileMode.CLAMP)
        })

        fun text(t: String, size: Float, color: Int, yy: Float, bold: Boolean = false) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color; textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
                letterSpacing = if (size < 50) 0.12f else 0f
            }
            c.drawText(t, w / 2f, yy, p)
        }
        text("STORAGE X-RAY", 40f, 0xFF3DF5FF.toInt(), 220f, bold = true)
        text("I freed", 64f, 0xFFB8C0D4.toInt(), 790f)
        text(Units.bytes(s.freed), 150f, 0xFFFFFFFF.toInt(), 930f, bold = true)
        text("${(s.usedFraction * 100).toInt()}% used · ${Units.bytes(s.freeBytes)} free", 46f, 0xFFB8C0D4.toInt(), 1300f)
        text(s.line, 46f, 0xFFE5E9F0.toInt(), 1400f)
        text("Nothing deleted for 7 days. Nothing uploaded.", 38f, 0xFF8B93A7.toInt(), 1700f)
        return bmp
    }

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
