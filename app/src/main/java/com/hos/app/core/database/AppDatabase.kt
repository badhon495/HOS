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
        LifeGoal::class, Habit::class, HabitEntry::class, TaskList::class, Task::class, Debt::class,
    ],
    version = 2,
    // Added columns (with defaults) and the debt table: Room generates these.
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun moneyDao(): MoneyDao
    abstract fun habitDao(): HabitDao
    abstract fun taskDao(): TaskDao
    abstract fun backupDao(): BackupDao
}
