package com.hos.app

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hos.app.core.database.AppDatabase
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.HabitRevTriggers
import com.hos.app.core.database.Habit
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.habits.observeStats
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Every habit_entry write bumps that habit's counter, and cached stats follow each change. */
@RunWith(AndroidJUnit4::class)
class HabitRevTest {
    @Test fun writesBumpCounterAndStatsFollow() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) = HabitRevTriggers.create(db)
            })
            .build()
        try {
            val dao = db.habitDao()
            val today = 30_000L
            fun rev(id: Long) = runBlocking { dao.observeRevs().first().firstOrNull { it.habitId == id }?.rev ?: 0L }
            db.backupDao().insertGoals(listOf(LifeGoal(id = 1, title = "Health")))
            db.backupDao().insertHabits(listOf(Habit(id = 1, goalId = 1, name = "Walk"), Habit(id = 2, goalId = 1, name = "Read")))

            dao.upsertEntry(HabitEntry(1, today, EntryValue.YES_MANUAL))
            val afterInsert = rev(1)
            assertTrue(afterInsert > 0)
            assertTrue(dao.observeStats(today).first().first { it.habit.id == 1L }.doneToday)

            dao.upsertEntry(HabitEntry(1, today, EntryValue.NO)) // update path
            assertTrue(rev(1) > afterInsert)
            assertFalse(dao.observeStats(today).first().first { it.habit.id == 1L }.doneToday)
            assertEquals(0L, rev(2)) // other habits untouched

            // Restore inserts with INSERT OR ABORT while the counter row exists: must not fail.
            val beforeBulk = rev(1)
            db.backupDao().insertEntries(listOf(HabitEntry(1, today - 1, EntryValue.YES_MANUAL), HabitEntry(1, today - 2, EntryValue.YES_MANUAL)))
            assertTrue(rev(1) >= beforeBulk + 2)

            val beforeDelete = rev(1)
            dao.deleteEntry(1, today)
            assertTrue(rev(1) > beforeDelete)

            // Deleting a habit cascades to its entries; the triggers must not block that.
            dao.upsertEntry(HabitEntry(2, today, EntryValue.YES_MANUAL))
            dao.deleteHabit(dao.habit(2)!!)
            assertEquals(null, dao.habit(2))
        } finally {
            db.close()
        }
    }
}
