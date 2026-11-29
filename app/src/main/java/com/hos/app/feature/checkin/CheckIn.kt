package com.hos.app.feature.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
fun DailyCheckIn(app: HosApplication, today: Long, modifier: Modifier = Modifier) {
    val c = HosTheme.colors
    val dao = app.database.habitDao()
    val saved by remember(today) { dao.observeDayNote(today) }.collectAsStateWithLifecycle(null)
    var note by remember(today) { mutableStateOf("") }
    var editing by remember(today) { mutableStateOf(false) }
    LaunchedEffect(saved?.note) { if (!editing) note = saved?.note.orEmpty() }
    fun save(n: DayNote) = app.applicationScope.launch { dao.upsertDayNote(n) }
    val mood = saved?.mood ?: 0
    HosCard(modifier) {
        Text(if (mood == 0) "How was today?" else "Today felt ${MOOD_NAMES[mood - 1].lowercase()}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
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
