package com.hos.app

import kotlinx.coroutines.launch
import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.security.AppLock
import com.hos.app.ui.theme.resolveIsDark

// FragmentActivity (a ComponentActivity) because BiometricPrompt needs one.
class MainActivity : FragmentActivity() {

    /** One-shot deep link from a notification or launcher shortcut; consumed by HosApp. */
    private var pendingOpen by mutableStateOf<String?>(null)

    /** App lock: false on every cold start and after [AppLock.GRACE_MS] in the background. */
    private var unlocked by mutableStateOf(false)
    private var backgroundedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingOpen = intent?.getStringExtra(EXTRA_OPEN)
        intent?.getIntExtra(EXTRA_CANCEL, 0)?.takeIf { it != 0 }?.let { com.hos.app.core.notifications.Reminders.cancelNotification(this, it) }
        intent?.removeExtra(EXTRA_OPEN)
        val app = application as HosApplication
        setContent {
            val settings by app.prefs.settings.collectAsStateWithLifecycle(initialValue = AppSettings(hasSeenOnboarding = null))
            val dark = settings.themeMode.resolveIsDark(settings.autoLightStart, settings.autoDarkStart)
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT, TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            LaunchedEffect(settings.appLock) {
                // Keep balances out of the recent-apps thumbnail while locked.
                if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!settings.appLock)
            }
            // No screen lock on the device (removed after enabling) = nothing to unlock with; don't lock the user out.
            val locked = settings.appLock && !unlocked && remember(unlocked) { AppLock.isAvailable(this) }
            LaunchedEffect(locked) { if (locked) promptUnlock() }
            HosApp(
                app = app,
                settings = settings,
                pendingOpen = pendingOpen,
                onPendingOpenConsumed = { pendingOpen = null },
                locked = locked,
                onUnlock = ::promptUnlock,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        if (backgroundedAt > 0 && System.currentTimeMillis() - backgroundedAt > AppLock.GRACE_MS) unlocked = false
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) backgroundedAt = System.currentTimeMillis()
        (application as HosApplication).let { app -> app.applicationScope.launch(kotlinx.coroutines.Dispatchers.IO) { app.runAutoBackupIfDue() } }
    }

    private fun promptUnlock() = AppLock.authenticate(this, "Unlock HOS") { markUnlocked() }

    /** Called after any successful authentication, e.g. when turning the lock on in Settings. */
    fun markUnlocked() {
        unlocked = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingOpen = intent.getStringExtra(EXTRA_OPEN)
        intent.getIntExtra(EXTRA_CANCEL, 0).takeIf { it != 0 }?.let { com.hos.app.core.notifications.Reminders.cancelNotification(this, it) }
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val EXTRA_CANCEL = "cancelNotification"
        const val OPEN_HOME = "home"
        const val OPEN_HABITS = "habits"
        const val OPEN_TASKS = "tasks"
        const val OPEN_BUDGET = "budget"
        const val OPEN_SPEND = "spend"
        const val OPEN_NEW_TASK = "task"
        const val OPEN_REVIEW = "review"
    }
}
