package com.hos.app.feature.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.DayNote
import com.hos.app.core.habits.HabitStats
import com.hos.app.ui.HosCard
import com.hos.app.ui.money
import com.hos.app.core.habits.observeStats
import kotlinx.coroutines.flow.first
import com.hos.app.ui.HosTextField
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.launch

val MOOD_FACES = listOf("😣", "🙁", "😐", "🙂", "😄")
val MOOD_NAMES = listOf("Awful", "Bad", "Okay", "Good", "Great")

/** "How was today?": one tap for mood, optional one-line note. Saved per day. */
@Composable
fun DailyCheckIn(app: HosApplication, today: Long, modifier: Modifier = Modifier, title: String? = null, onHistory: (() -> Unit)? = null) {
    val c = HosTheme.colors
    val dao = app.database.habitDao()
    val saved by remember(today) { dao.observeDayNote(today) }.collectAsStateWithLifecycle(null)
    var note by remember(today) { mutableStateOf("") }
    var editing by remember(today) { mutableStateOf(false) }
    LaunchedEffect(saved?.note) { if (!editing) note = saved?.note.orEmpty() }
    fun save(n: DayNote) = app.applicationScope.launch { dao.upsertDayNote(n) }
    val mood = saved?.mood ?: 0
    HosCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title ?: if (mood == 0) "How was today?" else "Today felt ${MOOD_NAMES[mood - 1].lowercase()}",
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f),
            )
            if (onHistory != null) Text("History", fontSize = 13.sp, color = c.sage, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onHistory).padding(6.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
            MOOD_FACES.forEachIndexed { i, face ->
                val sel = mood == i + 1
                val shape = RoundedCornerShape(16.dp)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f).clip(shape).background(if (sel) c.sageSoft else c.surface)
                        .border(1.dp, if (sel) c.sageMid else androidx.compose.ui.graphics.Color.Transparent, shape)
                        .clickable(role = Role.RadioButton, onClickLabel = MOOD_NAMES[i]) {
                            save((saved ?: DayNote(today)).copy(mood = if (sel) 0 else i + 1, note = note.trim()))
                        }
                        .padding(vertical = 8.dp),
                ) {
                    Text(face, fontSize = 22.sp)
                    Text(MOOD_NAMES[i], fontSize = 10.sp, color = if (sel) c.text else c.faint)
                }
            }
        }
        HosTextField(
            note, { note = it.take(200); editing = true; save((saved ?: DayNote(today)).copy(note = it.take(200).trim())) },
            "A line about today (optional)", Modifier.padding(top = 6.dp),
        )
    }
}

/**
 * Average mood on days this habit was done vs other days with a check-in.
 * Null until there are at least 3 check-ins on each side, so it never draws a pattern from one day.
 */
fun moodPattern(stats: HabitStats, notes: List<DayNote>): Pair<Double, Double>? {
    val (done, notDone) = notes.filter { it.mood > 0 && it.epochDay <= stats.today }.partition { stats.completedAt(it.epochDay) }
    if (done.size < 3 || notDone.size < 3) return null
    return done.map { it.mood }.average() to notDone.map { it.mood }.average()
}

/**
 * "What affects my mood": over the last 30 finished days, how mood differs on days a habit was done,
 * a task was finished, and how spending differs on good and bad days. Links, not causes.
 */
@Composable
private fun MoodInsightsCard(app: HosApplication, today: Long) {
    val c = HosTheme.colors
    val settings by app.prefs.settings.collectAsStateWithLifecycle(com.hos.app.core.datastore.AppSettings())
    val moods by remember { app.database.habitDao().observeMoods() }.collectAsStateWithLifecycle(emptyList())
    val days = remember(today) { ((today - 30) until today).toList() }
    val rated = moods.count { it.epochDay in days }
    val lines by androidx.compose.runtime.produceState(emptyList<String>(), moods, settings.currencySymbol) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val from = com.hos.app.core.time.Dates.startOfDay(days.first())
            val to = com.hos.app.core.time.Dates.startOfDay(today)
            val spend = app.database.moneyDao().between(from, to).filter { it.txn.type == com.hos.app.core.database.TxnType.EXPENSE }
                .groupBy { com.hos.app.core.time.Dates.dayOf(it.txn.epochMillis) }
                .mapValues { (_, r) -> r.sumOf { kotlin.math.round(it.txn.amountMinor * it.walletRate).toLong() } }
            val habits = app.database.habitDao().observeStats(today).first().map { st -> st.habit.name to { d: Long -> st.completedAt(d) } }
            val tasks = app.database.taskDao().completedTimes(from, to).groupingBy { com.hos.app.core.time.Dates.dayOf(it) }.eachCount()
            val moodByDay = moods.filter { it.epochDay in days }.associate { it.epochDay to it.mood }
            com.hos.app.core.insights.Patterns.find(days, spend, habits, moodByDay, limit = 10, tasksDone = tasks).mapNotNull { p ->
                when (p) {
                    is com.hos.app.core.insights.Pattern.HabitMood -> moodLine("you do ${p.habit}", p.done, p.missed)
                    is com.hos.app.core.insights.Pattern.TasksMood -> moodLine("you finish a task", p.withTasks, p.without)
                    is com.hos.app.core.insights.Pattern.MoodSpend -> spendLine(p.good, p.bad) { settings.money(it) }
                    is com.hos.app.core.insights.Pattern.HabitSpend -> null // about money, not mood; shown on Budget
                }
            }.take(4)
        }
    }
    HosCard(Modifier.padding(top = 10.dp)) {
        Text("What affects your mood", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        Text("Last 30 days", fontSize = 12.sp, color = c.faint)
        when {
            lines.isNotEmpty() -> lines.forEach { Text(it, fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(top = 8.dp)) }
            rated < 10 -> Text("Check in on at least 10 days this month to see what lifts or lowers your mood ($rated so far).", fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(top = 8.dp))
            else -> Text("No clear links yet. Your mood looks about the same whatever you did.", fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(top = 8.dp))
        }
        if (lines.isNotEmpty()) Text("Links in your own data, not proof of cause.", fontSize = 11.sp, color = c.faint, modifier = Modifier.padding(top = 8.dp))
    }
}

