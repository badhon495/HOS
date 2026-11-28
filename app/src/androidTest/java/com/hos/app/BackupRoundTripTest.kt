package com.hos.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hos.app.core.backup.BackupRepository
import com.hos.app.core.database.AppDatabase
import com.hos.app.core.database.Category
import com.hos.app.core.database.Debt
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.Task
import com.hos.app.core.database.TaskList
import com.hos.app.core.database.Txn
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.Wallet
import com.hos.app.core.database.WalletKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** export → JSON → import into an empty DB → export again gives the same data. */
@RunWith(AndroidJUnit4::class)
class BackupRoundTripTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun memoryDb() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()

    @Test
    fun exportImportExportIsLossless() = runBlocking {
        val source = memoryDb()
        val target = memoryDb()
        try {
            source.backupDao().apply {
                insertWallets(listOf(Wallet(id = 1, name = "Cash", initialMinor = 5000), Wallet(id = 2, name = "Bank", currency = "USD", rateToMain = 120.5, kind = WalletKind.SAVINGS, goalMinor = 100_000, goalEpochDay = 21_000, goalId = 1)))
                insertCategories(listOf(Category(id = 1, name = "Food", emoji = "food", type = TxnType.EXPENSE)))
                insertTxns(listOf(
                    Txn(id = 1, type = TxnType.EXPENSE, amountMinor = 1200, walletId = 1, categoryId = 1, title = "Tea, \"hot\"", epochMillis = 1_700_000_000_000),
                    Txn(id = 2, type = TxnType.TRANSFER, amountMinor = 100, toAmountMinor = 1, walletId = 1, toWalletId = 2, epochMillis = 1_700_000_100_000),
                ))
                insertGoals(listOf(LifeGoal(id = 1, title = "Health", targetEpochDay = 20_000)))
                insertHabits(listOf(Habit(id = 1, goalId = 1, name = "Walk", reminderMinute = 480)))
                insertEntries(listOf(HabitEntry(1, 19_000, EntryValue.YES_MANUAL, "felt good")))
                insertDebts(listOf(Debt(id = 1, person = "Rafi", amountMinor = 50_000, iOwe = false, dueEpochDay = 19_010, createdAt = 3)))
                insertLists(listOf(TaskList(id = 1, name = "Home")))
                insertTasks(listOf(
                    Task(id = 1, title = "Clean", habitId = 1, listId = 1, dueEpochDay = 19_001, spentMinutes = 25, createdAt = 1),
                    Task(id = 2, title = "Kitchen", parentId = 1, createdAt = 2),
                ))
            }
            val repoA = BackupRepository(context, source)
            val repoB = BackupRepository(context, target)
            val before = repoA.snapshot()
            repoB.restore(repoB.decode(repoA.encode(before)))
            val after = repoB.snapshot()
            assertEquals(before.copy(createdAt = 0), after.copy(createdAt = 0))
        } finally {
            source.close(); target.close()
        }
    }
}
