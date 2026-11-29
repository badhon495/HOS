package com.hos.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the startup path and each tab. Run: ./gradlew :app:generateBaselineProfile
 * (targets the ".bench" package, never the debug install).
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun startupAndTabs() = rule.collect(
        packageName = InstrumentationRegistry.getArguments().getString("targetAppId") ?: "com.badhon495.hos.bench",
        includeInStartupProfile = true,
    ) {
        pressHome()
        startActivityAndWait()
        // Fresh install shows onboarding first.
        device.findObject(By.text("Skip"))?.click()
        device.wait(Until.hasObject(By.text("Available balance")), 5_000)
        for (tab in listOf("Budget", "Habits", "Tasks", "Settings", "Home")) {
            device.findObject(By.desc(tab))?.click() ?: device.findObject(By.text(tab))?.click()
            device.waitForIdle()
            // Scroll each tab so list measure/prefetch/draw paths are precompiled too, not only first frames.
            // Raw swipes: list nodes go stale as they recompose, so UiObject2.fling is flaky here.
            val x = device.displayWidth / 2
            device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight / 4, 15)
            device.swipe(x, device.displayHeight / 4, x, device.displayHeight * 3 / 4, 15)
            device.waitForIdle()
        }
        // Sub-screens people use daily: Budget tabs and month switching, Tasks views.
        fun tap(label: String) { (device.findObject(By.desc(label)) ?: device.findObject(By.text(label)))?.click(); device.waitForIdle() }
        tap("Budget")
        for (t in listOf("Budgets", "Stats", "Debts", "Records")) tap(t)
        tap("Previous month"); tap("Next month")
        tap("Tasks")
        for (v in listOf("Upcoming", "Calendar", "Matrix", "Inbox", "Today")) tap(v)
        tap("Home")
    }
}
