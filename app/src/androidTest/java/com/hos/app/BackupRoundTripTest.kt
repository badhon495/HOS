package com.hos.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hos.app.core.backup.BackupRepository
import com.hos.app.core.database.AppDatabase
import com.hos.app.core.database.Category
import com.hos.app.core.database.Debt
import com.hos.app.core.database.Budget
import com.hos.app.core.database.Favorite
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
                    Txn(id = 1, type = TxnType.EXPENSE, amountMinor = 1200, walletId = 1, categoryId = 1, title = "Tea, \"hot\"", epochMillis = 1_700_000_000_000, splitGroup = 9, goalId = 1, costTaskId = 1),
                    Txn(id = 2, type = TxnType.TRANSFER, amountMinor = 100, toAmountMinor = 1, walletId = 1, toWalletId = 2, epochMillis = 1_700_000_100_000, rewardHabitId = 1),
                ))
                insertGoals(listOf(LifeGoal(id = 1, title = "Health", targetEpochDay = 20_000)))
                insertHabits(listOf(Habit(id = 1, goalId = 1, name = "Walk", reminderMinute = 480, rewardMinor = 5000, rewardFromWalletId = 1, rewardToWalletId = 2), Habit(id = 2, goalId = 1, name = "Read", afterHabitId = 1, autoRule = 1, autoCategoryId = 1, autoAmountMinor = 500, timeOfDay = 1, prayer = 0, prayerOffset = 15, freezes = 2, freezeEarnedDay = 19_000)))
                insertEntries(listOf(HabitEntry(1, 19_000, EntryValue.YES_MANUAL, "felt good", at = 1_700_000_000_000)))
                insertDebts(listOf(Debt(id = 1, person = "Rafi", amountMinor = 50_000, iOwe = false, dueEpochDay = 19_010, createdAt = 3, paidMinor = 10_000)))
                insertLists(listOf(TaskList(id = 1, name = "Home", deadlineEpochDay = 19_100)))
                insertBudgets(listOf(Budget(id = 1, name = "Food", targetMinor = 9000, startEpochDay = 19_000, rollover = true, goalId = 1)))
                insertRoutines(listOf(com.hos.app.core.database.Routine(id = 1, name = "Morning", steps = "Wudu\nFajr")))
                insertQuits(listOf(com.hos.app.core.database.Quit(id = 1, name = "Smoking", startMillis = 5, costPerDayMinor = 200, bestMillis = 9, relapses = 1, createdAt = 4)))
                insertChallenges(listOf(com.hos.app.core.database.Challenge(id = 1, title = "30 days", habitId = 1, target = 30.0, startDay = 19_000, endDay = 19_029)))
                insertDayNotes(listOf(com.hos.app.core.database.DayNote(19_000, 4, "good day")))
                insertFavorites(listOf(Favorite(id = 1, type = TxnType.EXPENSE, amountMinor = 2000, walletId = 1, categoryId = 1, title = "Bus")))
                insertTasks(listOf(
                    Task(id = 1, title = "Clean", habitId = 1, listId = 1, dueEpochDay = 19_001, spentMinutes = 25, createdAt = 1, costMinor = 300_000, costCategoryId = 1, costWalletId = 1),
                    Task(id = 2, title = "Kitchen", parentId = 1, createdAt = 2),
                    Task(id = 3, title = "Idea", someday = true, blockedById = 1, createdAt = 3),
                ))
            }
            val repoA = BackupRepository(context, source)
            val repoB = BackupRepository(context, target)
            val before = repoA.snapshot()
            repoB.restore(repoB.decode(repoA.encode(before)))
            val after = repoB.snapshot()
            assertEquals(before.copy(createdAt = 0), after.copy(createdAt = 0))
            // Password-protected file decodes to the same data on the device's crypto provider.
            val locked = com.hos.app.core.backup.BackupCrypto.encrypt(repoA.encode(before).toByteArray(), "pw1234".toCharArray())
            assertEquals(before, repoB.decodeBytes(locked, "pw1234".toCharArray()))
        } finally {
            source.close(); target.close()
        }
    }

    /** Restoring over real data first saves it as a safety copy that can be listed and restored back. */
    @Test
    fun restoreKeepsSafetyCopyOfReplacedData() = runBlocking {
        val db = memoryDb()
        try {
            db.backupDao().insertWallets(listOf(Wallet(id = 1, name = "Mine", initialMinor = 777)))
            val repo = BackupRepository(context, db)
            val mine = repo.snapshot()
            repo.restore(mine.copy(wallets = listOf(Wallet(id = 2, name = "Other", initialMinor = 1))))
            val copy = repo.localCopies().first { it.label == "Before restore" }
            assertEquals(mine.wallets, repo.load(copy).wallets)
        } finally {
            db.close()
        }
    }
}
