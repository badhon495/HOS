package com.hos.app

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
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
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val STARTUP_DEFER_MS = 3_000L

class HosApplication : Application() {

    /** Outlives every ViewModel: writes that must finish after a screen closes. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // No fallbackToDestructiveMigration: this DB holds user data that can't be rebuilt.
    val database: AppDatabase by lazy {
        Room.databaseBuilder(applicationContext, AppDatabase::class.java, "hos.db")
            .addMigrations(*ALL_MIGRATIONS)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) = com.hos.app.core.database.HabitRevTriggers.create(db)
            })
            .build()
    }
    val prefs by lazy { PrefsRepository(this) }
    val money by lazy { MoneyRepository(this, database.moneyDao(), prefs) }
    val habits by lazy { HabitRepository(this, database.habitDao(), database.moneyDao()) }
    val tasks by lazy { TaskRepository(this, database.taskDao(), database.moneyDao(), database.habitDao(), prefs) }
    val backup by lazy { BackupRepository(this, database) }

    override fun onCreate() {
        super.onCreate()
        // Before anything touches `database`: Room migrates on first open.
        com.hos.app.core.backup.PreUpdateSnapshot.run(getDatabasePath("hos.db"), com.hos.app.core.backup.PreUpdateSnapshot.root(this), BuildConfig.VERSION_CODE)
        if (BuildConfig.DEBUG) enableStrictMode()
        Reminders.ensureChannels(this)
        applicationScope.launch(Dispatchers.IO) {
            if (database.moneyDao().categoryCount() == 0) database.moneyDao().insertCategories(Seed.categories)
            if (database.taskDao().listCount() == 0) database.taskDao().insertLists(Seed.lists)
            money.generateRecurring()
            // Housekeeping waits until the first screen has drawn, so it doesn't compete with startup.
            delay(STARTUP_DEFER_MS)
            runCatching { habits.applyFreezes(com.hos.app.core.time.Dates.today()) }
            rescheduleDaily()
            money.checkBudgetAlerts()
            runAutoBackupIfDue()
            Receipts.cleanup(this@HosApplication, database.moneyDao().photoPaths())
        }
        applicationScope.launch {
            delay(STARTUP_DEFER_MS)
            refreshWidgets(this@HosApplication)
        }
        // Prayer-time reminders follow the place and method chosen in Settings.
        applicationScope.launch(Dispatchers.IO) {
            prefs.settings.map { s ->
                Reminders.PrayerConfig(s.prayerLat, s.prayerLon,
                    runCatching { com.hos.app.core.prayer.PrayerMethod.valueOf(s.prayerMethod) }.getOrDefault(com.hos.app.core.prayer.PrayerMethod.KARACHI), s.prayerHanafi)
            }.distinctUntilChanged().collect { cfg ->
                val changed = Reminders.prayerConfig != cfg
                Reminders.prayerConfig = cfg
                if (changed) database.habitDao().prayerHabits().forEach { Reminders.scheduleHabit(this@HosApplication, it) }
            }
        }
        // Auto-tracked habits follow money records: re-check after any change to records or habits.
        applicationScope.launch(Dispatchers.IO) {
            delay(STARTUP_DEFER_MS)
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            database.invalidationTracker.createFlow("txn", "habit", "wallet").debounce(1_500).collect {
                runCatching { com.hos.app.core.habits.AutoRule.sync(habits, database.moneyDao()) }
            }
        }
    }

    suspend fun rescheduleAll() {
        database.habitDao().habitsWithReminders().forEach { Reminders.scheduleHabit(this, it) }
        database.taskDao().pendingReminders(System.currentTimeMillis()).forEach { Reminders.scheduleTask(this, it) }
        database.backupDao().quits().forEach { Reminders.scheduleQuit(this, it) }
        rescheduleDaily()
    }

    private suspend fun rescheduleDaily() {
        money.scheduleBills()
        money.scheduleDebts()
        val s = prefs.current()
        Reminders.scheduleReview(this, s.firstDayOfWeek, s.weeklyReview)
        Reminders.scheduleDaily(this, Reminders.ACTION_PLAN, Reminders.PLAN_CODE, s.planReminderMinute, s.planReminder)
        Reminders.scheduleDaily(this, Reminders.ACTION_MORNING, Reminders.MORNING_CODE, s.morningSummaryMinute, s.morningSummary)
        Reminders.scheduleDaily(this, Reminders.ACTION_CHECKIN, Reminders.CHECKIN_CODE, s.checkinMinute, s.checkinReminder)
        Reminders.scheduleDaily(this, Reminders.ACTION_HABIT_NUDGE, Reminders.HABIT_NUDGE_CODE, s.habitNudgeMinute, s.habitNudge)
    }

    /** Daily backup; called at startup and whenever the app goes to the background, so a long-lived process still backs up. */
    suspend fun runAutoBackupIfDue() {
        val s = prefs.current()
        if (!s.autoBackup || System.currentTimeMillis() - s.lastBackupAt < 24 * 3_600_000L) return
        runCatching { runAutoBackup() }.onSuccess { prefs.set(Keys.lastBackupAt, System.currentTimeMillis()) }
    }

