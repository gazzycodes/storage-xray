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

    @Test fun everyThemeLooksRight() {
        E2E.grantAccess()
        dir.deleteRecursively(); dir.mkdirs()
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
                launch("rules")
                device.wait(Until.findObject(By.text("Run now")), 10_000)?.click()
                device.wait(Until.findObject(By.text(Pattern.compile("(?i).*(nothing matched|moved|found).*"))), 60_000)
                shot("$t-4-rules")
            }
        } finally {
            prefs.theme = "DARK"
        }
    }
}
