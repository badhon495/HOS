package com.hos.app.feature.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.Challenge
import com.hos.app.core.database.ChallengeKind
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.Quit
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.habits.ChallengeMath
import com.hos.app.core.habits.QuitMath
import com.hos.app.core.habits.observeStats
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.IconAction
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ProgressBar
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.ValueRow
import com.hos.app.ui.money
import com.hos.app.ui.paletteColor
import com.hos.app.ui.theme.DialogShape
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ticks once a minute so "clean for" counters stay live. */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000 - System.currentTimeMillis() % 60_000); now = System.currentTimeMillis() } }
    return now
}

/** Quit trackers and challenges on one screen. */
@Composable
fun GrowthScreen(app: HosApplication, onBack: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.habitDao()
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val quits by remember { dao.observeQuits() }.collectAsStateWithLifecycle(emptyList())
    val challenges by remember { dao.observeChallenges() }.collectAsStateWithLifecycle(emptyList())
    val today = remember { Dates.today() }
    val stats by remember { dao.observeStats(today) }.collectAsStateWithLifecycle(emptyList())
    val entries by remember { dao.observeEntries() }.collectAsStateWithLifecycle(emptyList())
    val now = rememberNow()
    var editQuit by remember { mutableStateOf<Quit?>(null) }
    var slip by remember { mutableStateOf<Quit?>(null) }
    var editChallenge by remember { mutableStateOf<Challenge?>(null) }

    // Mark challenges finished the moment they're reached, so the badge (and its date) stays even if entries change later.
    LaunchedEffect(challenges, stats, entries) {
        challenges.filter { it.completedAt == null }.forEach { ch ->
            val st = stats.firstOrNull { it.habit.id == ch.habitId } ?: return@forEach
            val p = ChallengeMath.progress(ch, today, st::completedAt, entries.filter { it.habitId == ch.habitId })
            if (p.finished) dao.upsertChallenge(ch.copy(completedAt = System.currentTimeMillis()))
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Quit & challenges", subtitle = "Break a bad habit, or push a good one", onBack = onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item { SectionTitle("Quitting", action = "Add", onAction = { editQuit = Quit(name = "", startMillis = System.currentTimeMillis()) }) }
            if (quits.isEmpty()) item { Text("Track days free of smoking, sugar, social media… A slip just starts the count again.", fontSize = 13.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp)) }
            items(quits, key = { "q${it.id}" }) { q ->
                HosCard(Modifier.padding(bottom = 8.dp), onClick = { editQuit = q }) {
                    Text(q.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text(QuitMath.duration(QuitMath.cleanMillis(q, now)) + " clean", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = c.sage)
                    val parts = listOfNotNull(
                        "best ${QuitMath.duration(QuitMath.best(q, now))}",
                        q.relapses.takeIf { it > 0 }?.let { "$it slip${if (it == 1) "" else "s"}" },
                        q.costPerDayMinor.takeIf { it > 0 }?.let { "${settings.money(QuitMath.saved(q, now))} saved" },
                    )
                    Text(parts.joinToString(" · "), fontSize = 12.sp, color = c.dim)
                    Row(Modifier.padding(top = 8.dp)) {
                        PillButton("I slipped", { slip = q }, style = PillStyle.OUTLINE)
                    }
                }
            }

            item { SectionTitle("Challenges", action = "Add", onAction = {
                editChallenge = Challenge(title = "", habitId = stats.firstOrNull()?.habit?.id ?: 0, target = 30.0, startDay = today, endDay = today + 29)
            }) }
            if (challenges.isEmpty()) item { Text("Give a habit a finish line: 30 days of walking, 1,000 pages this year.", fontSize = 13.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp)) }
            items(challenges, key = { "c${it.id}" }) { ch ->
                val st = stats.firstOrNull { it.habit.id == ch.habitId }
                val p = st?.let { ChallengeMath.progress(ch, today, it::completedAt, entries.filter { e -> e.habitId == ch.habitId }) }
                HosCard(Modifier.padding(bottom = 8.dp), onClick = { editChallenge = ch }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text((if (ch.completedAt != null) "🏅 " else "") + ch.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f))
                        p?.let { Text("${(it.fraction * 100).toInt()}%", fontSize = 13.sp, color = c.dim) }
                    }
                    if (st == null || p == null) { Text("Its habit was deleted", fontSize = 12.sp, color = c.terra); return@HosCard }
                    ProgressBar(p.fraction, Modifier.fillMaxWidth().padding(vertical = 8.dp), paletteColor(st.habit.color))
                    val unit = if (ch.kind == ChallengeKind.DAYS) "days" else st.habit.unit.ifBlank { "" }
                    Text(
                        "${trim(p.done)} of ${trim(p.target)} $unit · " + when {
                            ch.completedAt != null -> "completed ${Dates.relativeDay(Dates.dayOf(ch.completedAt))}"
                            p.ended -> "ended ${Dates.shortDate(ch.endDay)}"
                            ch.startDay > today -> "starts ${Dates.relativeDay(ch.startDay)}"
                            else -> "${p.daysLeft} day${if (p.daysLeft == 1L) "" else "s"} left"
                        },
                        fontSize = 12.sp, color = if (p.ended && ch.completedAt == null) c.terra else c.dim,
                    )
                }
            }
        }
    }

    editQuit?.let { q -> QuitDialog(app, q, settings) { editQuit = null } }
    slip?.let { q ->
        ConfirmDialog("Start again?", "It happens. ${q.name}: your ${QuitMath.duration(QuitMath.cleanMillis(q, now))} run is saved as your best if it was the longest.", "Start again",
            { app.applicationScope.launch { dao.upsertQuit(QuitMath.relapse(q, System.currentTimeMillis())) } }, { slip = null })
    }
    editChallenge?.let { ch -> ChallengeDialog(app, ch, stats.map { it.habit }) { editChallenge = null } }
}

