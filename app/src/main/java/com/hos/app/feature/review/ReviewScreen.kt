package com.hos.app.feature.review

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.database.BudgetType
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.habits.observeStats
import com.hos.app.core.money.MoneySummary
import com.hos.app.core.money.ReviewMath
import com.hos.app.core.time.Dates
import com.hos.app.feature.money.BudgetCard
import com.hos.app.feature.money.BudgetProgress
import com.hos.app.feature.money.observeBudgetProgress
import com.hos.app.ui.HosCard
import com.hos.app.ui.IconAction
import com.hos.app.ui.HosIcons
import com.hos.app.ui.ProgressBar
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.Segmented
import com.hos.app.ui.money
import com.hos.app.ui.paletteColor
import com.hos.app.ui.theme.HosTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

private data class HabitLine(val name: String, val color: Int, val done: Int, val score: Double, val bestRun: Int)

private data class Review(
    val money: MoneySummary,
    val prevExpense: Long,
    val tasksDone: Int,
    val habits: List<HabitLine>,
    val budgets: List<BudgetProgress>,
    val monthlyExpense: List<Long>, // year only
)

/** [yearArg] 0 = weekly review; otherwise the year to review. Arrows move to earlier/later periods. */
@Composable
fun ReviewScreen(app: HosApplication, yearArg: Int, nav: NavController) {
    val c = HosTheme.colors
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val today = remember { Dates.today() }
    var mode by rememberSaveable { mutableIntStateOf(if (yearArg == 0) 0 else 1) } // 0 week, 1 year
    var offset by rememberSaveable { mutableIntStateOf(if (yearArg == 0) 0 else yearArg - LocalDate.now().year) }
    val todayDate = LocalDate.ofEpochDay(today)
    val (from, to) = if (mode == 0) {
        val start = todayDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.of(settings.firstDayOfWeek))).plusWeeks(offset.toLong())
        start to start.plusWeeks(1)
    } else {
        val start = LocalDate.of(todayDate.year + offset, 1, 1)
        start to start.plusYears(1)
    }
    val title = if (mode == 0) "${Dates.shortDate(from.toEpochDay())} – ${Dates.shortDate(to.toEpochDay() - 1)}" else "${from.year}"
    val isCurrent = offset == 0

    val review by produceState<Review?>(null, from, to) {
        value = null
        value = withContext(Dispatchers.IO) { load(app, from.toEpochDay(), to.toEpochDay(), if (mode == 0) from.minusWeeks(1) else from.minusYears(1), today, mode == 1, isCurrent && mode == 0) }
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(if (mode == 0) "Week in review" else "Year in review", onBack = { nav.popBackStack() })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item {
                Segmented(listOf("Week", "Year"), mode, { mode = it; offset = 0 })
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    IconAction(HosIcons.ChevronLeft, if (mode == 0) "Previous week" else "Previous year") { offset-- }
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    if (offset < 0) IconAction(HosIcons.ChevronRight, if (mode == 0) "Next week" else "Next year") { offset++ }
                    else Spacer(Modifier.width(48.dp))
                }
            }
            val r = review ?: run { item { Text("Loading…", color = c.faint, modifier = Modifier.padding(16.dp)) }; return@LazyColumn }
            if (mode == 0 && settings.geminiOn && settings.geminiCoach && settings.geminiKeySealed.isNotEmpty()) item(key = "coach") {
                CoachCard(app, settings, r, from.toEpochDay(), to.toEpochDay(), today)
            }

            item { SectionTitle("Money") }
            item {
                HosCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("Earned", settings.money(r.money.income), c.sage)
                        Stat("Spent", settings.money(r.money.expense), c.terra)
                        Stat("Kept", settings.money(r.money.income - r.money.expense, signed = true), c.text)
                    }
                    if (r.prevExpense > 0) {
                        val change = ((r.money.expense - r.prevExpense) * 100 / r.prevExpense).toInt()
                        Text(
                            "Spending ${if (change >= 0) "up" else "down"} ${kotlin.math.abs(change)}% on the ${if (mode == 0) "week" else "year"} before",
                            fontSize = 13.sp, color = if (change > 0) c.terra else c.sage, modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    if (r.money.topCategories.isNotEmpty()) {
                        Text("Where it went", fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                        val max = r.money.topCategories.first().minor.coerceAtLeast(1)
                        r.money.topCategories.forEach { cat ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                                Text(cat.name, fontSize = 13.sp, color = c.text, modifier = Modifier.width(110.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                ProgressBar(cat.minor.toFloat() / max, Modifier.weight(1f), paletteColor(cat.color ?: 0))
                                Text(settings.money(cat.minor), fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                }
            }
            if (mode == 1) item {
                HosCard(Modifier.padding(top = 10.dp)) {
                    Text("Spending by month", fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(bottom = 8.dp))
                    MonthBars(r.monthlyExpense, c.terra)
                }
            }
            if (r.budgets.isNotEmpty()) {
                item { SectionTitle("Budgets") }
                r.budgets.forEach { p -> item(key = "b${p.budget.id}") { BudgetCard(p, settings, Modifier.padding(bottom = 8.dp)) { nav.navigate(Routes.budgetDetail(p.budget.id)) } } }
            }

            item { SectionTitle("Habits") }
            item {
                HosCard {
                    if (r.habits.isEmpty()) Text("No habits yet.", fontSize = 13.sp, color = c.faint)
                    r.habits.forEach { h ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 5.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(h.name, fontSize = 14.sp, color = c.text)
                                Text("${h.done} ${if (h.done == 1) "day" else "days"} done · longest run ${h.bestRun}", fontSize = 12.sp, color = c.faint)
                            }
                            Text("${(h.score * 100).toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = paletteColor(h.color))
                        }
                    }
                }
            }

            item { SectionTitle("Tasks") }
            item {
                HosCard {
                    Text("${r.tasksDone} ${if (r.tasksDone == 1) "task" else "tasks"} completed", fontSize = 15.sp, color = c.text)
                }
            }
        }
    }
}

private suspend fun load(app: HosApplication, from: Long, to: Long, prevFrom: LocalDate, today: Long, year: Boolean, withBudgets: Boolean): Review {
    val money = app.database.moneyDao()
    val rows = money.between(Dates.startOfDay(from), Dates.startOfDay(to))
    val prev = ReviewMath.summarize(money.between(Dates.startOfDay(prevFrom.toEpochDay()), Dates.startOfDay(from))).expense
    val end = minOf(to, today + 1) // don't count days that haven't happened
    val habits = app.database.habitDao().observeStats(today).first().filter { !it.habit.isArchived }.map { st ->
        HabitLine(st.habit.name, st.habit.color, (from until end).count { st.completedAt(it) }, st.scoreAt(end - 1),
            ReviewMath.longestRun(st::completedAt, from, end))
    }.sortedByDescending { it.score }
    val budgets = if (withBudgets) observeBudgetProgress(app, today).first().filter { !it.budget.isArchived && it.budget.type == BudgetType.EXPENSE } else emptyList()
    val monthly = if (!year) emptyList() else (1..12).map { m ->
        val start = LocalDate.ofEpochDay(from).withMonth(m)
        ReviewMath.summarize(rows.filter { Dates.dayOf(it.txn.epochMillis) in start.toEpochDay() until start.plusMonths(1).toEpochDay() }).expense
    }
    return Review(ReviewMath.summarize(rows), prev, app.database.taskDao().doneBetween(Dates.startOfDay(from), Dates.startOfDay(to)), habits, budgets, monthly)
}

@Composable
private fun Stat(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(label, fontSize = 12.sp, color = HosTheme.colors.dim)
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun MonthBars(values: List<Long>, color: androidx.compose.ui.graphics.Color) {
    val c = HosTheme.colors
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = "Monthly spending bar chart" }) {
        val slot = size.width / 12
        val bar = slot * 0.6f
        values.forEachIndexed { i, v ->
            val h = size.height * v / max
            drawRoundRect(color, Offset(i * slot + (slot - bar) / 2, size.height - h), Size(bar, h), CornerRadius(6f, 6f))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        "JFMAMJJASOND".forEach { Text("$it", fontSize = 10.sp, color = c.faint, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
    Spacer(Modifier.height(4.dp))
}

/** ✨ Weekly coach: sends only habit names and counts, tasks done, overdue count and average mood — no money, no notes. */
@Composable
private fun CoachCard(app: HosApplication, settings: AppSettings, r: Review, from: Long, to: Long, today: Long) {
    val c = HosTheme.colors
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var note by androidx.compose.runtime.remember(from) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var error by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    HosCard(Modifier.padding(top = 8.dp)) {
        Text("✨ Coach", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        note?.let { Text(it, fontSize = 14.sp, color = c.text, modifier = Modifier.padding(top = 6.dp)) }
        error?.let { Text(it, fontSize = 12.sp, color = c.terra, modifier = Modifier.padding(top = 6.dp)) }
        com.hos.app.ui.PillButton(if (busy) "Thinking…" else if (note == null) "Coach me on this week" else "Ask again", {
            if (busy) return@PillButton
            busy = true; error = null
            scope.launch {
                val key = com.hos.app.core.backup.KeystoreBox.open(settings.geminiKeySealed)
                if (key == null) error = "Gemini key couldn't be read — enter it again in Settings"
                else {
                    val days = (minOf(to, today + 1) - from).coerceAtLeast(1)
                    val overdue = withContext(Dispatchers.IO) { app.database.taskDao().overdue(today).size }
                    val moods = withContext(Dispatchers.IO) { app.database.habitDao().dayNotesBetween(from, to) }.filter { it.mood > 0 }
                    val summary = buildString {
                        appendLine("Week of ${Dates.shortDate(from)}, $days day(s) so far.")
                        appendLine("Habits (days done out of $days, strength %, best run):")
                        r.habits.forEach { appendLine("- ${it.name}: ${it.done}/$days, ${(it.score * 100).toInt()}%, best run ${it.bestRun}") }
                        if (r.habits.isEmpty()) appendLine("- none yet")
                        appendLine("Tasks completed: ${r.tasksDone}. Tasks overdue now: $overdue.")
                        if (moods.isNotEmpty()) appendLine("Average mood: ${"%.1f".format(moods.map { it.mood }.average())} of 5 over ${moods.size} check-ins.")
                    }
                    runCatching { com.hos.app.core.ai.Gemini.coach(key, settings.geminiModel, summary) }
                        .onSuccess { note = it }.onFailure { error = it.message ?: "Gemini didn't answer" }
                    key.fill(' ')
                }
                busy = false
            }
        }, Modifier.padding(top = 8.dp), com.hos.app.ui.PillStyle.TONAL)
    }
}
