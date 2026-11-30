package com.hos.app

import com.hos.app.core.database.Budget
import com.hos.app.core.database.BudgetType
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.PeriodUnit
import com.hos.app.core.database.Task
import com.hos.app.core.database.TaskRepository
import com.hos.app.core.database.Txn
import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Expression
import com.hos.app.core.money.Money
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.hos.app.feature.money.defaultDay
import com.hos.app.core.money.MoneyPeriod
import com.hos.app.core.money.Insight
import com.hos.app.core.money.Insights
import com.hos.app.core.backup.BackupCrypto
import org.junit.Assert.assertThrows

class CoreLogicTest {

    // ---- Money / keypad ----
    @Test fun expressionPrecedence() {
        assertEquals(17.0, Expression.evaluate("2+3×5")!!, 1e-9)
        assertEquals(12.5, Expression.evaluate("10+2.5")!!, 1e-9)
        assertEquals(4.0, Expression.evaluate("10−12÷2")!!, 1e-9)
        assertNull(Expression.evaluate("5+"))
        assertNull(Expression.evaluate("5÷0"))
        assertNull(Expression.evaluate(""))
    }

    @Test fun savingsPerMonth() {
        val today = LocalDate.of(2026, 1, 15).toEpochDay()
        // 3 months to go (Jan, Feb, Mar) → ceil(1000 / 3)
        assertEquals(334L, BudgetMath.savingsPerMonth(1000, 0, today, LocalDate.of(2026, 3, 20).toEpochDay()))
        // Deadline this month: everything now
        assertEquals(400L, BudgetMath.savingsPerMonth(1000, 600, today, LocalDate.of(2026, 1, 31).toEpochDay()))
        assertNull(BudgetMath.savingsPerMonth(1000, 1000, today, today + 30))
        assertNull(BudgetMath.savingsPerMonth(1000, 0, today, today - 1))
    }

    @Test fun reviewSummary() {
        fun row(type: Int, amount: Long, cat: Long?, name: String?, rate: Double = 1.0) =
            TxnRow(Txn(type = type, amountMinor = amount, walletId = 1, categoryId = cat, epochMillis = 0), name, null, null, "w", rate, null)
        val s = com.hos.app.core.money.ReviewMath.summarize(listOf(
            row(TxnType.EXPENSE, 100, 1, "Food"), row(TxnType.EXPENSE, 300, 2, "Rent"), row(TxnType.EXPENSE, 50, 1, "Food", rate = 2.0),
            row(TxnType.INCOME, 1000, null, null), row(TxnType.TRANSFER, 999, null, null),
        ))
        assertEquals(1000L, s.income)
        assertEquals(500L, s.expense)
        assertEquals(listOf("Rent" to 300L, "Food" to 200L), s.topCategories.map { it.name to it.minor })
        assertEquals(3, com.hos.app.core.money.ReviewMath.longestRun({ it in 2L..4L || it == 7L }, 0, 10))
    }

    @Test fun moneyFormat() {
        assertEquals("৳1,250", Money.format(125_000))
        assertEquals("৳12.50", Money.format(1250))
        assertEquals("−৳3", Money.format(-300))
        assertEquals("+৳3", Money.format(300, signed = true))
        assertEquals("1,000 ৳", Money.format(100_000, symbolAfter = true))
        assertEquals(1999L, Money.toMinor(19.99))
        assertEquals("12.5", Money.toInput(1250))
    }

    // ---- Budget cycles ----
    @Test fun monthlyCycleClampsMonthEndWithoutDrift() {
        val jan31 = LocalDate.of(2026, 1, 31).toEpochDay()
        val b = Budget(name = "b", targetMinor = 100, startEpochDay = jan31, unit = PeriodUnit.MONTH)
        val feb = BudgetMath.cycle(b, LocalDate.of(2026, 2, 15).toEpochDay())!!
        assertEquals(LocalDate.of(2026, 1, 31).toEpochDay(), feb.startDay)
        assertEquals(LocalDate.of(2026, 2, 28).toEpochDay(), feb.endDayExclusive)
        val mar = BudgetMath.cycle(b, LocalDate.of(2026, 3, 30).toEpochDay())!!
        assertEquals(LocalDate.of(2026, 2, 28).toEpochDay(), mar.startDay)
        assertEquals(LocalDate.of(2026, 3, 31).toEpochDay(), mar.endDayExclusive) // back to 31, no drift
        assertNull(BudgetMath.cycle(b, jan31 - 1))
        val prev = BudgetMath.cycle(b, LocalDate.of(2026, 3, 30).toEpochDay(), -1)!!
        assertEquals(jan31, prev.startDay)
    }