private fun trim(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(v)

@Composable
private fun QuitDialog(app: HosApplication, initial: Quit, settings: AppSettings, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    var name by remember { mutableStateOf(initial.name) }
    var cost by remember { mutableStateOf(if (initial.costPerDayMinor > 0) Money.toInput(initial.costPerDayMinor) else "") }
    var since by remember { mutableLongStateOf(initial.startMillis) }
    var pick by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isNew = initial.id == 0L
    AlertDialog(
        onDismissRequest = onDismiss, shape = DialogShape, containerColor = c.card,
        title = { Text(if (isNew) "Quit something" else initial.name, color = c.text) },
        text = {
            Column {
                HosTextField(name, { name = it }, "What, e.g. Smoking")
                HosTextField(cost, { cost = it.filter { ch -> ch.isDigit() || ch == '.' } }, "It cost per day (optional, ${settings.currencySymbol})", keyboardType = KeyboardType.Decimal)
                ValueRow("Clean since", Dates.relativeDay(Dates.dayOf(since)) + " · " + Dates.time(Dates.minuteOfDay(since)), { pick = true }, HosIcons.Calendar)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val q = initial.copy(name = name.trim(), startMillis = since.coerceAtMost(System.currentTimeMillis()),
                    costPerDayMinor = cost.toDoubleOrNull()?.let { Money.toMinor(it) } ?: 0)
                app.applicationScope.launch { app.database.habitDao().upsertQuit(q) }
                onDismiss()
            }) { Text("Save", color = c.sage) }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = c.terra) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = c.dim) }
            }
        },
    )
    if (pick) DayPickerDialog(Dates.dayOf(since), { d -> since = Dates.millis(d, Dates.minuteOfDay(since)) }, { pick = false })
    if (confirmDelete) ConfirmDialog("Delete tracker?", "Its history goes too.", "Delete", {
        app.applicationScope.launch { app.database.habitDao().deleteQuit(initial) }; onDismiss()
    }, { confirmDelete = false })
}

