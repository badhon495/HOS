package com.hos.app

import com.hos.app.core.database.Challenge
import com.hos.app.core.database.ChallengeKind
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.Quit
import com.hos.app.core.habits.ChallengeMath
import com.hos.app.core.habits.EstimateMath
import com.hos.app.core.habits.HabitInsights
import com.hos.app.core.habits.Quadrant
import com.hos.app.core.habits.QuitMath
import com.hos.app.core.time.Dates
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitTaskFeaturesTest {
    private val h = 3_600_000L
    private val d = 24 * h

    @Test fun quitTracker() {
        val start = 1_000_000_000_000L
        val q = Quit(name = "Smoking", startMillis = start, costPerDayMinor = 20_000)
        val now = start + 12 * d + 4 * h
        assertEquals(12L, QuitMath.cleanDays(q, now))
        assertEquals(240_000L, QuitMath.saved(q, now))
        assertEquals("12 days 4 h", QuitMath.duration(QuitMath.cleanMillis(q, now)))
        assertEquals("3 h 20 min", QuitMath.duration(3 * h + 20 * 60_000))
        assertEquals("1 day", QuitMath.duration(d))
        val slipped = QuitMath.relapse(q, now)
        assertEquals(now, slipped.startMillis)
        assertEquals(12 * d + 4 * h, slipped.bestMillis)
        assertEquals(1, slipped.relapses)
        // A shorter later run doesn't replace the best.
        assertEquals(12 * d + 4 * h, QuitMath.relapse(slipped, now + 2 * d).bestMillis)
        assertEquals(0L, QuitMath.cleanMillis(q, start - 5)) // clock set back: never negative
    }

    @Test fun challenges() {
        val today = 1_000L
        val days = Challenge(title = "30 days walking", habitId = 1, kind = ChallengeKind.DAYS, target = 3.0, startDay = 995, endDay = 1_004)
        val p = ChallengeMath.progress(days, today, { it in setOf(995L, 997L, 999L, 1_002L) }, emptyList())
        assertEquals(3.0, p.done, 0.0) // 1002 is in the future: not counted yet
        assertTrue(p.finished)
        assertEquals(5L, p.daysLeft)
        val total = Challenge(title = "1000 pages", habitId = 2, kind = ChallengeKind.TOTAL, target = 100.0, startDay = 990, endDay = 999)
        val e = listOf(HabitEntry(2, 989, 50_000), HabitEntry(2, 990, 30_000), HabitEntry(2, 995, 25_500), HabitEntry(2, 996, EntryValue.UNKNOWN))
        val t = ChallengeMath.progress(total, today, { false }, e)
        assertEquals(55.5, t.done, 1e-9) // day 989 is before the start
        assertFalse(t.finished)
        assertTrue(t.ended)
        assertEquals(0.555f, t.fraction, 1e-6f)
    }

    @Test fun habitPattern() {
        // Mondays always done, Thursdays never, other days half the time; check-ins around 7:00–7:30.
        val today = LocalDate.of(2026, 11, 30).toEpochDay() // Monday
        val from = today - 84
        val done = { day: Long ->
            when (LocalDate.ofEpochDay(day).dayOfWeek.value) { 1 -> true; 4 -> false; else -> day % 2 == 0L }
        }
        val entries = (today - 10 until today).map { HabitEntry(1, it, EntryValue.YES_MANUAL, at = Dates.millis(it, 7 * 60 + (it % 3).toInt() * 15)) }
        val p = HabitInsights.pattern(done, from, today, entries)
        assertEquals(0, p.best)
        assertEquals(3, p.worst)
        assertEquals(7 * 60 + 15, p.usualMinute)
        // A brand-new habit has too little history for weekday rates.
        assertTrue(HabitInsights.pattern(done, today - 5, today, emptyList()).weekdayRates.all { it == null })
        assertNull(HabitInsights.pattern(done, today - 5, today, emptyList()).usualMinute)
    }

    @Test fun estimates() {
        assertNull(EstimateMath.ratio(listOf(30 to 40, 20 to 30)))
        assertEquals(1.5, EstimateMath.ratio(listOf(20 to 30, 30 to 45, 10 to 15, 60 to 60, 40 to 80))!!, 1e-9)
        assertEquals("You usually take about 50% longer than you estimate", EstimateMath.describe(1.5))
        assertEquals("You usually finish about 20% faster than you estimate", EstimateMath.describe(0.8))
        assertNull(EstimateMath.describe(1.05))
    }

    @Test fun eisenhower() {
        val today = 100L
        assertEquals(Quadrant.DO, Quadrant.of(1, 99, today))
        assertEquals(Quadrant.DO, Quadrant.of(2, 101, today))
        assertEquals(Quadrant.SCHEDULE, Quadrant.of(1, 110, today))
        assertEquals(Quadrant.SCHEDULE, Quadrant.of(2, null, today))
        assertEquals(Quadrant.DELEGATE, Quadrant.of(3, 100, today))
        assertEquals(Quadrant.DROP, Quadrant.of(4, null, today))
    }
}
