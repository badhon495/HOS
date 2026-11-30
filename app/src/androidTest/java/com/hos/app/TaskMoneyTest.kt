package com.hos.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hos.app.core.database.AppDatabase
import com.hos.app.core.database.Habit
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.Task
import com.hos.app.core.database.TaskRepository
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.Wallet
import com.hos.app.core.datastore.PrefsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Completing a task with a cost records one expense linked to its goal; un-completing removes it. */
@RunWith(AndroidJUnit4::class)
class TaskMoneyTest {
    @Test
    fun taskCostIsRecordedOnceAndUndone() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            // Ids far from real data: Reminders.cancelTask touches the real alarm/notification for this id.
            val taskId = 900_001L
            db.backupDao().insertWallets(listOf(Wallet(id = 1, name = "Cash")))
            db.backupDao().insertGoals(listOf(LifeGoal(id = 7, title = "Health")))
            db.backupDao().insertHabits(listOf(Habit(id = 3, goalId = 7, name = "Run")))
            val repo = TaskRepository(context, db.taskDao(), db.moneyDao(), db.habitDao(), PrefsRepository(context))
            val t = Task(id = taskId, title = "Running shoes", habitId = 3, costMinor = 300_000)
            db.taskDao().upsertTask(t)

            repo.complete(t)
            repo.complete(t) // a second tap must not record twice
            val txns = db.moneyDao().allTxns().filter { it.costTaskId == taskId }
            assertEquals(1, txns.size)
            assertEquals(TxnType.EXPENSE, txns[0].type)
            assertEquals(300_000L, txns[0].amountMinor)
            assertEquals(7L, txns[0].goalId)

            repo.uncomplete(t)
            assertEquals(0, db.moneyDao().allTxns().count { it.costTaskId == taskId })
        } finally {
            db.close()
        }
    }
}
