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
    ],
    version = 11,
    // Added columns (with defaults) and the debt table: Room generates these.
    // 3: favourites table; split, habit-reward and rollover columns.
    // 4: day_note table (daily check-in); habit.afterHabitId (stacking). 5: routine table; debt.paidMinor.
    // 6: txn.goalId/costTaskId/rewardTaskId, budget.goalId, task cost columns. 7: habit auto-tracking columns.
    // 8: quit + challenge tables; habit time-of-day/prayer/freezes; entry time; list deadline; task blockedBy/someday.
    // 9: task.startEpochDay.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11)],
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun moneyDao(): MoneyDao
    abstract fun habitDao(): HabitDao
    abstract fun taskDao(): TaskDao
    abstract fun backupDao(): BackupDao
}
