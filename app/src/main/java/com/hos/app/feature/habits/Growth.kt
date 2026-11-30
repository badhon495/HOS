@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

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
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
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
import com.hos.app.core.habits.sharedStats
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.EditorPage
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
    val stats by remember { dao.sharedStats(today) }.collectAsStateWithLifecycle(emptyList())
    val challengeHabits = challenges.map { it.habitId }.distinct()
    // Only the entries challenges need, not the whole table.
    val entries by remember(challengeHabits) { if (challengeHabits.isEmpty()) kotlinx.coroutines.flow.flowOf(emptyList()) else dao.observeEntriesIn(challengeHabits) }
        .collectAsStateWithLifecycle(emptyList())
    val now = rememberNow()
    var editQuit by remember { mutableStateOf<Quit?>(null) }
    var slip by remember { mutableStateOf<Quit?>(null) }
    var editChallenge by remember { mutableStateOf<Challenge?>(null) }
    var craving by remember { mutableStateOf<Quit?>(null) }
    val events by remember { dao.observeQuitEvents() }.collectAsStateWithLifecycle(emptyList())
    val wallets by remember { app.database.moneyDao().observeWalletBalances() }.collectAsStateWithLifecycle(emptyList())
    val canMove = wallets.any { !it.wallet.isArchived && it.wallet.kind == com.hos.app.core.database.WalletKind.LIQUID } &&
        wallets.any { !it.wallet.isArchived && it.wallet.kind == com.hos.app.core.database.WalletKind.SAVINGS }
    val snackbar = com.hos.app.ui.LocalSnackbar.current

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
            if (quits.isNotEmpty()) item(key = "quits") { CardRow(quits, { "q${it.id}" }) { q, m ->
                HosCard(m, onClick = { editQuit = q }, padding = 20.dp) {
                    Text(q.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // The live counter is the point of the screen, so it gets the size.
                    Text(QuitMath.duration(QuitMath.cleanMillis(q, now)), fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Light, color = c.sage,
                        modifier = Modifier.padding(top = 2.dp))
                    QuitMath.milestoneProgress(q, now)?.let { (frac, next) ->
                        ProgressBar(frac, Modifier.padding(top = 12.dp), c.sage, height = 6.dp)
                        Text("Next: ${QuitMath.milestoneLabel(next)} clean", fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(top = 6.dp))
                    }
                    val mine = events.filter { it.quitId == q.id }
                    val slips = mine.filter { it.kind == com.hos.app.core.database.QuitEventKind.SLIP }
                    val urges = mine.filter { it.kind == com.hos.app.core.database.QuitEventKind.URGE }
                    // The year's total survives a slip, so one bad day doesn't wipe the bigger number.
                    val yearDays = QuitMath.cleanDaysThisYear(q, slips, now)
                    val stats = listOfNotNull(
                        QuitMath.duration(QuitMath.best(q, now)) to "best run",
                        "$yearDays" to "clean days this year",
                        q.costPerDayMinor.takeIf { it > 0 }?.let { settings.money(QuitMath.saved(q, now)) to "saved" },
                        q.relapses.takeIf { it > 0 }?.let { "$it" to if (it == 1) "slip" else "slips" },
                        urges.size.takeIf { it > 0 }?.let { "$it" to if (it == 1) "urge resisted" else "urges resisted" },
                    )
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.fillMaxWidth().padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        stats.forEach { (value, label) ->
                            Column {
                                Text(value, fontSize = 16.sp, color = c.text)
                                Text(label, fontSize = 12.sp, color = c.dim)
                            }
                        }
                    }
                    QuitMath.urgeSummary(urges, now)?.let { Text(it, fontSize = 13.sp, color = c.sage, modifier = Modifier.padding(top = 12.dp)) }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Craving now", { craving = q }, Modifier.weight(1f))
                        PillButton("I slipped", { slip = q }, Modifier.weight(1f), style = PillStyle.OUTLINE)
                    }
                    val unmoved = QuitMath.unmoved(q, now)
                    if (canMove && unmoved > 0) PillButton("Move ${settings.money(unmoved)} to savings", {
                        app.applicationScope.launch { app.habits.moveQuitSavings(q)?.let { snackbar?.show("${settings.money(it)} moved to savings") } }
                    }, Modifier.padding(top = 8.dp), style = PillStyle.TONAL)
                }
            } }

            item { SectionTitle("Challenges", action = "Add", onAction = {
                editChallenge = Challenge(title = "", habitId = stats.firstOrNull()?.habit?.id ?: 0, target = 30.0, startDay = today, endDay = today + 29)
            }) }
            if (challenges.isEmpty()) item { Text("Give a habit a finish line: 30 days of walking, 1,000 pages this year.", fontSize = 13.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp)) }
            if (challenges.isNotEmpty()) item(key = "challenges") { CardRow(challenges, { "c${it.id}" }) { ch, m ->
                val st = stats.firstOrNull { it.habit.id == ch.habitId }
                val p = st?.let { ChallengeMath.progress(ch, today, it::completedAt, entries.filter { e -> e.habitId == ch.habitId }) }
                HosCard(m, onClick = { editChallenge = ch }, padding = 20.dp) {
                    val tint = st?.let { paletteColor(it.habit.color) } ?: c.dim
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(ch.title.ifBlank { "Challenge" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            st?.let { Text(it.habit.name, fontSize = 13.sp, color = c.dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                        p?.let { Text(if (ch.completedAt != null) "Done" else "${(it.fraction * 100).toInt()}%", fontSize = 28.sp, fontWeight = FontWeight.Light, color = tint, modifier = Modifier.padding(start = 12.dp)) }
                    }
                    if (st == null || p == null) { Text("Its habit was deleted", fontSize = 13.sp, color = c.terra, modifier = Modifier.padding(top = 8.dp)); return@HosCard }
                    ProgressBar(p.fraction, Modifier.padding(top = 14.dp, bottom = 8.dp), tint)
                    val unit = if (ch.kind == ChallengeKind.DAYS) "days" else st.habit.unit
                    Row {
                        Text("${trim(p.done)} of ${trim(p.target)} $unit".trim(), fontSize = 13.sp, color = c.text, modifier = Modifier.weight(1f))
                        Text(
                            when {
                                ch.completedAt != null -> "Finished ${Dates.relativeDay(Dates.dayOf(ch.completedAt))}"
                                p.ended -> "Ended ${Dates.shortDate(ch.endDay)}"
                                ch.startDay > today -> "Starts ${Dates.relativeDay(ch.startDay)}"
                                else -> "${p.daysLeft} day${if (p.daysLeft == 1L) "" else "s"} left"
                            },
                            fontSize = 13.sp, color = if (p.ended && ch.completedAt == null) c.terra else c.dim,
                        )
                    }
                }
            } }
        }
    }

    editQuit?.let { q -> QuitDialog(app, q, settings, events.filter { it.quitId == q.id && it.kind == com.hos.app.core.database.QuitEventKind.URGE }) { editQuit = null } }
    slip?.let { q ->
        ConfirmDialog("Start again?", "It happens. ${q.name}: your ${QuitMath.duration(QuitMath.cleanMillis(q, now))} run is saved as your best if it was the longest.", "Start again",
            {
                app.applicationScope.launch { app.habits.slip(q) }
                snackbar?.show("Count started again", "Undo") { app.applicationScope.launch { app.habits.undoSlip(q.id) } }
            }, { slip = null })
    }
    craving?.let { q -> CravingDialog(app, q) { craving = null } }
    editChallenge?.let { ch -> ChallengeDialog(app, ch, stats.map { it.habit }) { editChallenge = null } }
}

