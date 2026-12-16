package io.github.gazzycodes.storagexray

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.gazzycodes.storagexray.data.Prefs
import java.util.regex.Pattern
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

    @Test fun firstRunShowsOnboarding() {
        Prefs(E2E.ctx).onboarded = false
        val i = E2E.ctx.packageManager.getLaunchIntentForPackage(E2E.ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        E2E.ctx.startActivity(i)
        assertNotNull(device.wait(Until.findObject(By.pkg(E2E.ctx.packageName)), 10_000))
        Prefs(E2E.ctx).onboarded = true
    }
}
