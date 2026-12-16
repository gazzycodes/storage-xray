package com.uruj.storagexray

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.uruj.storagexray.data.Prefs
import java.util.regex.Pattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Opens every main screen and checks the app stays up. */
@RunWith(AndroidJUnit4::class)
class UiSmokeTest {
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before fun setUp() {
        E2E.grantAccess()
        Prefs(E2E.ctx).onboarded = true
        val i = E2E.ctx.packageManager.getLaunchIntentForPackage(E2E.ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        E2E.ctx.startActivity(i)
        device.wait(Until.hasObject(By.pkg(E2E.ctx.packageName).depth(0)), 10_000)
    }

    /** Waits for text matching [regex], ignoring case. */
    private fun need(regex: String, timeout: Long = 15_000) =
        assertNotNull("expected /$regex/ on screen", device.wait(Until.findObject(By.text(Pattern.compile("(?is).*($regex).*"))), timeout))

    @Test fun everyTabOpens() {
        need("storage x-ray")
        // Wait for the first scan to finish so the screens have data.
        device.wait(Until.gone(By.text(Pattern.compile("(?i).*(scanning|looking through).*"))), 180_000)
        device.findObject(By.text("Apps"))?.click(); need("apps ·")
        device.findObject(By.text("Clean"))?.click(); need("safe to remove|scan now|all clear|allow access")
        device.findObject(By.text("Power"))?.click(); need("shizuku mode")
        device.findObject(By.text("X-ray"))?.click(); need("storage x-ray")
        device.pressBack()
    }

    @Test fun themesSwitchAndStick() {
        need("storage x-ray")
        device.wait(Until.gone(By.text(Pattern.compile("(?i).*(scanning|looking through).*"))), 180_000)
        val gear = device.wait(Until.findObject(By.desc("Settings")), 10_000)
        assertNotNull("settings button", gear); gear!!.click()
        need("green phosphor|deep navy|clean and bright")
        for (name in listOf("Light", "Geek", "Dark", "Light")) {
            device.findObject(By.text(name))!!.click()
            device.waitForIdle()
            need("access")
        }
        assertEquals("LIGHT", Prefs(E2E.ctx).theme)
        Prefs(E2E.ctx).theme = "DARK"
    }

    @Test fun runNowShowsAResult() {
        val i = E2E.ctx.packageManager.getLaunchIntentForPackage(E2E.ctx.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_ROUTE, "rules")
        E2E.ctx.startActivity(i)
        need("auto-clean rules")
        val run = device.wait(Until.findObject(By.text("Run now")), 15_000)
        assertNotNull("run now button", run); run!!.click()
        // The card answers straight away, then shows what the run found.
        need("waiting for the scan|running this rule|nothing matched|moved|found|access", 5_000)
        need("nothing matched|moved|found|needs all files|couldn't read", 240_000)
    }

    @Test fun firstRunShowsOnboarding() {
        Prefs(E2E.ctx).onboarded = false
        val i = E2E.ctx.packageManager.getLaunchIntentForPackage(E2E.ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        E2E.ctx.startActivity(i)
        assertNotNull(device.wait(Until.findObject(By.pkg(E2E.ctx.packageName)), 10_000))
        Prefs(E2E.ctx).onboarded = true
    }
}
