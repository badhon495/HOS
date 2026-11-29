package com.hos.app.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.Routine
import com.hos.app.core.database.Task
import com.hos.app.core.time.Dates
import com.hos.app.ui.EmptyState
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosTextField
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.theme.DialogShape
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.launch

/** Reusable checklists. "Start today" adds the routine as a task due today with each step as a subtask. */
@Composable
fun RoutinesScreen(app: HosApplication, onBack: () -> Unit) {
    val c = HosTheme.colors
    val snackbar = LocalSnackbar.current
    val dao = app.database.habitDao()
    val routines by remember { dao.observeRoutines() }.collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<Routine?>(null) }
    val open by remember { app.database.taskDao().observeOpen() }.collectAsStateWithLifecycle(emptyList())
    val startedToday = open.filter { it.task.dueEpochDay == Dates.today() && it.task.tags == "routine" }.map { it.task.title }.toSet()
    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Routines", subtitle = "Checklists you run again and again", onBack = onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp)) {
            if (routines.isEmpty()) item { EmptyState("list", "No routines yet", "e.g. Morning routine: wudu, Fajr, a glass of water, read 10 pages.") }
            items(routines, key = { it.id }) { r ->
                val steps = stepsOf(r)
                HosCard(Modifier.padding(top = 10.dp), onClick = { editing = r }) {
                    Text(r.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text(steps.joinToString(" · "), fontSize = 12.sp, color = c.faint, maxLines = 2)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Text("${steps.size} steps", fontSize = 12.sp, color = c.dim, modifier = Modifier.weight(1f))
                        val started = r.name in startedToday
                        PillButton(if (started) "Added today" else "Start today", {
                            app.applicationScope.launch {
                                val parent = start(app, r)
                                snackbar?.show("${r.name} added to today's tasks", "Undo") { app.applicationScope.launch { app.tasks.delete(parent) } }
                            }
                        }, style = PillStyle.TONAL, enabled = !started)
                    }
                }
            }
        }
        PillButton("New routine", { editing = Routine(name = "", steps = "") }, Modifier.fillMaxWidth().padding(16.dp))
    }
    editing?.let { r -> RoutineDialog(app, r) { editing = null } }
}

private fun stepsOf(r: Routine) = r.steps.lines().map { it.trim() }.filter { it.isNotEmpty() }

/** Returns the new parent task; deleting it removes the steps too (cascade). */
private suspend fun start(app: HosApplication, r: Routine): Task {
    val today = Dates.today()
    val parent = Task(title = r.name, dueEpochDay = today, tags = "routine")
    val parentId = app.tasks.save(parent)
    stepsOf(r).forEachIndexed { i, step -> app.tasks.save(Task(title = step, parentId = parentId, position = i)) }
    return parent.copy(id = parentId)
}

@Composable
private fun RoutineDialog(app: HosApplication, initial: Routine, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    var name by remember { mutableStateOf(initial.name) }
    var steps by remember { mutableStateOf(initial.steps) }
    val ok = name.isNotBlank() && steps.lines().any { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = onDismiss, shape = DialogShape, containerColor = c.card,
        title = { Text(if (initial.id == 0L) "New routine" else "Edit routine", color = c.text) },
        text = {
            Column {
                HosTextField(name, { name = it }, "Name, e.g. Morning routine")
                HosTextField(steps, { steps = it }, "Steps, one per line", singleLine = false)
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                app.applicationScope.launch { app.database.habitDao().upsertRoutine(initial.copy(name = name.trim(), steps = steps.trim())) }
                onDismiss()
            }) { Text("Save", color = if (ok) c.sage else c.faint) }
        },
        dismissButton = {
            Row {
                if (initial.id != 0L) TextButton(onClick = {
                    app.applicationScope.launch { app.database.habitDao().deleteRoutine(initial) }
                    onDismiss()
                }) { Text("Delete", color = c.terra) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = c.dim) }
            }
        },
    )
}
