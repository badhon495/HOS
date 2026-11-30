package com.hos.app.feature.habits

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.database.EntryValue
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.habits.HabitStats
import kotlinx.coroutines.flow.flowOn
import com.hos.app.core.time.Dates
import com.hos.app.feature.tasks.TaskRowContent
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosIcons
import com.hos.app.ui.IconAction
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.Segmented
import com.hos.app.ui.paletteColor
import com.hos.app.ui.tapAndHold
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun HabitDetailScreen(app: HosApplication, id: Long, nav: NavController) {
    val c = HosTheme.colors
    val today = remember { Dates.today() }
    val dao = app.database.habitDao()
    // Only this habit's entries; empty list = habit deleted.
    val all by remember(id) {
        kotlinx.coroutines.flow.combine(dao.observeHabit(id), dao.observeEntriesOf(id)) { h, e -> listOfNotNull(h?.let { HabitMath.compute(it, e, today) }) }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)
    }.collectAsStateWithLifecycle(null)
    val goals by dao.observeGoals().collectAsStateWithLifecycle(emptyList())
    val tasks by remember(id) { app.database.taskDao().observeForHabit(id) }.collectAsStateWithLifecycle(emptyList())
    val notes by remember(id) { dao.observeNotes(id) }.collectAsStateWithLifecycle(emptyList())
    val settings by app.prefs.settings.collectAsStateWithLifecycle(com.hos.app.core.datastore.AppSettings())
    var entryDay by remember { mutableStateOf<Long?>(null) }
    var range by remember { mutableIntStateOf(1) }
    // shortcut: "Not now" lasts until the screen closes; persist a dismissal if users find the card naggy.
    var graduateDismissed by remember { mutableStateOf(false) }

    val stats = all?.firstOrNull { it.habit.id == id }
    LaunchedEffect(all) { if (all != null && stats == null) nav.popBackStack() }
    if (stats == null) { Box(Modifier.fillMaxSize().background(c.bg)); return }
    val h = stats.habit
    val color = paletteColor(h.color)
    val goal = goals.firstOrNull { it.id == h.goalId }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(h.name, subtitle = listOfNotNull(goal?.title, HabitMath.frequencyLabel(h)).joinToString(" · "), onBack = { nav.popBackStack() }) {
            IconAction(HosIcons.Edit, "Edit habit") { nav.navigate(Routes.habitEdit(id = h.id)) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item {
                HosCard {
                    // FlowRow: at large font sizes stats wrap to a second line instead of crushing "total" into a letter column.
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        val monthAgo = stats.scoreAt(today - 30)
                        val delta = ((stats.scoreToday - monthAgo) * 100).toInt()
                        Big("${(stats.scoreToday * 100).toInt()}%", "strength", "${if (delta >= 0) "+$delta" else "$delta"} this month")
                        Big("${stats.currentStreak}", "current streak", null)
                        Big("${stats.bestStreak}", "best streak", null)
                        Big("${stats.completed.count { it }}", "total", null)
                    }
                    if (h.question.isNotBlank()) Text(h.question, color = c.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                }
            }

            if (HabitMath.canGraduate(stats) && !graduateDismissed) item {
                HosCard(Modifier.padding(top = 12.dp)) {
                    Text("This habit looks like part of you now", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text("Done on most days for two months. Switch to a weekly check so you rely on yourself, not the app. You can change it back in Edit.",
                        fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(top = 4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                        PillButton("Check weekly", { app.applicationScope.launch { app.habits.saveHabit(HabitMath.graduated(h, today)) } })
                        PillButton("Not now", { graduateDismissed = true }, style = PillStyle.OUTLINE)
                    }
                }
            }

            item { SectionTitle("Strength") }
            item {
                HosCard {
                    Segmented(listOf("1M", "3M", "1Y"), range, { range = it })
                    Spacer(Modifier.height(12.dp))
                    val days = when (range) { 0 -> 30; 1 -> 90; else -> 365 }
                    ScoreChart(stats, today, days, color)
                }
            }

            item { SectionTitle("History") }
            item {
                HosCard {
                    Heatmap(stats, today, settings.firstDayOfWeek, onTap = { d -> if (h.kind == com.hos.app.core.database.HabitKind.YES_NO) app.applicationScope.launch { app.habits.toggle(h.id, d) } else entryDay = d },
                        onLong = { entryDay = it })
                    Text("Tap to toggle · long-press for notes and skip", fontSize = 11.sp, color = c.faint, modifier = Modifier.padding(top = 8.dp))
                }
            }
            item {
                val pattern by androidx.compose.runtime.produceState<com.hos.app.core.habits.HabitPattern?>(null, stats) {
                    value = com.hos.app.core.habits.HabitInsights.pattern(stats::completedAt, stats.from, today, dao.entries(h.id))
                }
                val p = pattern ?: return@item
                if (p.weekdayRates.all { it == null } && p.usualMinute == null) return@item
                val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                HosCard(Modifier.padding(top = 12.dp)) {
                    Text("Patterns", fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = c.text)
                    if (p.weekdayRates.any { it != null }) {
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                            p.weekdayRates.forEachIndexed { i, r ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                    Box(Modifier.width(18.dp).height(60.dp), contentAlignment = Alignment.BottomCenter) {
                                        Box(Modifier.fillMaxWidth().height((60 * (r ?: 0.0)).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(4.dp))
                                            .background(if (i == p.best) color else if (i == p.worst) c.terra else color.copy(alpha = 0.45f)))
                                    }
                                    Text(names[i], fontSize = 10.sp, color = c.faint)
                                }
                            }
                        }
                        if (p.best != null && p.worst != null && p.best != p.worst) Text(
                            "Strongest on ${names[p.best!!]}s (${((p.weekdayRates[p.best!!] ?: 0.0) * 100).toInt()}%), most often missed on ${names[p.worst!!]}s (${((p.weekdayRates[p.worst!!] ?: 0.0) * 100).toInt()}%).",
                            fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    p.usualMinute?.let { Text("Usually done around ${Dates.time(it)}.", fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
            item {
                val notes by remember { app.database.habitDao().observeMoods() }.collectAsStateWithLifecycle(emptyList())
                com.hos.app.feature.checkin.moodPattern(stats, notes)?.takeIf { settings.on(com.hos.app.core.datastore.Feature.CHECKIN) }?.let { (on, off) ->
                    HosCard(Modifier.padding(top = 12.dp)) {
                        Text("Mood", fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = c.text)
                        Text(
                            "Days you did it: %.1f / 5 · other days: %.1f / 5".format(on, off),
                            fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(top = 4.dp),
                        )
                        val diff = on - off
                        if (kotlin.math.abs(diff) >= 0.3) Text(
                            if (diff > 0) "You tend to feel better on days you do this." else "Your mood is usually lower on days you do this.",
                            fontSize = 12.sp, color = if (diff > 0) c.sage else c.faint, modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            item { SectionTitle("By weekday") }
            item { HosCard { WeekdayBars(stats, today, color) } }

            if (stats.streaks.isNotEmpty()) {
                item { SectionTitle("Best streaks") }
                item {
                    HosCard {
                        val best = stats.streaks.sortedByDescending { it.last - it.first }.take(5)
                        val max = (best.first().last - best.first().first + 1).toFloat()
                        best.forEach { s ->
                            val len = (s.last - s.first + 1).toInt()
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(Dates.shortDate(s.first), fontSize = 11.sp, color = c.faint, modifier = Modifier.width(78.dp))
                                Box(Modifier.weight(1f)) {
                                    Box(
                                        Modifier.fillMaxWidth(len / max).height(18.dp).clip(RoundedCornerShape(9.dp)).background(color.copy(alpha = 0.8f)),
                                        contentAlignment = Alignment.Center,
                                    ) { Text("$len", fontSize = 11.sp, color = c.onSage, fontWeight = FontWeight.SemiBold) }
                                }
                                Text(Dates.shortDate(s.last), fontSize = 11.sp, color = c.faint, modifier = Modifier.padding(start = 6.dp).width(78.dp))
                            }
                        }
                    }
                }
            }

            if (notes.isNotEmpty()) {
                item { SectionTitle("Notes") }
                item {
                    HosCard {
                        notes.forEachIndexed { i, e ->
                            Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit note") { entryDay = e.epochDay }.padding(vertical = 8.dp)) {
                                Text(Dates.relativeDay(e.epochDay), fontSize = 12.sp, color = c.faint)
                                Text(e.notes, fontSize = 14.sp, color = c.text)
                            }
                            if (i < notes.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                        }
                    }
                }
            }

            item { SectionTitle("Tasks for this habit") }
            if (tasks.isEmpty()) {
                item { Text("Break this habit into concrete tasks, e.g. \"Buy running shoes\".", fontSize = 13.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp)) }
            }
            tasks.forEach { row ->
                item(key = "t${row.task.id}") {
                    Box(Modifier.padding(vertical = 3.dp)) {
                        TaskRowContent(row, today, onToggle = {
                            app.applicationScope.launch { if (row.task.completedAt == null) app.tasks.complete(row.task) else app.tasks.uncomplete(row.task) }
                        }, onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) })
                    }
                }
            }
            item { PillButton("Add task", { nav.navigate(Routes.taskEdit(habitId = h.id)) }, Modifier.padding(top = 10.dp), PillStyle.TONAL, HosIcons.Plus) }
        }
    }

    entryDay?.let { d ->
        EntryDialog(stats, d, settings.skipEnabled, onSave = { v, n -> app.applicationScope.launch { app.habits.setEntry(h.id, d, v, n) } }, onDismiss = { entryDay = null })
    }
}

@Composable
private fun Big(value: String, label: String, sub: String?) {
    val c = HosTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 4.dp)) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        Text(label, fontSize = 11.sp, color = c.dim)
        if (sub != null) Text(sub, fontSize = 10.sp, color = c.faint)
    }
}

@Composable
private fun ScoreChart(stats: HabitStats, today: Long, days: Int, color: androidx.compose.ui.graphics.Color) {
    val c = HosTheme.colors
    val values = remember(stats, days) { (days - 1 downTo 0).map { stats.scoreAt(today - it).toFloat() } }
    Canvas(
        Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = "Strength over the last $days days, now ${(stats.scoreToday * 100).toInt()}%" },
    ) {
        val w = size.width; val hgt = size.height
        listOf(0f, 0.5f, 1f).forEach { y -> drawLine(c.line, Offset(0f, hgt * (1 - y)), Offset(w, hgt * (1 - y)), 1f) }
        if (values.size < 2) return@Canvas
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = w * i / (values.size - 1); val y = hgt * (1 - v)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val fill = Path().apply { addPath(path); lineTo(w, hgt); lineTo(0f, hgt); close() }
        drawPath(fill, color.copy(alpha = 0.12f))
    }
}

/** 18 weeks of history, columns = weeks, rows = weekdays starting at [firstDay] (java DayOfWeek value). */
@Composable
private fun Heatmap(stats: HabitStats, today: Long, firstDay: Int, onTap: (Long) -> Unit, onLong: (Long) -> Unit) {
    val c = HosTheme.colors
    val color = paletteColor(stats.habit.color)
    val weeks = 18
    val todayDow = Dates.date(today).dayOfWeek.value
    val rowOfToday = (todayDow - firstDay).mod(7)
    val lastColumnStart = today - rowOfToday
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth()) {
        for (w in weeks - 1 downTo 0) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.weight(1f)) {
                // Month label over the week that holds the 1st (and the first column), so the grid has a time axis.
                val colStart = lastColumnStart - w * 7
                val monthStart = (0 until 7).map { colStart + it }.firstOrNull { Dates.date(it).dayOfMonth == 1 }
                val label = when { monthStart != null -> monthStart; w == weeks - 1 -> colStart; else -> null }
                Text(
                    label?.let { Dates.date(it).month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) } ?: "",
                    fontSize = 9.sp, color = c.faint, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Visible,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                for (r in 0 until 7) {
                    val day = lastColumnStart - w * 7 + r
                    val v = stats.computedAt(day)
                    val done = stats.completedAt(day)
                    val bg = when {
                        day > today -> androidx.compose.ui.graphics.Color.Transparent
                        v == EntryValue.SKIP -> color.copy(alpha = 0.35f)
                        v == EntryValue.YES_AUTO -> color.copy(alpha = 0.3f)
                        done -> color
                        else -> c.track
                    }
                    val state = when { v == EntryValue.SKIP -> "skipped"; v == EntryValue.YES_AUTO -> "done automatically"; done -> "done"; else -> "not done" }
                    Box(
                        Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(3.dp)).background(bg)
                            .let { if (day == today) it.border(1.5.dp, c.text, RoundedCornerShape(3.dp)) else it }
                            .let { if (day <= today) it.tapAndHold({ onTap(day) }, { onLong(day) }, Dates.shortDate(day)).semantics { contentDescription = "${if (day == today) "Today" else Dates.shortDate(day)}: $state" } else it.clearAndSetSemantics {} },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekdayBars(stats: HabitStats, today: Long, color: androidx.compose.ui.graphics.Color) {
    val c = HosTheme.colors
    val counts = remember(stats) {
        IntArray(7).also { arr ->
            var d = maxOf(stats.from, today - 364)
            while (d <= today) { if (stats.computedAt(d) == EntryValue.YES_MANUAL || (stats.habit.kind == 1 && stats.completedAt(d))) arr[Dates.date(d).dayOfWeek.value - 1]++; d++ }
        }
    }
    val max = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth().height(110.dp)) {
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { i, n ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${counts[i]}", fontSize = 10.sp, color = c.faint)
                Box(Modifier.width(18.dp).height((70f * counts[i] / max).dp.coerceAtLeast(3.dp)).clip(RoundedCornerShape(6.dp)).background(color))
                Text(n, fontSize = 11.sp, color = c.dim, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