    private fun row(type: Int, amount: Long, wallet: Long = 1, to: Long? = null, cat: Long? = null, tags: String = "") =
        TxnRow(Txn(type = type, amountMinor = amount, walletId = wallet, toWalletId = to, categoryId = cat, tags = tags, epochMillis = 0), null, null, null, "w", 1.0, null)

    @Test fun budgetMatching() {
        val food = Budget(name = "food", targetMinor = 1000, startEpochDay = 0, categoryIds = "5")
        assertEquals(300, BudgetMath.total(food, listOf(row(TxnType.EXPENSE, 300, cat = 5), row(TxnType.EXPENSE, 200, cat = 6), row(TxnType.INCOME, 999, cat = 5))))
        val tagged = Budget(name = "t", targetMinor = 1, startEpochDay = 0, tags = "trip")
        assertEquals(50, BudgetMath.total(tagged, listOf(row(TxnType.EXPENSE, 50, tags = "food,trip"), row(TxnType.EXPENSE, 70, tags = "food"))))
        val saving = Budget(name = "s", type = BudgetType.SAVING, targetMinor = 1, startEpochDay = 0, walletIds = "2")
        // income into wallet 2 adds, transfer 1->2 adds, transfer 2->1 subtracts, expense from 2 subtracts, wallet 1 ignored
        val rows = listOf(
            row(TxnType.INCOME, 100, wallet = 2), row(TxnType.TRANSFER, 40, wallet = 1, to = 2),
            row(TxnType.TRANSFER, 10, wallet = 2, to = 1), row(TxnType.EXPENSE, 5, wallet = 2), row(TxnType.INCOME, 1000, wallet = 1),
        )
        assertEquals(125, BudgetMath.total(saving, rows))
    }

    @Test fun safePerDay() {
        val c = com.hos.app.core.money.Cycle(0, 10)
        assertEquals(100, BudgetMath.safePerDay(1000, 500, c, 5)) // 500 left over 5 days
        assertEquals(0, BudgetMath.safePerDay(1000, 1500, c, 5))
    }

    // ---- Habits (Loop port) ----
    private val today = 20_000L
    private fun yes(vararg daysAgo: Int) = daysAgo.map { HabitEntry(1, today - it, EntryValue.YES_MANUAL) }

    @Test fun scoreFormulaMatchesLoop() {
        // Golden values from uhabits-core ScoreTest.
        assertEquals(0.051922, HabitMath.step(1.0, 0.0, 1.0), 1e-6)
        assertEquals(0.525961, HabitMath.step(1.0, 0.5, 1.0), 1e-6)
        assertEquals(0.515157, HabitMath.step(1.0 / 3, 0.5, 1.0), 1e-6)
        assertEquals(0.727263, HabitMath.step(1.0 / 3, 0.75, 0.0), 1e-6)
    }

    @Test fun dailyHabitStreaksAndScore() {
        val h = Habit(id = 1, goalId = 1, name = "x")
        val s = HabitMath.compute(h, yes(0, 1, 2, 4, 5), today)
        assertTrue(s.doneToday)
        assertEquals(3, s.currentStreak)
        assertEquals(3, s.bestStreak)
        assertTrue(s.scoreToday > 0 && s.scoreToday < 1)
        // Today not yet done: streak ending yesterday stays alive.
        val y = HabitMath.compute(h, yes(1, 2), today)
        assertEquals(2, y.currentStreak)
        assertFalse(y.doneToday)
        assertTrue(y.dueToday)
    }

    @Test fun specificDaysSkipUnscheduledDays() {
        // today = epoch day 20000, a Friday. Mon/Wed/Fri = bits 0, 2, 4.
        val h = Habit(id = 1, goalId = 1, name = "run", scheduleDays = 0b10101)
        assertTrue(HabitMath.isScheduled(h, today))
        assertFalse(HabitMath.isScheduled(h, today - 1))
        val s = HabitMath.compute(h, yes(0, 2, 4), today)
        assertEquals(5, s.currentStreak) // Thu and Tue are off days, not breaks
        val sat = HabitMath.compute(h, yes(0, 2, 4), today + 1)
        assertFalse(sat.dueToday)
        assertEquals(6, sat.currentStreak)
        assertEquals("Mon, Wed, Fri", HabitMath.frequencyLabel(h))
    }

