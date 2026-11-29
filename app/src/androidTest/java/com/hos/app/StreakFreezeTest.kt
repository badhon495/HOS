package com.hos.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hos.app.core.database.AppDatabase
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.HabitRepository
import com.hos.app.core.database.LifeGoal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** A 7+ day streak earns a freeze; a missed day after it spends the freeze as a skip and keeps the streak. */
@RunWith(AndroidJUnit4::class)
class StreakFreezeTest {
    @Test fun freezeEarnedAndSpent() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val today = 30_000L
            val id = 900_001L
            db.backupDao().insertGoals(listOf(LifeGoal(id = 1, title = "Health")))
            db.backupDao().insertHabits(listOf(Habit(id = id, goalId = 1, name = "Walk")))
            // Done for 8 days up to two days ago; yesterday missed (no entry).
            db.backupDao().insertEntries((today - 9..today - 2).map { HabitEntry(id, it, EntryValue.YES_MANUAL) })
            val repo = HabitRepository(context, db.habitDao(), db.moneyDao())
            // First run (as of the day before yesterday's miss is known): earns one.
            repo.applyFreezes(today - 1)
            assertEquals(1, db.habitDao().habit(id)!!.freezes)
            repo.applyFreezes(today)
            assertEquals(EntryValue.SKIP, db.habitDao().entry(id, today - 1)?.value)
            assertEquals(0, db.habitDao().habit(id)!!.freezes)
            // No second freeze to spend: the next missed day stays missed.
            repo.applyFreezes(today + 2)
            assertNull(db.habitDao().entry(id, today + 1))
        } finally {
            db.close()
        }
    }
}
