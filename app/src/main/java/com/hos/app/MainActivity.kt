package com.hos.app

import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.core.datastore.AppSettings
import com.hos.app.ui.theme.resolveIsDark

class MainActivity : ComponentActivity() {

    /** One-shot deep link from a notification or launcher shortcut; consumed by HosApp. */
    private var pendingOpen by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingOpen = intent?.getStringExtra(EXTRA_OPEN)
        intent?.removeExtra(EXTRA_OPEN)
        val app = application as HosApplication
        setContent {
            val settings by app.prefs.settings.collectAsStateWithLifecycle(initialValue = AppSettings(hasSeenOnboarding = null))
            val dark = settings.themeMode.resolveIsDark(settings.autoLightStart, settings.autoDarkStart)
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT, TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            HosApp(
                app = app,
                settings = settings,
                pendingOpen = pendingOpen,
                onPendingOpenConsumed = { pendingOpen = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingOpen = intent.getStringExtra(EXTRA_OPEN)
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_HABITS = "habits"
        const val OPEN_TASKS = "tasks"
        const val OPEN_BUDGET = "budget"
        const val OPEN_SPEND = "spend"
        const val OPEN_NEW_TASK = "task"
    }
}