    @Test fun graduateAfter60DaysAt85Percent() {
        val h = Habit(id = 1, goalId = 1, name = "read")
        val most = (1..60).filter { it % 7 != 0 }.toIntArray() // 52 of the last 60
        val s = HabitMath.compute(h, yes(*most), today)
        assertTrue(HabitMath.canGraduate(s))
        assertFalse(HabitMath.canGraduate(HabitMath.compute(h, yes(*(1..60).filter { it % 5 != 0 }.toIntArray()), today))) // 48
        assertFalse(HabitMath.canGraduate(HabitMath.compute(h, yes(*(1..50).toList().toIntArray()), today))) // too new
        val g = HabitMath.graduated(h, today)
        assertEquals(7, g.freqDen)
        assertEquals(1 shl 4, g.reminderDays) // today is a Friday
    }

    @Test fun quitMilestonesYearTotalAndUrges() {
        val day = 86_400_000L
        val now = com.hos.app.core.time.Dates.millis(LocalDate.of(2026, 3, 1).toEpochDay(), 12 * 60)
        val q = com.hos.app.core.database.Quit(id = 1, name = "Smoking", startMillis = now - 7 * day - 1000)
        assertEquals(7, com.hos.app.core.habits.QuitMath.reachedMilestone(q, now))
        assertEquals(q.startMillis + 14 * day, com.hos.app.core.habits.QuitMath.nextMilestoneAt(q, now))
        assertEquals("1 week", com.hos.app.core.habits.QuitMath.milestoneLabel(7))
        assertEquals(0.5f to 14, com.hos.app.core.habits.QuitMath.milestoneProgress(q.copy(startMillis = now - 21 * day / 2), now))
        assertNull(com.hos.app.core.habits.QuitMath.milestoneProgress(q.copy(startMillis = now - 400 * day), now))
        assertNull(com.hos.app.core.habits.QuitMath.reachedMilestone(q, now + 2 * day)) // stale, between milestones
        // Tracking since 1 Feb, one slip on 20 Feb: 28 days in Feb, minus the slip day.
        val began = com.hos.app.core.time.Dates.millis(LocalDate.of(2026, 2, 1).toEpochDay(), 8 * 60)
        val slipAt = com.hos.app.core.time.Dates.millis(LocalDate.of(2026, 2, 20).toEpochDay(), 22 * 60)
        val slips = listOf(com.hos.app.core.database.QuitEvent(quitId = 1, atMillis = slipAt, kind = com.hos.app.core.database.QuitEventKind.SLIP, prevStartMillis = began))
        assertEquals(27, com.hos.app.core.habits.QuitMath.cleanDaysThisYear(q.copy(startMillis = slipAt), slips, now))
        val urges = (0 until 5).map { com.hos.app.core.database.QuitEvent(quitId = 1, atMillis = now - (20 - it) * day + 11 * 3_600_000L, intensity = 3, feeling = "Bored") }
        assertTrue(com.hos.app.core.habits.QuitMath.urgeSummary(urges, now)!!.contains("when bored"))
        assertNull(com.hos.app.core.habits.QuitMath.urgeSummary(urges.take(4), now))
        // Slip resets moved savings for the new run.
        assertEquals(0, com.hos.app.core.habits.QuitMath.relapse(q.copy(movedMinor = 500), now).movedMinor)
    }

    @Test fun timesPerDayCounter() {
        val h = Habit(id = 1, goalId = 1, name = "water", kind = HabitKind.NUMERICAL, targetValue = 3.0, unit = HabitMath.COUNTER_UNIT)
        assertTrue(HabitMath.isCounter(h))
        assertFalse(HabitMath.compute(h, listOf(HabitEntry(1, today, 2000)), today).doneToday)
        assertTrue(HabitMath.compute(h, listOf(HabitEntry(1, today, 3000)), today).doneToday)
        assertEquals("3 times a day", HabitMath.frequencyLabel(h))
    }

    @Test fun weeklyHabitFillsYesAuto() {
        val h = Habit(id = 1, goalId = 1, name = "gym", freqNum = 3, freqDen = 7)
        val s = HabitMath.compute(h, yes(2, 1, 0), today)
        // 3 of 3 done: window covers the following days as YES_AUTO.
        assertEquals(EntryValue.YES_AUTO, s.computedAt(today + 1))
        assertTrue(s.completedAt(today + 1))
        val partial = HabitMath.compute(h, yes(1), today)
        assertEquals(EntryValue.UNKNOWN, partial.computedAt(today))
        assertTrue(partial.dueToday)
    }

    @Test fun skipDoesNotBreakStreak() {
        val h = Habit(id = 1, goalId = 1, name = "x")
        val entries = yes(0, 2) + HabitEntry(1, today - 1, EntryValue.SKIP)
        assertEquals(3, HabitMath.compute(h, entries, today).currentStreak)
    }

