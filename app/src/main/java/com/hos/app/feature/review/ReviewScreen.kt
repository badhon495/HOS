package com.hos.app.feature.review

import com.hos.app.core.i18n.tr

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
import com.hos.app.feature.budget.BudgetCard
import com.hos.app.feature.budget.BudgetProgress
import com.hos.app.feature.budget.observeBudgetProgress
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

    LazyColumn(Modifier.fillMaxSize().background(c.bg), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item {
            ScreenHeader(if (mode == 0) tr("Week in review") else tr("Year in review"), onBack = { nav.popBackStack() })
            Segmented(listOf(tr("Week"), tr("Year")), mode, { mode = it; offset = 0 })
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                IconAction(HosIcons.ChevronLeft, if (mode == 0) tr("Previous week") else tr("Previous year")) { offset-- }
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (offset < 0) IconAction(HosIcons.ChevronRight, if (mode == 0) tr("Next week") else tr("Next year")) { offset++ }
                else Spacer(Modifier.width(48.dp))
            }
        }
        val r = review ?: run { item { Text(tr("Loading…"), color = c.faint, modifier = Modifier.padding(16.dp)) }; return@LazyColumn }

        item { SectionTitle(tr("Money")) }
        item {
            HosCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat(tr("Earned"), settings.money(r.money.income), c.sage)
                    Stat(tr("Spent"), settings.money(r.money.expense), c.terra)
                    Stat(tr("Kept"), settings.money(r.money.income - r.money.expense, signed = true), c.text)
                }
                if (r.prevExpense > 0) {
                    val change = ((r.money.expense - r.prevExpense) * 100 / r.prevExpense).toInt()
                    Text(
                        tr(if (change >= 0) (if (mode == 0) "Spending up {0}% on the week before" else "Spending up {0}% on the year before") else (if (mode == 0) "Spending down {0}% on the week before" else "Spending down {0}% on the year before"), kotlin.math.abs(change)),
                        fontSize = 13.sp, color = if (change > 0) c.terra else c.sage, modifier = Modifier.padding(top = 10.dp),
                    )
                }
                if (r.money.topCategories.isNotEmpty()) {
                    Text(tr("Where it went"), fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                    val max = r.money.topCategories.first().minor.coerceAtLeast(1)
                    r.money.topCategories.forEach { cat ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                            Text(cat.name, fontSize = 13.sp, color = c.text, modifier = Modifier.width(110.dp), maxLines = 1)
                            ProgressBar(cat.minor.toFloat() / max, Modifier.weight(1f), paletteColor(cat.color ?: 0))
                            Text(settings.money(cat.minor), fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
        if (mode == 1) item {
            HosCard(Modifier.padding(top = 10.dp)) {
                Text(tr("Spending by month"), fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(bottom = 8.dp))
                MonthBars(r.monthlyExpense, c.terra)
            }
        }
        if (r.budgets.isNotEmpty()) {
            item { SectionTitle(tr("Budgets")) }
            r.budgets.forEach { p -> item(key = "b${p.budget.id}") { BudgetCard(p, settings, Modifier.padding(bottom = 8.dp)) { nav.navigate(Routes.budgetDetail(p.budget.id)) } } }
        }

        item { SectionTitle(tr("Habits")) }
        item {
            HosCard {
                if (r.habits.isEmpty()) Text(tr("No habits yet."), fontSize = 13.sp, color = c.faint)
                r.habits.forEach { h ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 5.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(h.name, fontSize = 14.sp, color = c.text)
                            Text(tr(if (h.done == 1) "{0} day done · longest run {1}" else "{0} days done · longest run {1}", h.done, h.bestRun), fontSize = 12.sp, color = c.faint)
                        }
                        Text("${(h.score * 100).toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = paletteColor(h.color))
                    }
                }
            }
        }

        item { SectionTitle(tr("Tasks")) }
        item {
            HosCard {
                Text(tr("{0} tasks completed", r.tasksDone), fontSize = 15.sp, color = c.text)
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
    Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = tr("Monthly spending bar chart") }) {
        val slot = size.width / 12
        val bar = slot * 0.6f
        values.forEachIndexed { i, v ->
            val h = size.height * v / max
            drawRoundRect(color, Offset(i * slot + (slot - bar) / 2, size.height - h), Size(bar, h), CornerRadius(6f, 6f))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        tr("JFMAMJJASOND").forEach { Text("$it", fontSize = 10.sp, color = c.faint, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
    Spacer(Modifier.height(4.dp))
}