    private suspend fun backupPassword(): CharArray? = prefs.current().backupPasswordSealed.takeIf { it.isNotEmpty() }?.let {
        com.hos.app.core.backup.KeystoreBox.open(it) ?: error("Set the backup password again in Settings")
    }

    /**
     * Uploads the current data to Google Drive, replacing the previous upload (Drive keeps older revisions).
     * [context] is the activity when the person taps a button, so a consent screen can follow
     * ([com.hos.app.core.backup.Drive.NeedsConsent]); the app context in the background.
     */
    suspend fun driveBackup(context: android.content.Context) {
        val s = prefs.current()
        require(s.driveAccount.isNotEmpty()) { "Sign in to Google Drive first" }
        val password = backupPassword()
        val bytes = try { backup.currentBytes(password) } finally { password?.fill(' ') } ?: error("Nothing to back up yet")
        val drive = com.hos.app.core.backup.Drive
        val token = drive.token(context, s.driveAccount)
        val id = try {
            drive.upload(token, s.driveFileId.ifEmpty { null } ?: drive.findFile(token), bytes)
        } catch (e: com.hos.app.core.backup.Drive.HttpError) {
            // The cached file was deleted on Drive: look it up again by name, or create a new one.
            if (e.code != 404 || s.driveFileId.isEmpty()) throw e
            drive.upload(token, drive.findFile(token), bytes)
        }
        prefs.set(Keys.driveFileId, id)
        prefs.set(Keys.lastDriveBackupAt, System.currentTimeMillis())
    }

    /** The backup file from Google Drive, or null when there is none. */
    suspend fun driveDownload(context: android.content.Context): ByteArray? {
        val s = prefs.current()
        val drive = com.hos.app.core.backup.Drive
        val token = drive.token(context, s.driveAccount)
        val cached = s.driveFileId.ifEmpty { null }
        val id = cached ?: drive.findFile(token) ?: return null
        return try {
            drive.download(token, id)
        } catch (e: com.hos.app.core.backup.Drive.HttpError) {
            if (e.code != 404 || cached == null) throw e
            drive.findFile(token)?.let { drive.download(token, it) }
        }
    }

    /** Always to app storage, and also to the chosen folder and Google Drive when set up. */
    suspend fun runAutoBackup() {
        // A failing phone copy (e.g. storage full) must not stop the folder copy.
        val local = runCatching { backup.autoBackup() }
        val s = prefs.current()
        // Drive failures (offline, consent revoked) stay quiet here; Settings shows when the last Drive backup ran.
        if (s.driveAccount.isNotEmpty() && s.driveAuto) runCatching { driveBackup(this) }
        if (s.backupTreeUri.isEmpty()) return local.getOrThrow()
        // After a phone restore the Keystore key is gone: fail rather than write the folder copy unencrypted.
        val password = s.backupPasswordSealed.takeIf { it.isNotEmpty() }?.let {
            com.hos.app.core.backup.KeystoreBox.open(it) ?: error("Set the auto-backup password again in Settings")
        }
        try {
            backup.autoBackupToTree(android.net.Uri.parse(s.backupTreeUri), password)
        } finally {
            password?.fill(' ')
        }
        local.getOrThrow()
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
