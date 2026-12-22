package com.uruj.storagexray

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.uruj.storagexray.data.Prefs
import java.io.File
import java.util.regex.Pattern
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens the main screens in each theme and saves a screenshot of each, so a person can look them over.
 * The emulator script prints them into the log on one Android version.
 */
@RunWith(AndroidJUnit4::class)
class VisualTour {
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val dir = File(E2E.root, "xray-shots")

    private fun launch(route: String = "") {
        val i = E2E.ctx.packageManager.getLaunchIntentForPackage(E2E.ctx.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (route.isNotEmpty()) i.putExtra(MainActivity.EXTRA_ROUTE, route)
        E2E.ctx.startActivity(i)
        device.wait(Until.hasObject(By.pkg(E2E.ctx.packageName).depth(0)), 10_000)
    }

    private fun shot(name: String) {
        device.waitForIdle(); Thread.sleep(600)
        assertTrue("screenshot $name", device.takeScreenshot(File(dir, "$name.png"), 0.45f, 70))
    }

    /**
     * The share card in each theme, with a very long part name and very large numbers, and the
     * launcher icon as this phone's launcher masks it, saved next to the screenshots.
     */
    private fun shareCardsAndIcon() {
        val big = 1_234_567_890_123L
        val stats = com.uruj.storagexray.share.CardStats(
            freed = 987_654_321_000L, usedFraction = 0.93f, freeBytes = 76_543_210_987L,
            line = "Tracking what fills my phone with Storage X-ray, a very long line that has to wrap cleanly without being cut",
            usedBytes = big, totalBytes = 1_311_111_111_110L,
            parts = listOf(
                com.uruj.storagexray.share.CardPart("Apps and their data, including every game", 600_000_000_000L, 0xFF8A7DFF.toInt()),
                com.uruj.storagexray.share.CardPart("Photos and videos", 300_000_000_000L, 0xFF3DF5FF.toInt()),
                com.uruj.storagexray.share.CardPart("Downloads", 150_000_000_000L, 0xFFFBBF24.toInt()),
                com.uruj.storagexray.share.CardPart("Music", 100_000_000_000L, 0xFFF472B6.toInt()),
                com.uruj.storagexray.share.CardPart("Documents", 50_000_000_000L, 0xFF4ADE80.toInt()),
                com.uruj.storagexray.share.CardPart("System and other", 34_567_890_123L, 0xFF5A6277.toInt()),
            ))
        for ((name, pal) in listOf("dark" to com.uruj.storagexray.ui.theme.DarkPalette, "light" to com.uruj.storagexray.ui.theme.LightPalette,
                "geek" to com.uruj.storagexray.ui.theme.GeekPalette)) {
            val card = com.uruj.storagexray.share.ShareCard.render(stats, pal)
            val small = android.graphics.Bitmap.createScaledBitmap(card, 432, 768, true)
            File(dir, "card-$name.png").outputStream().use { small.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val icon = E2E.ctx.packageManager.getApplicationIcon(E2E.ctx.packageName)
        val bmp = android.graphics.Bitmap.createBitmap(288, 288, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        icon.setBounds(0, 0, 288, 288); icon.draw(c)
        File(dir, "icon-launcher.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun everyThemeLooksRight() {
        E2E.grantAccess()
        dir.deleteRecursively(); dir.mkdirs()
        shareCardsAndIcon()
        val prefs = Prefs(E2E.ctx)
        prefs.onboarded = true
        try {
            for (theme in listOf("DARK", "LIGHT", "GEEK")) {
                prefs.theme = theme
                launch()
                device.wait(Until.findObject(By.text(Pattern.compile("(?is).*storage x-ray.*"))), 15_000)
                device.wait(Until.gone(By.text(Pattern.compile("(?i).*(scanning|looking through).*"))), 180_000)
                val t = theme.lowercase()
                shot("$t-1-home")
                device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 0.9f)
                shot("$t-2-insights")
                device.findObject(By.text("Clean"))?.click(); shot("$t-3-clean")
                device.findObject(By.text("Power"))?.click(); device.waitForIdle(); Thread.sleep(400); shot("$t-4-power")
            }
        } finally {
            prefs.theme = "DARK"
        }
    }
}