@Composable
private fun ChallengeDialog(app: HosApplication, initial: Challenge, habits: List<com.hos.app.core.database.Habit>, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    val isNew = initial.id == 0L
    var ch by remember { mutableStateOf(initial) }
    var targetText by remember { mutableStateOf(trim(initial.target)) }
    var days by remember { mutableStateOf((initial.endDay - initial.startDay + 1).toString()) }
    var picker by remember { mutableStateOf<String?>(null) }
    val habit = habits.firstOrNull { it.id == ch.habitId }
    val target = targetText.toDoubleOrNull()?.takeIf { it > 0 }
    val length = days.toLongOrNull()?.takeIf { it in 1..3660 }
    val ok = habit != null && target != null && length != null && (ch.kind == ChallengeKind.TOTAL || target <= length)
    AlertDialog(
        onDismissRequest = onDismiss, shape = DialogShape, containerColor = c.card,
        title = { Text(if (isNew) "New challenge" else ch.title, color = c.text) },
        text = {
            Column {
                ValueRow("Habit", habit?.name ?: "Choose…", { picker = "habit" }, HosIcons.Target)
                if (habit?.kind == HabitKind.NUMERICAL) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HosChip("Days done", ch.kind == ChallengeKind.DAYS, { ch = ch.copy(kind = ChallengeKind.DAYS) })
                    HosChip("Total ${habit.unit}".trim(), ch.kind == ChallengeKind.TOTAL, { ch = ch.copy(kind = ChallengeKind.TOTAL) })
                }
                HosTextField(targetText, { targetText = it.filter { c -> c.isDigit() || c == '.' } },
                    if (ch.kind == ChallengeKind.DAYS) "Days to complete" else "Total to reach", keyboardType = KeyboardType.Decimal)
                HosTextField(days, { days = it.filter(Char::isDigit).take(4) }, "Over how many days", keyboardType = KeyboardType.Number)
                ValueRow("Starts", Dates.relativeDay(ch.startDay), { picker = "start" }, HosIcons.Calendar)
                if (target != null && length != null && ch.kind == ChallengeKind.DAYS && target > length) Text("Can't need more days than the challenge lasts", fontSize = 12.sp, color = c.terra)
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                val unit = if (ch.kind == ChallengeKind.DAYS) "days" else habit!!.unit
                val saved = ch.copy(
                    title = ch.title.ifBlank { "${trim(target!!)} ${unit.ifBlank { "" }} of ${habit!!.name}".replace("  ", " ") },
                    target = target!!, endDay = ch.startDay + length!! - 1,
                    completedAt = if (target != initial.target || ch.kind != initial.kind) null else ch.completedAt,
                )
                app.applicationScope.launch { app.database.habitDao().upsertChallenge(saved) }
                onDismiss()
            }) { Text("Save", color = if (ok) c.sage else c.faint) }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = { app.applicationScope.launch { app.database.habitDao().deleteChallenge(initial) }; onDismiss() }) { Text("Delete", color = c.terra) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = c.dim) }
            }
        },
    )
    when (picker) {
        "habit" -> ChoiceDialog("Habit", habits.map { it.name }, habits.indexOfFirst { it.id == ch.habitId }, { i ->
            ch = ch.copy(habitId = habits[i].id, kind = if (habits[i].kind == HabitKind.NUMERICAL) ch.kind else ChallengeKind.DAYS, title = if (isNew) "" else ch.title)
        }, { picker = null })
        "start" -> DayPickerDialog(ch.startDay, { ch = ch.copy(startDay = it) }, { picker = null })
    }
}

/** Compact strip on the Habits screen: clean-day counters and active challenges. Nothing when there are none. */
@Composable
fun GrowthStrip(app: HosApplication, today: Long, onOpen: () -> Unit) {
    val c = HosTheme.colors
    val quits by remember { app.database.habitDao().observeQuits() }.collectAsStateWithLifecycle(emptyList())
    val challenges by remember { app.database.habitDao().observeChallenges() }.collectAsStateWithLifecycle(emptyList())
    val active = challenges.filter { it.completedAt == null && it.endDay >= today && it.startDay <= today }
    if (quits.isEmpty() && active.isEmpty()) return
    val now = rememberNow()
    HosCard(Modifier.padding(top = 6.dp), onClick = onOpen) {
        quits.forEach { q -> Text("🚫 ${q.name} · ${QuitMath.duration(QuitMath.cleanMillis(q, now))} clean", fontSize = 13.sp, color = c.text) }
        active.forEach { ch -> Text("🏁 ${ch.title} · ${ch.endDay - today + 1} days left", fontSize = 13.sp, color = c.dim) }
    }
}
