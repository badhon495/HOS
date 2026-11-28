package com.hos.app.feature.tasks

import com.hos.app.core.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.datastore.AppSettings
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ProgressRing
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.theme.DisplayNumberStyle
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Focus timer for one task. Start time lives in prefs, so it keeps counting when you leave the screen. */
@Composable
fun FocusScreen(app: HosApplication, taskId: Long, onBack: () -> Unit) {
    val c = HosTheme.colors
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val task by remember(taskId) { app.database.taskDao().observeTask(taskId) }.collectAsStateWithLifecycle(null)
    val running = settings.focusTaskId == taskId
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) { while (running) { now = System.currentTimeMillis(); delay(1_000) } }
    val elapsed = if (running) ((now - settings.focusStartedAt) / 1000).coerceAtLeast(0) else 0
    val t = task
    val estimate = t?.estimateMinutes

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(tr("Focus"), onBack = onBack)
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text(t?.title ?: "", fontSize = 20.sp, color = c.text, textAlign = TextAlign.Center)
            val spentTotal = (t?.spentMinutes ?: 0) + (elapsed / 60).toInt()
            val progress = if (estimate != null && estimate > 0) spentTotal.toFloat() / estimate else 0f
            ProgressRing(progress.coerceIn(0f, 1f), size = 220.dp, color = if (progress > 1f) c.terra else c.sage, label = tr("Elapsed {0} minutes", elapsed / 60)) {
                Text("%02d:%02d".format(elapsed / 60, elapsed % 60), style = DisplayNumberStyle.copy(fontSize = 44.sp), color = c.text)
            }
            Text(
                tr("{0} min spent", spentTotal) + (estimate?.let { tr(" of {0} estimated", it) } ?: ""),
                fontSize = 14.sp, color = c.dim,
            )
            if (settings.focusTaskId != 0L && !running) Text(tr("Another task's timer is running. Starting here logs that one first."), fontSize = 12.sp, color = c.faint, textAlign = TextAlign.Center)
            if (running) {
                PillButton(tr("Stop and log time"), { app.applicationScope.launch { app.tasks.stopFocus(app.prefs) } }, Modifier.fillMaxWidth())
            } else {
                PillButton(tr("Start"), { app.applicationScope.launch { app.tasks.startFocus(app.prefs, taskId) } }, Modifier.fillMaxWidth())
            }
            if (t != null && t.completedAt == null) PillButton(tr("Complete task"), {
                app.applicationScope.launch {
                    if (running) app.tasks.stopFocus(app.prefs)
                    app.tasks.complete(t)
                }
                onBack()
            }, Modifier.fillMaxWidth(), PillStyle.OUTLINE)
        }
    }
}
