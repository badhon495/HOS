package com.hos.app

import com.hos.app.core.database.Category
import com.hos.app.core.database.Debt
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Favorite
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.Wallet
import com.hos.app.core.database.WalletKind
import com.hos.app.core.quick.QuickContext
import com.hos.app.core.quick.QuickEntry
import com.hos.app.core.quick.QuickEntryParser
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickEntryTest {
    private val today = LocalDate.of(2026, 11, 29).toEpochDay() // a Sunday
    private val ctx = QuickContext(
        categories = listOf(
            Category(id = 1, name = "Food", emoji = "food", type = TxnType.EXPENSE),
            Category(id = 2, name = "Transport", emoji = "transport", type = TxnType.EXPENSE),
            Category(id = 3, name = "Bills", emoji = "bills", type = TxnType.EXPENSE),
            Category(id = 10, name = "Salary", emoji = "cash", type = TxnType.INCOME),
            Category(id = 11, name = "Freelance", emoji = "laptop", type = TxnType.INCOME),
            Category(id = 12, name = "Other income", emoji = "coins", type = TxnType.INCOME),
        ),
        habits = listOf(
            Habit(id = 1, goalId = 1, name = "Walk 30 minutes"),
            Habit(id = 2, goalId = 1, name = "Read", kind = HabitKind.NUMERICAL, targetValue = 20.0, unit = "pages"),
            Habit(id = 3, goalId = 1, name = "Gym"),
            Habit(id = 4, goalId = 1, name = "Meditate"),
            Habit(id = 5, goalId = 1, name = "No sugar"),
            Habit(id = 6, goalId = 1, name = "Drink water", kind = HabitKind.NUMERICAL, targetValue = 8.0, unit = "glasses"),
            Habit(id = 8, goalId = 1, name = "Run", kind = HabitKind.NUMERICAL, targetValue = 3.0, unit = "km"),
        ),
        wallets = listOf(
            Wallet(id = 1, name = "Cash"), Wallet(id = 2, name = "bKash"),
            Wallet(id = 3, name = "Savings", kind = WalletKind.SAVINGS),
        ),
        goals = listOf(LifeGoal(id = 7, title = "Health")),
        debts = listOf(Debt(id = 5, person = "Rafi", amountMinor = 50_000, iOwe = false), Debt(id = 6, person = "Mitu Rahman", amountMinor = 30_000, iOwe = true, paidMinor = 10_000)),
        favorites = listOf(Favorite(id = 9, type = TxnType.EXPENSE, amountMinor = 2_000, walletId = 1, title = "Bus")),
    )

    private fun p(t: String) = QuickEntryParser.parse(t, today, ctx)?.entry
    private fun rec(t: String) = p(t) as QuickEntry.Record

    @Test fun expenses() {
        rec("spent 200 food").let { assertEquals(TxnType.EXPENSE to 20_000L, it.type to it.amountMinor); assertEquals(1L, it.categoryId); assertEquals("", it.title) }
        rec("lunch 120").let { assertEquals(12_000L, it.amountMinor); assertEquals(1L, it.categoryId); assertEquals("lunch", it.title) }
        rec("৳450 groceries").let { assertEquals(45_000L, it.amountMinor); assertEquals(1L, it.categoryId) }
        rec("450tk rickshaw").let { assertEquals(45_000L, it.amountMinor); assertEquals(2L, it.categoryId); assertEquals("rickshaw", it.title) }
        rec("tk 1,500.50 electricity bill").let { assertEquals(150_050L, it.amountMinor); assertEquals(3L, it.categoryId) }
        rec("-80 tea").let { assertEquals(TxnType.EXPENSE to 8_000L, it.type to it.amountMinor) }
        rec("paid 300 for internet from bkash").let { assertEquals(2L, it.walletId); assertEquals(3L, it.categoryId); assertEquals("internet", it.title) }
        rec("coffee 150 at 4pm").let { assertEquals(16 * 60, it.minute) }
        rec("spent 200 food yesterday #office").let { assertEquals(today - 1, it.day); assertEquals("office", it.tags) }
        rec("spent 500 on gym fee for health").let { assertEquals(7L, it.goalId) }
        rec("bought shoes 3000 last friday").let { assertEquals(LocalDate.of(2026, 11, 27).toEpochDay(), it.day) }
        rec("spent 200 food 3 days ago").let { assertEquals(today - 3, it.day) }
        rec("add 500").let { assertEquals(TxnType.INCOME to 50_000L, it.type to it.amountMinor); assertEquals("", it.title) }
        QuickEntryParser.parse("200", today, ctx)!!.let { r ->
            assertEquals(TxnType.EXPENSE, (r.entry as QuickEntry.Record).type)
            assertTrue(r.alternatives.any { it is QuickEntry.Record && it.type == TxnType.INCOME })
        }
        rec("spent 99 food 25/11").let { assertEquals(LocalDate.of(2026, 11, 25).toEpochDay(), it.day) }
    }

    @Test fun incomeAndShorthands() {
        rec("got 5000 salary").let { assertEquals(TxnType.INCOME, it.type); assertEquals(10L, it.categoryId) }
        rec("+2k freelance").let { assertEquals(TxnType.INCOME to 200_000L, it.type to it.amountMinor); assertEquals(11L, it.categoryId) }
        rec("received 1.5 lakh bonus").let { assertEquals(15_000_000L, it.amountMinor); assertEquals(TxnType.INCOME, it.type) }
        rec("salary 40000").let { assertEquals(TxnType.INCOME, it.type) }
        rec("got 300 other income").let { assertEquals(12L, it.categoryId) }
    }

    @Test fun severalRecords() {
        val r = p("spent 200 food, 50 bus and 30 tea from bkash") as QuickEntry.Records
        assertEquals(listOf(20_000L, 5_000L, 3_000L), r.items.map { it.amountMinor })
        assertEquals(listOf(1L, 2L, 1L), r.items.map { it.categoryId })
        assertTrue(r.items.all { it.walletId == 2L })
    }

    @Test fun transfers() {
        rec("transfer 500 from cash to bkash").let { assertEquals(TxnType.TRANSFER, it.type); assertEquals(1L to 2L, it.walletId to it.toWalletId) }
        rec("moved 2000 to savings").let { assertEquals(TxnType.TRANSFER, it.type); assertNull(it.walletId); assertEquals(3L, it.toWalletId) }
        rec("500 cash to bkash").let { assertEquals(1L to 2L, it.walletId to it.toWalletId) }
    }

    @Test fun debts() {
        (p("lent 500 to sami") as QuickEntry.Lend).let { assertEquals("Sami", it.person); assertEquals(false, it.iOwe); assertEquals(50_000L, it.amountMinor) }
        (p("borrowed 1000 from Sumi via bkash") as QuickEntry.Lend).let { assertEquals("Sumi", it.person); assertEquals(true, it.iOwe); assertEquals(2L, it.walletId) }
        (p("Rafi paid back 200") as QuickEntry.Repay).let { assertEquals(5L, it.debtId); assertEquals(20_000L, it.amountMinor) }
        (p("rafi returned 900") as QuickEntry.Repay).let { assertEquals(50_000L, it.amountMinor) } // capped at what's owed
    }

    @Test fun habits() {
        (p("walked today") as QuickEntry.HabitLog).let { assertEquals(1L, it.habitId); assertEquals(EntryValue.YES_MANUAL, it.value); assertEquals(today, it.day) }
        (p("read 30 pages") as QuickEntry.HabitLog).let { assertEquals(2L, it.habitId); assertEquals(30_000, it.value) }
        (p("did read 20") as QuickEntry.HabitLog).let { assertEquals(20_000, it.value) }
        (p("skip gym") as QuickEntry.HabitLog).let { assertEquals(3L, it.habitId); assertEquals(EntryValue.SKIP, it.value) }
        (p("missed meditation yesterday") as QuickEntry.HabitLog).let { assertEquals(EntryValue.NO, it.value); assertEquals(today - 1, it.day) }
        (p("meditated") as QuickEntry.HabitLog).let { assertEquals(4L, it.habitId) }
        (p("gym done") as QuickEntry.HabitLog).let { assertEquals(3L, it.habitId) }
        assertTrue(p("walk the dog with Sami on saturday") is QuickEntry.NewTask) // too much else going on: a task
    }

    @Test fun moodAndFavourites() {
        (p("feeling great") as QuickEntry.Mood).let { assertEquals(5, it.mood); assertEquals(today, it.day) }
        (p("mood 2 long day at work") as QuickEntry.Mood).let { assertEquals(2, it.mood); assertEquals("Long day at work", it.note) }
        (p("today was awful") as QuickEntry.Mood).let { assertEquals(1, it.mood) }
        (p("felt okay yesterday") as QuickEntry.Mood).let { assertEquals(3, it.mood) }
        (p("bus") as QuickEntry.UseFavorite).let { assertEquals(9L, it.favoriteId) }
    }

    @Test fun titlesAndEdgeCases() {
        rec("lunch with Sami 450 at Star Kabab").let { assertEquals("lunch with Sami at Star Kabab", it.title); assertEquals(45_000L, it.amountMinor) }
        rec("bought groceries for 1,250tk at 7:30pm yesterday").let {
            assertEquals("groceries", it.title); assertEquals(125_000L, it.amountMinor); assertEquals(today - 1, it.day); assertEquals(19 * 60 + 30, it.minute)
        }
        rec("2 coffee 300").let { assertEquals(30_000L, it.amountMinor); assertEquals("2 coffee", it.title) }
        rec("sent 500 to mom").let { assertEquals(TxnType.EXPENSE, it.type); assertEquals("mom", it.title) }
        rec("saved 1000").let { assertEquals(TxnType.TRANSFER, it.type); assertEquals(3L, it.toWalletId) }
        (p("mood: 5") as QuickEntry.Mood).let { assertEquals(5, it.mood) }
        (p("borrowed 2000 from bkash") as QuickEntry.Lend).let { assertEquals(true, it.iOwe); assertEquals(2L, it.walletId) }
        (p("walked 5 km") as QuickEntry.HabitLog).let { assertEquals(EntryValue.YES_MANUAL, it.value) }
        assertTrue(p("buy milk 50") is QuickEntry.NewTask)
        assertTrue(p("pay electricity bill 1200") is QuickEntry.NewTask)
    }

    @Test fun tasksStayTasks() {
        (p("call mum fri 6pm !1") as QuickEntry.NewTask).let { assertEquals("call mum", it.q.title); assertEquals(1, it.q.priority); assertEquals(18 * 60, it.q.dueMinute) }
        assertTrue(p("pay rent 5000 tomorrow") is QuickEntry.NewTask)
        assertTrue(p("buy milk") is QuickEntry.NewTask)
        assertTrue(p("meeting at 10:30 tomorrow") is QuickEntry.NewTask)
        (p("task: spent too long on email") as QuickEntry.NewTask).let { assertEquals("spent too long on email", it.q.title) }
        (p("remind me to drink water every day") as QuickEntry.NewTask).let { assertTrue(it.q.repeatUnit != null) }
        // A number in a task is offered as money too.
        val r = QuickEntryParser.parse("pay rent 5000 tomorrow", today, ctx)!!
        assertTrue(r.alternatives.any { it is QuickEntry.Record })
        assertNull(p("   "))
    }

    @Test fun nothingToGoOn() {
        listOf("", "   ", "...", "!!!", "#", "৳", "+", "0", "-0", "200.999").forEach { assertNull("'$it'", p(it)) }
        assertTrue(p("0 food") is QuickEntry.NewTask) // zero isn't money
    }

    @Test fun amountFormats() {
        assertEquals(100_000_000L, rec("spent 1,000,000 food").amountMinor)
        assertEquals(15_000_000L, rec("spent 1,50,000 rent").amountMinor) // lakh grouping
        assertEquals(1_500_000L, rec("rent 15000/-").amountMinor)
        assertEquals(20_000L, rec("200/= bus").amountMinor)
        assertEquals(20_000L, rec("Tk.200 bus").amountMinor)
        assertEquals(20_000L, rec("BDT200 food").amountMinor)
        assertEquals(20_000L, rec("200BDT food").amountMinor)
        rec("–80 tea").let { assertEquals(TxnType.EXPENSE to 8_000L, it.type to it.amountMinor) } // en dash
        assertEquals(5_050L, rec("spent 50.5 tea").amountMinor)
        assertEquals(1L, rec("spent 0.01 tea").amountMinor)
        assertEquals(150_000L, rec("spent 1.5k on shoes").amountMinor)
        assertEquals(200_000L, rec("spent 2 k food").amountMinor)
        assertEquals(10_000_000L, rec("1 lakh salary").amountMinor)
        assertEquals(20_000L, rec("200").amountMinor) // a bare number is spending
        assertEquals(20_000L, rec(",200 food").amountMinor)
        assertTrue(p("spent 0.001 tea") is QuickEntry.NewTask) // 3 decimals: not money
        assertTrue(p("spent 99999999999999999999 food") is QuickEntry.NewTask) // absurd sizes never become money
        assertTrue(p("spent 20% more") is QuickEntry.NewTask)
    }

    @Test fun numbersThatAreNotMoney() {
        rec("spent 200 food on 5 dec 2026").let { assertEquals(20_000L, it.amountMinor); assertEquals(LocalDate.of(2026, 12, 5).toEpochDay(), it.day) }
        rec("sent 500 to 01711000000").let { assertEquals(50_000L, it.amountMinor) } // phone number isn't the amount
        rec("spent 200 food at 7").let { assertEquals(20_000L, it.amountMinor); assertEquals(7 * 60, it.minute) }
        rec("spent 200 may 5").let { assertEquals(20_000L, it.amountMinor); assertEquals(LocalDate.of(2026, 5, 5).toEpochDay(), it.day) }
        rec("lunch 200 7.30pm").let { assertEquals(19 * 60 + 30, it.minute); assertEquals("lunch", it.title) }
        rec("spent 200 food on 12/11/2025").let { assertEquals(LocalDate.of(2025, 11, 12).toEpochDay(), it.day) }
        rec("spent 200 food at 7pm on friday").let { assertEquals(LocalDate.of(2026, 11, 27).toEpochDay(), it.day); assertEquals(19 * 60, it.minute) }
        rec("spent 200 food tomorrow").let { assertEquals(today + 1, it.day); assertEquals("", it.title) }
        assertEquals("", rec("spent 200 food !1").title)
    }

    @Test fun moodOnlyWhenItIsAboutTheDay() {
        assertTrue(p("had a good lunch 200") is QuickEntry.Record)
        assertTrue(p("feeling good, spent 200 food") is QuickEntry.Record)
        (p("i'm feeling great") as QuickEntry.Mood).let { assertEquals(5, it.mood) }
        (p("mood:2 headache") as QuickEntry.Mood).let { assertEquals(2, it.mood); assertEquals("Headache", it.note) }
        (p("feeling 4/5 tired") as QuickEntry.Mood).let { assertEquals(4, it.mood) }
        assertTrue(p("mood 6") is QuickEntry.NewTask)
    }

    @Test fun debtCornerCases() {
        (p("rafi owes me 500") as QuickEntry.Lend).let { assertEquals("Rafi" to false, it.person to it.iOwe) }
        (p("i owe rafi 300") as QuickEntry.Lend).let { assertEquals("Rafi" to true, it.person to it.iOwe) }
        (p("Rafi paid back") as QuickEntry.Repay).let { assertEquals(50_000L, it.amountMinor) } // no amount: all that's left
        (p("paid mitu 100") as QuickEntry.Repay).let { assertEquals(6L, it.debtId); assertEquals(10_000L, it.amountMinor) }
        (p("mitu paid back") as QuickEntry.Repay).let { assertEquals(20_000L, it.amountMinor) } // remaining after part payment
        (p("got 200 from rafi") as QuickEntry.Repay).let { assertEquals(5L, it.debtId) }
        (p("lent 500 to Abdul Karim for rent") as QuickEntry.Lend).let { assertEquals("Abdul Karim", it.person) }
        (p("lent 500 to rafi yesterday from cash") as QuickEntry.Lend).let { assertEquals(1L, it.walletId); assertEquals(today - 1, it.day) }
        assertTrue(p("paid rafi 500") is QuickEntry.Record) // Rafi owes you: paying him more is spending
    }

    @Test fun transferCornerCases() {
        rec("transfer 500 cash to cash").let { assertEquals(TxnType.TRANSFER, it.type); assertEquals(1L to 1L, it.walletId to it.toWalletId) } // box flags it
        rec("cash out 500 from bkash").let { assertEquals(2L to 1L, it.walletId to it.toWalletId) }
        rec("cash out 500").let { assertNull(it.walletId); assertEquals(1L, it.toWalletId) } // box asks where from
        rec("paid 200 to bkash agent").let { assertEquals(TxnType.EXPENSE, it.type); assertEquals(2L, it.walletId) }
    }

    @Test fun habitCornerCases() {
        (p("meditated 10 minutes") as QuickEntry.HabitLog).let { assertEquals(4L, it.habitId) } // not "Walk 30 minutes"
        (p("no sugar today") as QuickEntry.HabitLog).let { assertEquals(5L, it.habitId); assertEquals(EntryValue.YES_MANUAL, it.value) }
        (p("didn’t walk") as QuickEntry.HabitLog).let { assertEquals(EntryValue.NO, it.value) } // curly apostrophe
        (p("did not walk") as QuickEntry.HabitLog).let { assertEquals(EntryValue.NO, it.value) }
        (p("skipped run yesterday") as QuickEntry.HabitLog).let { assertEquals(EntryValue.SKIP, it.value); assertEquals(today - 1, it.day) }
        (p("drank 8 glasses") as QuickEntry.HabitLog).let { assertEquals(6L, it.habitId); assertEquals(8_000, it.value) }
        (p("ran 5.5 km") as QuickEntry.HabitLog).let { assertEquals(8L, it.habitId); assertEquals(5_500, it.value) }
        assertTrue(p("walk dog today") is QuickEntry.NewTask)
        assertTrue(QuickEntryParser.parse("walk dog today", today, ctx)!!.alternatives.any { it is QuickEntry.HabitLog })
        assertTrue(p("walk the dog") is QuickEntry.NewTask)
        assertTrue(p("reading list") is QuickEntry.NewTask)
        assertTrue(p("read 5000000 pages") is QuickEntry.NewTask) // too big to store
    }

    @Test fun mixedLines() {
        rec("bread and butter 120").let { assertEquals("bread and butter", it.title); assertEquals(1L, it.categoryId) } // "and" isn't a list here
        (p("spent 200 food & 50 bus; 30 tea") as QuickEntry.Records).let { assertEquals(3, it.items.size) }
        (p("+500 salary, +200 gift") as QuickEntry.Records).let { assertTrue(it.items.all { r -> r.type == TxnType.INCOME }) }
        assertTrue(p("buy book for 500 next week") is QuickEntry.NewTask)
    }

    @Test fun spokenNumbers() {
        val n = com.hos.app.core.quick.SpokenNumbers::toDigits
        assertEquals("spent 250 taka on lunch", n("spent two hundred and fifty taka on lunch"))
        assertEquals("got 5000 salary", n("got five thousand salary"))
        assertEquals("received 150000 bonus", n("received one point five lakh bonus"))
        assertEquals("21 coffee", n("twenty-one coffee"))
        assertEquals("1500 rent", n("fifteen hundred rent"))
        assertEquals("100 bus", n("a hundred bus"))
        assertEquals("bread and butter 120", n("bread and butter one hundred twenty"))
        assertEquals("2 5", n("two five")) // not "25"
        assertEquals("one-way ticket", n("one-way ticket")) // words merely starting like numbers stay
        assertEquals("someone paid", n("someone paid"))
        // End to end: what a recogniser typically returns.
        rec("Spent two hundred fifty taka on lunch yesterday").let { assertEquals(25_000L, it.amountMinor); assertEquals(1L, it.categoryId); assertEquals(today - 1, it.day) }
        (p("Read thirty pages") as QuickEntry.HabitLog).let { assertEquals(30_000, it.value) }
        (p("Lent five hundred to Rafi") as QuickEntry.Lend).let { assertEquals(50_000L, it.amountMinor) }
    }

    /** Random and hostile lines: the parser must never throw, and money it returns is always positive and capped. */
    @Test fun neverCrashes() {
        val pieces = listOf("spent", "got", "200", "1,50,000", "৳", "tk", "-", "+", "k", "lakh", "0", "00", "999999999999", "1.5", "7:30pm", "at", "7",
            "from", "to", "cash", "bkash", "savings", "rafi", "mitu", "paid", "back", "owes", "me", "i", "owe", "lent", "borrowed", "walked", "read",
            "skip", "missed", "not", "feeling", "great", "mood", "5", "yesterday", "tomorrow", "friday", "last", "3", "days", "ago", "12/11", "31/02",
            "dec", "2026", "#tag", "!1", "and", ",", ";", "&", "\u2019", "–", "/-", "%", "", "🙂", "\n", "'", "\"", "task:", "remind me to", "food", "bus")
        val rnd = java.util.Random(42)
        repeat(5_000) {
            val line = (1..rnd.nextInt(9)).joinToString(" ") { pieces[rnd.nextInt(pieces.size)] }
            val r = QuickEntryParser.parse(line, today, ctx)
            val amounts = when (val e = r?.entry) {
                is QuickEntry.Record -> listOf(e.amountMinor)
                is QuickEntry.Records -> e.items.map { it.amountMinor }
                is QuickEntry.Lend -> listOf(e.amountMinor)
                is QuickEntry.Repay -> listOf(e.amountMinor)
                else -> emptyList()
            }
            assertTrue("'$line' -> $amounts", amounts.all { it in 1..com.hos.app.core.quick.MAX_AMOUNT_MINOR })
        }
        val noise = (0 until 2_000).map { (1..rnd.nextInt(40)).map { (32 + rnd.nextInt(0x2000)).toChar() }.joinToString("") }
        noise.forEach { QuickEntryParser.parse(it, today, ctx) }
        QuickEntryParser.parse("spent 200 food ".repeat(500), today, ctx) // very long line
    }
}
