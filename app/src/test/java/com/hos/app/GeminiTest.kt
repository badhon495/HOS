package com.hos.app

import com.hos.app.core.ai.Gemini
import com.hos.app.core.database.Category
import com.hos.app.core.database.Debt
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.Wallet
import com.hos.app.core.quick.QuickContext
import com.hos.app.core.quick.QuickEntry
import com.hos.app.core.quick.QuickEntryParser
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiTest {
    private val today = LocalDate.of(2026, 11, 29).toEpochDay()
    private val ctx = QuickContext(
        categories = listOf(
            Category(id = 1, name = "Food", emoji = "food", type = TxnType.EXPENSE),
            Category(id = 2, name = "Transport", emoji = "transport", type = TxnType.EXPENSE),
            Category(id = 3, name = "Old stuff", emoji = "other", type = TxnType.EXPENSE, isArchived = true),
            Category(id = 10, name = "Salary", emoji = "cash", type = TxnType.INCOME),
        ),
        habits = listOf(Habit(id = 3, goalId = 1, name = "Gym"), Habit(id = 2, goalId = 1, name = "Read", kind = HabitKind.NUMERICAL, targetValue = 20.0, unit = "pages")),
        wallets = listOf(Wallet(id = 1, name = "Cash"), Wallet(id = 2, name = "bKash")),
        debts = listOf(Debt(id = 5, person = "Rafi", amountMinor = 50_000, iOwe = false), Debt(id = 6, person = "Old", amountMinor = 1, iOwe = true, settledAt = 1)),
    )

    @Test fun promptListsOnlyLiveNames() {
        val prompt = Gemini.systemPrompt(ctx, today)
        assertTrue(prompt.contains("Food, Transport, Salary"))
        assertFalse(prompt.contains("Old stuff"))
        assertTrue(prompt.contains("Read (counted in pages)"))
        assertTrue(prompt.contains("People with open debts: Rafi"))
        assertTrue(prompt.contains("2026-11-29"))
    }

    /** Every form the prompt teaches must be read correctly by the on-device parser. */
    @Test fun promptFormsParse() {
        fun p(t: String) = QuickEntryParser.parse(t, today, ctx)!!.entry
        (p("spent 200 food lunch from bKash yesterday") as QuickEntry.Record).let {
            assertEquals(TxnType.EXPENSE, it.type); assertEquals(1L, it.categoryId); assertEquals(2L, it.walletId); assertEquals(today - 1, it.day); assertEquals("lunch", it.title)
        }
        (p("got 5000 salary from bKash") as QuickEntry.Record).let { assertEquals(TxnType.INCOME, it.type); assertEquals(10L, it.categoryId); assertEquals(2L, it.walletId) }
        (p("spent 200 food lunch, 50 transport bus") as QuickEntry.Records).let { assertEquals(listOf(1L, 2L), it.items.map { r -> r.categoryId }) }
        (p("transfer 500 from Cash to bKash") as QuickEntry.Record).let { assertEquals(TxnType.TRANSFER, it.type); assertEquals(1L to 2L, it.walletId to it.toWalletId) }
        assertTrue(p("lent 500 to Sami from Cash") is QuickEntry.Lend)
        assertTrue(p("borrowed 1000 from Mitu via bKash") is QuickEntry.Lend)
        assertTrue(p("Rafi paid back 200") is QuickEntry.Repay)
        (p("did Gym yesterday") as QuickEntry.HabitLog).let { assertEquals(EntryValue.YES_MANUAL, it.value); assertEquals(today - 1, it.day) }
        (p("Read 30 pages") as QuickEntry.HabitLog).let { assertEquals(30_000, it.value) }
        (p("skip Gym") as QuickEntry.HabitLog).let { assertEquals(EntryValue.SKIP, it.value) }
        (p("missed Gym") as QuickEntry.HabitLog).let { assertEquals(EntryValue.NO, it.value) }
        (p("mood 4 calm evening") as QuickEntry.Mood).let { assertEquals(4, it.mood) }
        (p("task: call mum tomorrow 6pm !1 #family every week") as QuickEntry.NewTask).let { assertEquals("call mum", it.q.title); assertEquals(1, it.q.priority) }
        (p("spent 150000 food wedding #family for health") as QuickEntry.Record).let { assertEquals(15_000_000L, it.amountMinor) }
    }

    @Test fun readsTaskOrder() {
        assertEquals(listOf(2, 0, 1), Gemini.parseOrder("3, 1, 2", 3))
        assertEquals(listOf(1, 0, 2), Gemini.parseOrder("2, 2, 9", 3)) // duplicates and out-of-range dropped, rest appended
        assertThrows(Gemini.GeminiException::class.java) { Gemini.parseOrder("no idea", 3) }
    }

    @Test fun readsReplies() {
        val ok = """{"candidates":[{"content":{"parts":[{"text":"thinking…","thought":true},{"text":"spent 200 food lunch\n"}]}}]}"""
        assertEquals("spent 200 food lunch", Gemini.parseReply(ok))
        assertThrows(Gemini.GeminiException::class.java) { Gemini.parseReply("""{"promptFeedback":{"blockReason":"SAFETY"}}""") }
        assertThrows(Gemini.GeminiException::class.java) { Gemini.parseReply("""{"candidates":[{"content":{"parts":[]}}]}""") }
        assertThrows(Gemini.GeminiException::class.java) { Gemini.parseReply("not json") }
    }
}