    @Test fun numericalAtLeast() {
        val h = Habit(id = 1, goalId = 1, name = "read", kind = HabitKind.NUMERICAL, targetValue = 10.0)
        val s = HabitMath.compute(h, listOf(HabitEntry(1, today, 12_000), HabitEntry(1, today - 1, 5_000)), today)
        assertTrue(s.completedAt(today))
        assertFalse(s.completedAt(today - 1))
        assertTrue(s.doneToday)
    }

    // ---- Tasks ----
    @Test fun quickAddParsing() {
        val q = TaskRepository.parseQuickAdd("Pay rent tomorrow !1 #home", 100)
        assertEquals("Pay rent", q.title)
        assertEquals(1, q.priority)
        assertEquals(101L, q.dueEpochDay)
        assertEquals("home", q.tags)
        assertEquals(4, TaskRepository.parseQuickAdd("Just text", 100).priority)
    }

    @Test fun quickAddDatesTimesRepeats() {
        val sat = LocalDate.of(2026, 11, 28).toEpochDay() // a Saturday
        fun p(s: String) = TaskRepository.parseQuickAdd(s, sat)
        p("Call mum fri 6pm").let { assertEquals("Call mum", it.title); assertEquals(sat + 6, it.dueEpochDay); assertEquals(18 * 60, it.dueMinute) }
        assertEquals(sat + 2, p("Gym monday").dueEpochDay)
        assertEquals(sat + 7, p("Gym next saturday").dueEpochDay)
        assertEquals(sat, p("Gym saturday").dueEpochDay)
        assertEquals(sat + 3, p("Pay in 3 days").dueEpochDay)
        assertEquals(LocalDate.of(2026, 12, 28).toEpochDay(), p("Rent next month").dueEpochDay)
        assertEquals(LocalDate.of(2026, 12, 25).toEpochDay(), p("Gift 25/12").dueEpochDay)
        assertEquals(LocalDate.of(2027, 1, 5).toEpochDay(), p("Visa jan 5").dueEpochDay) // past this year → next year
        assertEquals(LocalDate.of(2026, 12, 3).toEpochDay(), p("Party 3 dec").dueEpochDay)
        p("Standup at 9:30am daily").let { assertEquals("Standup", it.title); assertEquals(9 * 60 + 30, it.dueMinute); assertEquals(PeriodUnit.DAY, it.repeatUnit); assertEquals(sat, it.dueEpochDay) }
        p("Water plants every 3 days").let { assertEquals(PeriodUnit.DAY, it.repeatUnit); assertEquals(3, it.repeatEvery) }
        p("Review every friday 15:00").let { assertEquals(PeriodUnit.WEEK, it.repeatUnit); assertEquals(sat + 6, it.dueEpochDay); assertEquals(15 * 60, it.dueMinute) }
        assertEquals(12 * 60, p("Lunch 12pm").dueMinute)
        assertEquals(0, p("Sleep 12am").dueMinute)
        // Words that only look like dates stay in the title.
        p("Buy 2 apples in the sun").let { assertEquals("Buy 2 apples in the sun", it.title); assertNull(it.dueEpochDay) }
        p("Read every page").let { assertEquals("Read every page", it.title); assertNull(it.repeatUnit) }
        // Start dates.
        p("Tax return start friday").let { assertEquals("Tax return", it.title); assertEquals(sat + 6, it.startEpochDay); assertNull(it.dueEpochDay) }
        p("Report starts on 3 dec due 10/12").let { assertEquals(LocalDate.of(2026, 12, 3).toEpochDay(), it.startEpochDay); assertEquals(LocalDate.of(2026, 12, 10).toEpochDay(), it.dueEpochDay) }
        p("Essay starting from next week monday").let { assertEquals(sat + 7, it.startEpochDay); assertEquals(sat + 7, it.dueEpochDay) } // monday is before the start, so due moves up
        p("Packing start tomorrow today").let { assertEquals(sat + 1, it.startEpochDay); assertEquals(sat + 1, it.dueEpochDay) } // due moves up to start
        p("Call start friday 9am").let { assertEquals(sat + 6, it.dueEpochDay); assertEquals(9 * 60, it.dueMinute) } // time with no due → start day
        p("Start gym").let { assertEquals("Start gym", it.title); assertNull(it.startEpochDay) }
        p("Start the car monday").let { assertEquals("Start the car", it.title); assertNull(it.startEpochDay); assertEquals(sat + 2, it.dueEpochDay) }
    }