private val feelings = listOf("Bored", "Stressed", "Tired", "Lonely", "Anxious", "Angry", "Happy", "Social")
private const val BREATH_SECONDS = 120

/** In the moment of a craving: a full-screen 2-minute breathing timer, the person's own reason, and an optional urge log. */
@Composable
private fun CravingDialog(app: HosApplication, q: Quit, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    var round by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var left by remember { androidx.compose.runtime.mutableIntStateOf(BREATH_SECONDS) }
    var intensity by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var feeling by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    LaunchedEffect(round) { left = BREATH_SECONDS; while (left > 0) { delay(1000); left-- } }
    val elapsed = BREATH_SECONDS - left
    // 4 s in, 6 s out: a slow exhale calms the urge.
    val inhaling = left > 0 && elapsed % 10 < 4
    val scale by androidx.compose.animation.core.animateFloatAsState(if (left == 0) 0.7f else if (inhaling) 1f else 0.55f,
        androidx.compose.animation.core.tween(if (inhaling) 4000 else 6000), label = "breath")
    val center = androidx.compose.ui.text.style.TextAlign.Center
    EditorPage(
        "Ride it out", onDismiss, saveEnabled = intensity > 0, saveLabel = "Log urge",
        onSave = { app.applicationScope.launch { app.habits.logUrge(q.id, intensity, feeling, place) } },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            androidx.compose.foundation.layout.Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.layout.Box(Modifier.size(260.dp * scale).clip(androidx.compose.foundation.shape.CircleShape).background(c.sageSoft.copy(alpha = 0.45f)))
                androidx.compose.foundation.layout.Box(Modifier.size(180.dp * scale).clip(androidx.compose.foundation.shape.CircleShape).background(c.sageSoft))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (left == 0) "Done" else if (inhaling) "Breathe in" else "Breathe out", color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Light)
                    if (left > 0) Text("%d:%02d".format(left / 60, left % 60), fontSize = 14.sp, color = c.dim, modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (left == 0) {
                Text("Two minutes. The urge usually fades by now.", fontSize = 14.sp, color = c.dim, textAlign = center)
                TextButton(onClick = { round++ }) { Text("Breathe again", color = c.sage) }
            }
            if (q.reason.isNotBlank()) HosCard(Modifier.fillMaxWidth().padding(top = 16.dp), padding = 20.dp) {
                Text("Why you're quitting", fontSize = 12.sp, color = c.dim, textAlign = center, modifier = Modifier.fillMaxWidth())
                Text("\u201C${q.reason}\u201D", fontSize = 18.sp, color = c.text, fontWeight = FontWeight.Medium, textAlign = center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
        SectionTitle("Log this urge (optional)", Modifier.padding(top = 12.dp))
        Text("How strong", fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            (1..5).forEach { n -> HosChip("$n", intensity == n, { intensity = n }, Modifier.weight(1f)) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            Text("Mild", fontSize = 12.sp, color = c.faint, modifier = Modifier.weight(1f))
            Text("Intense", fontSize = 12.sp, color = c.faint)
        }
        Text("Feeling", fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            feelings.forEach { f -> HosChip(f, feeling == f, { feeling = if (feeling == f) "" else f }) }
        }
        Spacer(Modifier.size(16.dp))
        HosTextField(place, { place = it.take(40) }, "Where, e.g. home, work")
    }
}

/** Cards side by side, swiped right to left; the next one peeks in so it's clear there are more. */
@Composable
private fun <T> CardRow(list: List<T>, key: (T) -> Any, card: @Composable (T, Modifier) -> Unit) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.foundation.lazy.LazyRow(
        state = state, flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(state),
        horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
    ) {
        items(list, key = key) { card(it, Modifier.fillParentMaxWidth(if (list.size == 1) 1f else 0.88f)) }
    }
}

private fun trim(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(v)

@Composable
private fun QuitDialog(app: HosApplication, initial: Quit, settings: AppSettings, urges: List<com.hos.app.core.database.QuitEvent>, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    var name by remember { mutableStateOf(initial.name) }
    var cost by remember { mutableStateOf(if (initial.costPerDayMinor > 0) Money.toInput(initial.costPerDayMinor) else "") }
    var since by remember { mutableLongStateOf(initial.startMillis) }
    var reason by remember { mutableStateOf(initial.reason) }
    var confirmUndo by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    val isNew = initial.id == 0L
    EditorPage(
        if (isNew) "Quit something" else initial.name, onDismiss, saveEnabled = name.isNotBlank(),
        onSave = {
            val q = initial.copy(name = name.trim(), reason = reason.trim(), startMillis = since.coerceAtMost(System.currentTimeMillis()),
                costPerDayMinor = cost.toDoubleOrNull()?.let { Money.toMinor(it) } ?: 0)
            app.applicationScope.launch { app.habits.saveQuit(q) }
        },
        onDelete = if (isNew) null else ({ app.applicationScope.launch { app.habits.deleteQuit(initial) } }),
        deleteTitle = "Delete tracker?", deleteText = "Its history goes too.",
    ) {
        HosTextField(name, { name = it }, "What, e.g. Smoking")
        HosTextField(reason, { reason = it.take(200) }, "Why you're quitting (shown when a craving hits)")
        HosTextField(cost, { cost = it.filter { ch -> ch.isDigit() || ch == '.' } }, "It cost per day (optional, ${settings.currencySymbol})", keyboardType = KeyboardType.Decimal)
        ValueRow("Clean since", Dates.relativeDay(Dates.dayOf(since)) + " · " + Dates.time(Dates.minuteOfDay(since)), { pick = true }, HosIcons.Calendar)
        if (initial.relapses > 0) TextButton(onClick = { confirmUndo = true }) { Text("Undo last slip", color = c.sage) }
        if (urges.isNotEmpty()) {
            SectionTitle("Urges logged (${urges.size})")
            urges.sortedByDescending { it.atMillis }.forEach { u ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(listOf(u.feeling, u.place).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "Urge" }, fontSize = 14.sp, color = c.text)
                        Text(Dates.relativeDay(Dates.dayOf(u.atMillis)) + " · " + Dates.time(Dates.minuteOfDay(u.atMillis)), fontSize = 12.sp, color = c.dim)
                    }
                    Text("${u.intensity}/5", fontSize = 14.sp, color = c.sage)
                }
            }
        }
    }
    if (pick) DayPickerDialog(Dates.dayOf(since), { d -> since = Dates.millis(d, Dates.minuteOfDay(since)) }, { pick = false })
    if (confirmUndo) ConfirmDialog("Undo last slip?", "For a slip logged by mistake: the clean run goes back to what it was before.", "Undo slip", {
        app.applicationScope.launch { app.habits.undoSlip(initial.id) }; onDismiss()
    }, { confirmUndo = false })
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
    EditorPage(
        if (isNew) "New challenge" else ch.title, onDismiss, saveEnabled = ok,
        onSave = {
            val unit = if (ch.kind == ChallengeKind.DAYS) "days" else habit!!.unit
            val saved = ch.copy(
                title = ch.title.ifBlank { "${trim(target!!)} ${unit.ifBlank { "" }} of ${habit!!.name}".replace("  ", " ") },
                target = target!!, endDay = ch.startDay + length!! - 1,
                completedAt = if (target != initial.target || ch.kind != initial.kind) null else ch.completedAt,
            )
            app.applicationScope.launch { app.database.habitDao().upsertChallenge(saved) }
        },
        onDelete = if (isNew) null else ({ app.applicationScope.launch { app.database.habitDao().deleteChallenge(initial) } }),
        deleteTitle = "Delete challenge?",
    ) {
        ValueRow("Habit", habit?.name ?: "Choose…", { picker = "habit" }, HosIcons.Target)
        if (habit?.kind == HabitKind.NUMERICAL) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HosChip("Days done", ch.kind == ChallengeKind.DAYS, { ch = ch.copy(kind = ChallengeKind.DAYS) })
            HosChip("Total ${habit.unit}".trim(), ch.kind == ChallengeKind.TOTAL, { ch = ch.copy(kind = ChallengeKind.TOTAL) })
        }
        HosTextField(targetText, { targetText = it.filter { c -> c.isDigit() || c == '.' } },
            if (ch.kind == ChallengeKind.DAYS) "Days to complete" else "Total to reach", keyboardType = KeyboardType.Decimal)
        HosTextField(days, { days = it.filter(Char::isDigit).take(4) }, "Over how many days", keyboardType = KeyboardType.Number)
        ValueRow("Starts", Dates.relativeDay(ch.startDay), { picker = "start" }, HosIcons.Calendar)
        if (target != null && length != null && ch.kind == ChallengeKind.DAYS && target > length) Text("Can't need more days than the challenge lasts", fontSize = 12.sp, color = c.terra)
    }
    when (picker) {
        "habit" -> ChoiceDialog("Habit", habits.map { it.name }, habits.indexOfFirst { it.id == ch.habitId }, { i ->
            ch = ch.copy(habitId = habits[i].id, kind = if (habits[i].kind == HabitKind.NUMERICAL) ch.kind else ChallengeKind.DAYS, title = if (isNew) "" else ch.title)
        }, { picker = null })
        "start" -> DayPickerDialog(ch.startDay, { ch = ch.copy(startDay = it) }, { picker = null })
    }
}
