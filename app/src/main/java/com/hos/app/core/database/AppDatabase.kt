package com.hos.app.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Holds irreplaceable user data: every schema bump needs a hand-written
 * Migration or AutoMigration (never fallbackToDestructiveMigration). Schemas are exported to
 * app/schemas for migration tests.
 */
@Database(
    entities = [
        Wallet::class, Category::class, Txn::class, RecurringTxn::class, Budget::class,
        LifeGoal::class, Habit::class, HabitEntry::class, TaskList::class, Task::class, Debt::class, Favorite::class, DayNote::class, Routine::class, Quit::class, QuitEvent::class, Challenge::class,
        HabitRev::class,
    ],
    version = 12,
    // Added columns (with defaults) and the debt table: Room generates these.
    // 3: favourites table; split, habit-reward and rollover columns.
    // 4: day_note table (daily check-in); habit.afterHabitId (stacking). 5: routine table; debt.paidMinor.
    // 6: txn.goalId/costTaskId/rewardTaskId, budget.goalId, task cost columns. 7: habit auto-tracking columns.
    // 8: quit + challenge tables; habit time-of-day/prayer/freezes; entry time; list deadline; task blockedBy/someday.
    // 9: task.startEpochDay. 12: habit_rev table (derived change counters; triggers in HabitRevTriggers).
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12)],
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun moneyDao(): MoneyDao
    abstract fun habitDao(): HabitDao
    abstract fun taskDao(): TaskDao
    abstract fun backupDao(): BackupDao
}

/**
 * Triggers that bump [HabitRev] on any habit_entry insert, update or delete, whichever code path wrote it
 * (ticks, restore, habit delete cascade, freezes, auto-rules). Created on every open (IF NOT EXISTS), so fresh
 * installs and upgraded databases both get them.
 *
 * No conflict clauses inside: SQLite applies the outer statement's policy to trigger bodies, so an
 * `INSERT OR IGNORE` here becomes ABORT under Room's `@Insert` (restore) and fails the whole write.
 * Insert-if-missing via NOT EXISTS can't conflict. (UPSERT would need SQLite 3.24, API 30.)
 */
object HabitRevTriggers {
    private fun bump(id: String) =
        "INSERT INTO habit_rev(habitId, rev) SELECT $id, 0 WHERE NOT EXISTS (SELECT 1 FROM habit_rev WHERE habitId = $id); " +
            "UPDATE habit_rev SET rev = rev + 1 WHERE habitId = $id;"

    fun create(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        // First versions used INSERT OR IGNORE (see above); never shipped, but drop them wherever they exist.
        for (old in listOf("habit_rev_insert", "habit_rev_update", "habit_rev_delete")) db.execSQL("DROP TRIGGER IF EXISTS $old")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS habit_rev_insert_v2 AFTER INSERT ON habit_entry BEGIN ${bump("NEW.habitId")} END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS habit_rev_update_v2 AFTER UPDATE ON habit_entry BEGIN ${bump("NEW.habitId")} ${bump("OLD.habitId")} END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS habit_rev_delete_v2 AFTER DELETE ON habit_entry BEGIN ${bump("OLD.habitId")} END")
    }
}