    @Test fun recurringTaskNextOccurrence() {
        val t = Task(id = 7, title = "t", dueEpochDay = 100, repeatUnit = PeriodUnit.WEEK, remindAtMillis = 1_000L)
        val n = TaskRepository.nextOccurrence(t, today = 103)!!
        assertEquals(0L, n.id)
        assertEquals(107L, n.dueEpochDay)
        assertEquals(1_000L + 7 * 86_400_000L, n.remindAtMillis)
        val fromDone = TaskRepository.nextOccurrence(t.copy(repeatFromCompletion = true), today = 103)!!
        assertEquals(110L, fromDone.dueEpochDay)
        assertNull(TaskRepository.nextOccurrence(t.copy(repeatUnit = null), 103))
        // Start date keeps its gap to the due date.
        assertEquals(105L, TaskRepository.nextOccurrence(t.copy(startEpochDay = 98), 103)!!.startEpochDay)
        assertNull(n.startEpochDay)
    }

    @Test
    fun budgetMonthOpensOnTodayLastOrFirstDay() {
        val today = LocalDate.of(2026, 11, 29).toEpochDay()
        fun open(m: LocalDate) = defaultDay(MoneyPeriod.start(m, 1), MoneyPeriod.end(m, 1), today)
        assertEquals(today, open(LocalDate.of(2026, 11, 1)))
        assertEquals(LocalDate.of(2026, 10, 31).toEpochDay(), open(LocalDate.of(2026, 10, 1)))
        assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), open(LocalDate.of(2026, 12, 1)))
    }

    // ---- Payday months ----
    @Test fun paydayPeriods() {
        val nov = LocalDate.of(2026, 11, 1)
        assertEquals(LocalDate.of(2026, 11, 25).toEpochDay(), MoneyPeriod.start(nov, 25))
        assertEquals(LocalDate.of(2026, 12, 25).toEpochDay(), MoneyPeriod.end(nov, 25))
        // 24 Nov belongs to the period that started 25 Oct; 25 Nov starts November's.
        assertEquals(LocalDate.of(2026, 10, 1), MoneyPeriod.monthOf(LocalDate.of(2026, 11, 24).toEpochDay(), 25))
        assertEquals(nov, MoneyPeriod.monthOf(LocalDate.of(2026, 11, 25).toEpochDay(), 25))
        // Start day past February's end clamps to its last day.
        assertEquals(LocalDate.of(2026, 2, 28).toEpochDay(), MoneyPeriod.start(LocalDate.of(2026, 2, 1), 30))
        assertEquals(nov, MoneyPeriod.monthOf(LocalDate.of(2026, 11, 3).toEpochDay(), 1))
    }

    // ---- Rollover ----
    @Test fun rolloverCarriesLastCycle() {
        val start = LocalDate.of(2026, 10, 1).toEpochDay()
        val b = Budget(name = "food", targetMinor = 1000, startEpochDay = start, rollover = true)
        val nov = BudgetMath.cycle(b, LocalDate.of(2026, 11, 10).toEpochDay())!!
        fun spend(day: LocalDate, amount: Long) = TxnRow(
            Txn(type = TxnType.EXPENSE, amountMinor = amount, walletId = 1, epochMillis = com.hos.app.core.time.Dates.startOfDay(day.toEpochDay())),
            null, null, null, "w", 1.0, null,
        )
        assertEquals(start, BudgetMath.loadFrom(b, nov))
        val rows = listOf(spend(LocalDate.of(2026, 10, 5), 700), spend(LocalDate.of(2026, 11, 2), 200))
        assertEquals(1300L, BudgetMath.limit(b, nov, rows)) // 300 left in October
        assertEquals(200L, BudgetMath.cycleTotal(b, nov, rows))
        val over = listOf(spend(LocalDate.of(2026, 10, 5), 1600))
        assertEquals(400L, BudgetMath.limit(b, nov, over)) // overspent by 600
        assertEquals(1000L, BudgetMath.limit(b.copy(rollover = false), nov, rows))
        val first = BudgetMath.cycle(b, start)!!
        assertEquals(1000L, BudgetMath.limit(b, first, rows)) // no earlier cycle
    }

    // ---- Insights ----
    @Test fun spendingInsights() {
        fun e(amount: Long, cat: String, title: String = "") =
            TxnRow(Txn(type = TxnType.EXPENSE, amountMinor = amount, walletId = 1, title = title, epochMillis = 0), cat, null, null, "w", 1.0, null)
        val now = listOf(e(3500, "Food"), e(1000, "Bus"), e(500, "Food", "Cake"))
        val before = listOf(e(2000, "Food"), e(1000, "Bus"))
        val out = Insights.compute(now, before, todaySpent = 600, usualDaily = 200)
        assertEquals(Insight.TodayHigh(600, 200), out[0])
        assertEquals(Insight.TotalChange(66, 5000, 3000), out[1])
        assertEquals(Insight.CategoryChange("Food", 100, 4000, 2000), out[2])
        assertTrue(out.none { it is Insight.CategoryChange && it.category == "Bus" }) // unchanged
        assertTrue(Insights.compute(emptyList(), emptyList(), 0, 0).isEmpty())
    }

    // ---- Encrypted backup ----
    @Test fun backupEncryptionRoundTrip() {
        val plain = "{\"app\":\"HOS\"}".toByteArray()
        val enc = BackupCrypto.encrypt(plain, "s3cret".toCharArray())
        assertTrue(BackupCrypto.isEncrypted(enc))
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertFalse(String(enc).contains("HOS\""))
        assertTrue(plain.contentEquals(BackupCrypto.decrypt(enc, "s3cret".toCharArray())))
        assertThrows(BackupCrypto.WrongPassword::class.java) { BackupCrypto.decrypt(enc, "wrong".toCharArray()) }
    }

    // ---- Habit reward ----
    @Test fun rewardDoneValue() {
        val yn = Habit(id = 1, goalId = 1, name = "x")
        assertTrue(HabitMath.isDoneValue(yn, EntryValue.YES_MANUAL))
        assertFalse(HabitMath.isDoneValue(yn, EntryValue.SKIP))
        assertFalse(HabitMath.isDoneValue(yn, null))
        val smoke = Habit(id = 2, goalId = 1, name = "cigarettes", kind = HabitKind.NUMERICAL, targetType = com.hos.app.core.database.TargetType.AT_MOST, targetValue = 0.0)
        assertTrue(HabitMath.isDoneValue(smoke, 0))
        assertFalse(HabitMath.isDoneValue(smoke, 2_000))
        val read = Habit(id = 3, goalId = 1, name = "read", kind = HabitKind.NUMERICAL, targetValue = 10.0)
        assertTrue(HabitMath.isDoneValue(read, 10_000))
        assertFalse(HabitMath.isDoneValue(read, 9_000))
    }

    // ---- Subscriptions ----
    @Test fun monthlyEquivalents() {
        assertEquals(1200L, BudgetMath.monthlyEquivalent(1200, PeriodUnit.MONTH, 1))
        assertEquals(100L, BudgetMath.monthlyEquivalent(1200, PeriodUnit.YEAR, 1))
        assertEquals(435L, BudgetMath.monthlyEquivalent(100, PeriodUnit.WEEK, 1))
        assertEquals(600L, BudgetMath.monthlyEquivalent(1200, PeriodUnit.MONTH, 2))
    }

    // ---- Net worth ----
    @Test fun netWorthHistory() {
        val cash = com.hos.app.core.database.Wallet(id = 1, name = "Cash", initialMinor = 1000)
        val save = com.hos.app.core.database.Wallet(id = 2, name = "Save", kind = com.hos.app.core.database.WalletKind.SAVINGS)
        val hidden = com.hos.app.core.database.Wallet(id = 3, name = "Old", initialMinor = 9999, isHidden = true)
        val txns = listOf(
            Txn(type = TxnType.EXPENSE, amountMinor = 200, walletId = 1, epochMillis = 10),
            Txn(type = TxnType.TRANSFER, amountMinor = 300, walletId = 1, toWalletId = 2, epochMillis = 20),
            Txn(type = TxnType.INCOME, amountMinor = 50, walletId = 3, epochMillis = 5),
        )
        val debts = listOf(com.hos.app.core.database.Debt(person = "R", amountMinor = 100, iOwe = false, createdAt = 15, settledAt = 25))
        val pts = com.hos.app.core.money.NetWorth.history(listOf(cash, save, hidden), txns, debts, listOf(0, 16, 21, 30))
        assertEquals(listOf(1000L, 800L, 500L, 500L), pts.map { it.available })
        assertEquals(listOf(0L, 0L, 300L, 300L), pts.map { it.savings })
        assertEquals(listOf(0L, 100L, 100L, 0L), pts.map { it.debts })
        assertEquals(900L, pts[1].total)
    }

    // ---- Check-in mood pattern ----
    @Test fun moodPatternNeedsEnoughDays() {
        val h = Habit(id = 1, goalId = 1, name = "walk")
        val stats = HabitMath.compute(h, yes(0, 1, 2), today)
        fun n(daysAgo: Int, mood: Int) = com.hos.app.core.database.DayNote(today - daysAgo, mood)
        val notes = listOf(n(0, 5), n(1, 4), n(2, 4), n(3, 2), n(4, 3), n(5, 2))
        val (on, off) = com.hos.app.feature.checkin.moodPattern(stats, notes)!!
        assertEquals(13.0 / 3, on, 1e-9)
        assertEquals(7.0 / 3, off, 1e-9)
        assertNull(com.hos.app.feature.checkin.moodPattern(stats, notes.take(4)))
    }

    // ---- Safe to spend / forecast ----
    @Test fun forecastToPayday() {
        val day0 = 20_000L
        fun at(d: Long) = com.hos.app.core.time.Dates.startOfDay(d) + 9 * 3_600_000L
        val rent = com.hos.app.core.database.RecurringTxn(id = 1, type = TxnType.EXPENSE, amountMinor = 3000, walletId = 1, nextMillis = at(day0 + 3))
        val salary = com.hos.app.core.database.RecurringTxn(id = 2, type = TxnType.INCOME, amountMinor = 9000, walletId = 1, nextMillis = at(day0 + 20))
        val f = com.hos.app.core.money.Forecasts.compute(available = 5000, today = day0, paydayExclusive = day0 + 10, recurring = listOf(rent, salary), usualDaily = 300)
        assertEquals(10L, f.daysLeft)
        assertEquals(3000L, f.billsDue) // salary falls after payday
        assertEquals(200L, f.safePerDay) // (5000 - 3000) / 10
        assertEquals(5000L - 3000 - 3000, f.endBalance)
        assertEquals(day0 + 6, f.shortOn) // 5000-3000(rent)-7*300 < 0 on day 6
        assertEquals(-1000L, f.lowest)
        val rich = com.hos.app.core.money.Forecasts.compute(50_000, day0, day0 + 10, emptyList(), 300)
        assertNull(rich.shortOn)
        assertEquals(5000L, rich.safePerDay)
    }

    // ---- Goal progress / debts ----
    @Test fun goalProgressSkipsUnusedParts() {
        val p = com.hos.app.core.habits.GoalProgress.of(listOf(0.5, 0.7), tasksDone = 1, tasksTotal = 4, saved = 0, savingGoal = 0)
        assertEquals(0.6, p.habits!!, 1e-9)
        assertEquals(0.25, p.tasks!!, 1e-9)
        assertNull(p.savings)
        assertEquals(0.425, p.overall, 1e-9)
        assertEquals(1.0, com.hos.app.core.habits.GoalProgress.of(emptyList(), 0, 0, 900, 500).overall, 1e-9)
        assertEquals(0.0, com.hos.app.core.habits.GoalProgress.of(emptyList(), 0, 0, 0, 0).overall, 1e-9)
        val d = com.hos.app.core.database.Debt(person = "R", amountMinor = 500, iOwe = false, paidMinor = 200)
        assertEquals(300L, d.remainingMinor)
        assertEquals(0L, d.copy(paidMinor = 900).remainingMinor)
    }

    // ---- Auto habits ----
    @Test fun autoHabitRules() {
        fun r(type: Int, amount: Long, cat: Long? = null, wallet: Long = 1, to: Long? = null) =
            TxnRow(Txn(type = type, amountMinor = amount, walletId = wallet, toWalletId = to, categoryId = cat, epochMillis = 0), null, null, null, "w", 1.0, null)
        val A = com.hos.app.core.habits.AutoRule
        val noFood = Habit(id = 1, goalId = 1, name = "No eating out", autoRule = A.NO_SPEND_CATEGORY, autoCategoryId = 3)
        assertEquals(true, A.evaluate(noFood, listOf(r(TxnType.EXPENSE, 100, cat = 4)), emptySet(), isToday = false))
        assertEquals(false, A.evaluate(noFood, listOf(r(TxnType.EXPENSE, 100, cat = 3)), emptySet(), isToday = true))
        assertNull(A.evaluate(noFood, emptyList(), emptySet(), isToday = true))
        val save = Habit(id = 2, goalId = 1, name = "Save", autoRule = A.SAVE)
        assertEquals(true, A.evaluate(save, listOf(r(TxnType.TRANSFER, 50, wallet = 1, to = 9)), setOf(9L), isToday = true))
        assertEquals(false, A.evaluate(save, emptyList(), setOf(9L), isToday = false))
        val under = Habit(id = 3, goalId = 1, name = "Under 500", autoRule = A.SPEND_UNDER, autoAmountMinor = 500)
        assertEquals(true, A.evaluate(under, listOf(r(TxnType.EXPENSE, 300), r(TxnType.INCOME, 9000)), emptySet(), isToday = false))
        assertEquals(false, A.evaluate(under, listOf(r(TxnType.EXPENSE, 600)), emptySet(), isToday = true))
    }

    // ---- Patterns ----
    @Test fun patternsNeedEnoughDaysAndAGap() {
        val days = (1L..20L).toList()
        val gymDays = (1L..10L).toSet()
        val spend = days.associateWith { if (it in gymDays) 100L else 300L }
        val moods = days.associateWith { if (it in gymDays) 4 else 2 }
        val found = com.hos.app.core.insights.Patterns.find(days, spend, listOf("Gym" to { d: Long -> d in gymDays }), moods)
        assertTrue(found.contains(com.hos.app.core.insights.Pattern.HabitSpend("Gym", 100, 300)))
        assertTrue(found.contains(com.hos.app.core.insights.Pattern.HabitMood("Gym", 4.0, 2.0)))
        assertTrue(found.contains(com.hos.app.core.insights.Pattern.MoodSpend(100, 300)))
        val few = com.hos.app.core.insights.Patterns.find(days.take(6), spend, listOf("Gym" to { d: Long -> d in gymDays }), emptyMap())
        assertTrue(few.isEmpty()) // 6 done, 0 missed days: not enough
    }

    @Test fun moodInsightsIncludeTasksAndReadWell() {
        val days = (1L..20L).toList()
        val moods = days.associateWith { if (it <= 10) 4 else 2 }
        val tasks = (1L..10L).associateWith { 2 }
        val found = com.hos.app.core.insights.Patterns.find(days, emptyMap(), emptyList(), moods, tasksDone = tasks)
        assertTrue(found.contains(com.hos.app.core.insights.Pattern.TasksMood(4.0, 2.0)))
        // Without task data the task pattern is never claimed.
        assertFalse(com.hos.app.core.insights.Patterns.find(days, emptyMap(), emptyList(), moods).any { it is com.hos.app.core.insights.Pattern.TasksMood })
        assertEquals("Your mood is higher on days you walk (4.2 vs 3.1).", com.hos.app.feature.checkin.moodLine("you walk", 4.2, 3.1))
        assertEquals("You spend 40% more on bad-mood days (700 vs 500 a day).", com.hos.app.feature.checkin.spendLine(500, 700) { it.toString() })
    }

    // ---- Goal timeline / plan suggestions / home layout ----
    @Test fun goalTimelineAndPlanSuggestions() {
        val tl = com.hos.app.core.insights.GoalTimeline.build(
            1L..5L, listOf("Run" to { d: Long -> d == 2L || d == 4L }), listOf("Buy shoes" to 4L), listOf(Triple("Gym fee", -500L, 3L)),
            mapOf(4L to "felt strong", 5L to "lazy day"),
        )
        assertEquals(listOf(4L, 3L, 2L), tl.map { it.day })
        assertEquals("felt strong", tl[0].note)
        assertEquals(listOf("Buy shoes"), tl[0].tasks)

        val t = listOf(
            Task(id = 1, title = "later", dueEpochDay = 200, priority = 1),
            Task(id = 2, title = "overdue", dueEpochDay = 90, priority = 3),
            Task(id = 3, title = "today p1", dueEpochDay = 100, priority = 1),
            Task(id = 4, title = "today p2", dueEpochDay = 100, priority = 2),
            Task(id = 5, title = "today p4", dueEpochDay = 100, priority = 4),
        )
        assertEquals(listOf(2L, 3L, 4L), com.hos.app.feature.plan.PlanSuggest.tasks(t, 100))

        val s = com.hos.app.core.datastore.AppSettings(homeOrder = "tasks,balance", homeHidden = "recent", disabledFeatures = "forecast")
        val cards = com.hos.app.feature.home.HomeCard.ordered(s)
        assertEquals(com.hos.app.feature.home.HomeCard.TASKS, cards[0])
        assertEquals(com.hos.app.feature.home.HomeCard.entries.size, cards.size)
        val visible = com.hos.app.feature.home.HomeCard.visible(s)
        assertFalse(com.hos.app.feature.home.HomeCard.RECENT in visible)
        assertFalse(com.hos.app.feature.home.HomeCard.FORECAST in visible)
        assertFalse(s.on(com.hos.app.core.datastore.Feature.FORECAST))
        assertTrue(s.on(com.hos.app.core.datastore.Feature.DEBTS))
    }
}
