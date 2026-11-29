package com.hos.app.feature.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxWidth().background(c.bg),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
    ) {
        item {
            com.hos.app.ui.ScreenHeader("Mood", subtitle = if (rated.isEmpty()) "No check-ins yet" else "${rated.size} days · average %.1f / 5".format(rated.map { it.mood }.average()), onBack = onBack)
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
    else -> androidx.compose.ui.graphics.Color(0xFF8DB86B)
}