/** "Your mood is higher on days you walk (4.2 vs 3.1)." */
internal fun moodLine(what: String, on: Double, off: Double): String =
    "Your mood is ${if (on > off) "higher" else "lower"} on days $what (%.1f vs %.1f).".format(on, off)

/** "You spend 40% more on bad-mood days (৳700 vs ৳500 a day)." */
internal fun spendLine(good: Long, bad: Long, money: (Long) -> String): String {
    val more = bad > good
    val (hi, lo) = if (more) bad to good else good to bad
    val pct = if (lo > 0) ((hi - lo) * 100 / lo) else 100
    return "You spend $pct% more on ${if (more) "bad" else "good"}-mood days (${money(hi)} vs ${money(lo)} a day)."
}

/** Mood calendar: a year of check-ins, coloured by mood; tap a day to see or change it. */
@Composable
fun MoodCalendarScreen(app: HosApplication, onBack: () -> Unit) {
    val c = HosTheme.colors
    val today = remember { com.hos.app.core.time.Dates.today() }
    var year by remember { mutableStateOf(java.time.LocalDate.ofEpochDay(today).year) }
    val first = java.time.LocalDate.of(year, 1, 1)
    val notes by remember(year) {
        app.database.habitDao().observeDayNotes(first.toEpochDay(), first.plusYears(1).toEpochDay())
    }.collectAsStateWithLifecycle(emptyList())
    val byDay = notes.associateBy { it.epochDay }
    var open by remember { mutableStateOf<Long?>(null) }
    val rated = notes.filter { it.mood > 0 }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        com.hos.app.ui.ScreenHeader("Mood", subtitle = if (rated.isEmpty()) "No check-ins yet" else "${rated.size} days · average %.1f / 5".format(rated.map { it.mood }.average()), onBack = onBack)
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        // Open on this month, not January: two items (year row, insights) come before the months.
        LaunchedEffect(Unit) { if (year == java.time.LocalDate.ofEpochDay(today).year) listState.scrollToItem(2 + java.time.LocalDate.ofEpochDay(today).monthValue - 1) }
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.weight(1f),
            state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.hos.app.ui.IconAction(com.hos.app.ui.HosIcons.ChevronLeft, "Previous year", { year-- })
                    Text("$year", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    com.hos.app.ui.IconAction(com.hos.app.ui.HosIcons.ChevronRight, "Next year", { if (year < java.time.LocalDate.ofEpochDay(today).year) year++ })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    MOOD_NAMES.forEachIndexed { i, n ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.layout.Box(Modifier.padding(end = 4.dp).size(10.dp).clip(RoundedCornerShape(3.dp)).background(moodColor(i + 1)))
                            Text(n, fontSize = 11.sp, color = c.faint)
                        }
                    }
                }
            }
            item { MoodInsightsCard(app, today) }
            items(12) { i ->
                val month = first.withMonth(i + 1)
                if (month.toEpochDay() > today) return@items
                HosCard(Modifier.padding(top = 10.dp)) {
                    Text(month.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    val lead = month.dayOfWeek.value - 1 // Monday-first grid
                    val cells = (List(lead) { null } + (1..month.lengthOfMonth()).map { month.withDayOfMonth(it).toEpochDay() })
                    cells.chunked(7).forEach { week ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                            week.forEach { d ->
                                val n = d?.let { byDay[it] }
                                androidx.compose.foundation.layout.Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(8.dp))
                                        .background(if (d == null) androidx.compose.ui.graphics.Color.Transparent else if (n != null && n.mood > 0) moodColor(n.mood) else c.surface)
                                        .then(if (d != null && d <= today) Modifier.clickable(onClickLabel = "Check-in") { open = d } else Modifier),
                                ) {
                                    if (d != null) Text(
                                        java.time.LocalDate.ofEpochDay(d).dayOfMonth.toString() + if (n?.note?.isNotBlank() == true) "•" else "",
                                        fontSize = 11.sp, color = if (n != null && n.mood > 0) androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.75f) else c.faint,
                                    )
                                }
                            }
                            repeat(7 - week.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
    open?.let { d ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { open = null }) {
            DailyCheckIn(app, d, title = com.hos.app.core.time.Dates.relativeDay(d))
        }
    }
}

@Composable
fun moodColor(mood: Int): androidx.compose.ui.graphics.Color = when (mood) {
    1 -> androidx.compose.ui.graphics.Color(0xFFD9826B)
    2 -> androidx.compose.ui.graphics.Color(0xFFE5B07A)
    3 -> androidx.compose.ui.graphics.Color(0xFFD9D2A6)
    4 -> androidx.compose.ui.graphics.Color(0xFFB5CC8E)
    else -> androidx.compose.ui.graphics.Color(0xFF74A64F) // clearly darker than Good
}
