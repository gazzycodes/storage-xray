package com.uruj.storagexray

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Environment
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.random.Random

/** Shared helpers. Every test works inside its own folders on shared storage and removes them after. */
object E2E {
    val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    val root: File get() = Environment.getExternalStorageDirectory()

    /** Grants the special access the app needs, the same way a person would in Settings. */
    fun grantAccess() {
        val pkg = ctx.packageName
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        listOf(
            "appops set $pkg MANAGE_EXTERNAL_STORAGE allow",
            "appops set $pkg GET_USAGE_STATS allow",
            "pm grant $pkg android.permission.POST_NOTIFICATIONS",
            "pm grant $pkg android.permission.READ_EXTERNAL_STORAGE",
            "pm grant $pkg android.permission.WRITE_EXTERNAL_STORAGE",
        ).forEach { runCatching { ui.executeShellCommand(it).close() } }
        // The app's own background snapshot can run while a test moves files around; keep it out of the way.
        runCatching { androidx.work.WorkManager.getInstance(ctx).cancelAllWork().result.get() }
        Thread.sleep(300)
    }

    fun bytes(f: File, size: Int, seed: Int = 1): File {
        // On Android 10 a freshly granted storage permission can take a moment to reach the test
        // process, so the first write may fail; give it a few seconds before calling it a failure.
        val data = Random(seed).nextBytes(size)
        repeat(20) { attempt ->
            f.parentFile?.mkdirs()
            try { f.writeBytes(data); return f } catch (e: java.io.IOException) { if (attempt == 19) throw e; Thread.sleep(250) }
        }
        return f
    }

    /** A photo with sharp detail, or a smooth blurry one. */
    fun photo(f: File, w: Int = 1600, h: Int = 1200, sharp: Boolean = true, seed: Int = 7, quality: Int = 100): File {
        f.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = Random(seed)
        if (sharp) {
            val p = Paint()
            for (i in 0 until 4000) {
                p.color = Color.rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256))
                val x = r.nextInt(w).toFloat(); val y = r.nextInt(h).toFloat()
                c.drawRect(x, y, x + r.nextInt(2, 30), y + r.nextInt(2, 30), p)
            }
        } else {
            for (y in 0 until h) {
                val v = (128 + 40 * kotlin.math.sin(y / 200.0)).toInt()
                val p = Paint().apply { color = Color.rgb(v, v, v + 10) }
                c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), p)
            }
        }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        bmp.recycle()
        return f
    }

    fun clean(vararg dirs: File) = dirs.forEach { it.deleteRecursively() }
}
