package com.hos.app

import android.app.Application
import androidx.room.Room
import com.hos.app.core.backup.BackupRepository
import com.hos.app.core.database.ALL_MIGRATIONS
import com.hos.app.core.database.AppDatabase
import com.hos.app.core.database.HabitRepository
import com.hos.app.core.database.MoneyRepository
import com.hos.app.core.database.Seed
import com.hos.app.core.database.TaskRepository
import com.hos.app.core.datastore.Keys
import com.hos.app.core.datastore.PrefsRepository
import com.hos.app.core.money.Receipts
import com.hos.app.core.notifications.Reminders
import com.hos.app.core.widgets.refreshWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val STARTUP_DEFER_MS = 3_000L

class HosApplication : Application() {

    /** Outlives every ViewModel: writes that must finish after a screen closes. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // No fallbackToDestructiveMigration: this DB holds user data that can't be rebuilt.
    val database: AppDatabase by lazy {
        Room.databaseBuilder(applicationContext, AppDatabase::class.java, "hos.db")
            .addMigrations(*ALL_MIGRATIONS)
            .build()
    }
    val prefs by lazy { PrefsRepository(this) }
    val money by lazy { MoneyRepository(this, database.moneyDao(), prefs) }
    val habits by lazy { HabitRepository(this, database.habitDao(), database.moneyDao()) }
    val tasks by lazy { TaskRepository(this, database.taskDao()) }
    val backup by lazy { BackupRepository(this, database) }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) enableStrictMode()
        Reminders.ensureChannels(this)
        applicationScope.launch(Dispatchers.IO) {
            if (database.moneyDao().categoryCount() == 0) database.moneyDao().insertCategories(Seed.categories)
            if (database.taskDao().listCount() == 0) database.taskDao().insertLists(Seed.lists)
            money.generateRecurring()
            // Housekeeping waits until the first screen has drawn, so it doesn't compete with startup.
            delay(STARTUP_DEFER_MS)
            rescheduleDaily()
            money.checkBudgetAlerts()
            runAutoBackupIfDue()
            Receipts.cleanup(this@HosApplication, database.moneyDao().photoPaths())
        }
        applicationScope.launch {
            delay(STARTUP_DEFER_MS)
            refreshWidgets(this@HosApplication)
        }
    }

    suspend fun rescheduleAll() {
        database.habitDao().habitsWithReminders().forEach { Reminders.scheduleHabit(this, it) }
        database.taskDao().pendingReminders(System.currentTimeMillis()).forEach { Reminders.scheduleTask(this, it) }
        rescheduleDaily()
    }

    private suspend fun rescheduleDaily() {
        money.scheduleBills()
        money.scheduleDebts()
        val s = prefs.current()
        Reminders.scheduleReview(this, s.firstDayOfWeek, s.weeklyReview)
        Reminders.scheduleDaily(this, Reminders.ACTION_PLAN, Reminders.PLAN_CODE, s.planReminderMinute, s.planReminder)
        Reminders.scheduleDaily(this, Reminders.ACTION_MORNING, Reminders.MORNING_CODE, s.morningSummaryMinute, s.morningSummary)
    }

    private suspend fun runAutoBackupIfDue() {
        val s = prefs.current()
        if (!s.autoBackup || System.currentTimeMillis() - s.lastBackupAt < 24 * 3_600_000L) return
        runCatching { backup.autoBackup() }.onSuccess { prefs.set(Keys.lastBackupAt, System.currentTimeMillis()) }
    }

    private fun enableStrictMode() {
        android.os.StrictMode.setThreadPolicy(
            android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build(),
        )
        android.os.StrictMode.setVmPolicy(
            android.os.StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectLeakedSqlLiteObjects().penaltyLog().build(),
        )
    }
}
