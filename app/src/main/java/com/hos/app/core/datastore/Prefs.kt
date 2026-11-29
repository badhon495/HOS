package com.hos.app.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK, AUTO_TIME }

const val DEFAULT_AUTO_LIGHT_START = 6 * 60
const val DEFAULT_AUTO_DARK_START = 19 * 60

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val strongBorders: Boolean = true,
    val highContrast: Boolean = false,
    val reducedMotion: Boolean = false,
    val autoLightStart: Int = DEFAULT_AUTO_LIGHT_START,
    val autoDarkStart: Int = DEFAULT_AUTO_DARK_START,
    val hasSeenOnboarding: Boolean? = null, // null = not loaded yet
    val currencySymbol: String = "৳",
    val symbolAfter: Boolean = false,
    val privacyMode: Boolean = false,
    val hideBalance: Boolean = false, // Home's eye toggle; privacyMode hides every amount
    val firstDayOfWeek: Int = 6, // java.time DayOfWeek value; 6 = Saturday
    val skipEnabled: Boolean = true,
    val habitReminders: Boolean = true,
    val taskReminders: Boolean = true,
    val budgetAlerts: Boolean = true,
    val autoBackup: Boolean = true,
    val lastBackupAt: Long = 0L,
    val appLock: Boolean = false,
    val billReminders: Boolean = true,
    val weeklyReview: Boolean = true,
    /** Running focus timer: task id (0 = none) and start time. */
    val focusTaskId: Long = 0L,
    val focusStartedAt: Long = 0L,
    /** Day of month money periods start (1 = calendar months; e.g. 25 for payday). */
    val monthStartDay: Int = 1,
    /** Day plan: the day it is for, and the chosen task / habit ids (comma separated). */
    val planDay: Long = 0L,
    val planTasks: String = "",
    val planHabits: String = "",
    val planReminder: Boolean = true,
    val planReminderMinute: Int = 21 * 60,
    val morningSummary: Boolean = true,
    val morningSummaryMinute: Int = 8 * 60,
    /** Fun money: completing a task moves [funPerTaskMinor] between two wallets. */
    val funReward: Boolean = false,
    val funPerTaskMinor: Long = 0L,
    val funFromWalletId: Long = 0L,
    val funToWalletId: Long = 0L,
    val funOnlyPlanned: Boolean = true,
    /** Home card keys in display order, and hidden ones (comma separated); see HomeCard. */
    val checkinReminder: Boolean = true,
    val checkinMinute: Int = 21 * 60 + 30,
    /** Auto-backup folder (SAF tree URI; empty = app storage) and its password sealed by [com.hos.app.core.backup.KeystoreBox]. */
    /** Optional Gemini helper for quick add: on/off, the user's key (sealed by KeystoreBox) and model name. */
    /** Prayer-time reminders: place, calculation method and Asr school. */
    val prayerCity: String = "Dhaka",
    val prayerLat: Double = 23.8103,
    val prayerLon: Double = 90.4125,
    val prayerMethod: String = "KARACHI",
    val prayerHanafi: Boolean = true,
    /** Evening nudge for habits still undone (with a reminder) at [habitNudgeMinute]. */
    val habitNudge: Boolean = true,
    val habitNudgeMinute: Int = 20 * 60,
    val geminiCoach: Boolean = false,
    val geminiOn: Boolean = false,
    val geminiKeySealed: String = "",
    val geminiModel: String = "",
    val backupTreeUri: String = "",
    val backupPasswordSealed: String = "",
    /** Google Drive backup: signed-in account ("" = off), cached file id, daily upload on/off, last success. */
    val driveAccount: String = "",
    val driveFileId: String = "",
    val driveAuto: Boolean = true,
    val lastDriveBackupAt: Long = 0L,
    val homeOrder: String = "",
    val homeHidden: String = "",
    /** Features switched off (comma separated [Feature] keys). */
    val disabledFeatures: String = "",
) {
    fun on(f: Feature): Boolean = f.key !in disabledFeatures.split(',')
}

/** Optional parts of the app that can be switched off in Settings. */
enum class Feature(val key: String, val title: String, val description: String) {
    DEBTS("debts", "Debts", "Money lent and borrowed, friend shares in splits"),
    FAVORITES("favorites", "Favourites", "One-tap saved records"),
    FORECAST("forecast", "Safe to spend", "Daily amount and payday forecast on Home"),
    CHECKIN("checkin", "Daily check-in", "Mood and a note each day, evening reminder"),
    PLAN("plan", "Day plan", "Pick tomorrow's top tasks and habits, evening reminder"),
    ROUTINES("routines", "Routines", "Reusable checklists in Tasks"),
    FUN_MONEY("fun", "Fun money", "Finishing tasks moves money into a fun wallet"),
}

private val Context.dataStore by preferencesDataStore("settings")

object Keys {
    val themeMode = stringPreferencesKey("theme_mode")
    val dynamicColor = booleanPreferencesKey("dynamic_color")
    val strongBorders = booleanPreferencesKey("strong_borders")
    val highContrast = booleanPreferencesKey("high_contrast")
    val reducedMotion = booleanPreferencesKey("reduced_motion")
    val autoLightStart = intPreferencesKey("auto_light_start")
    val autoDarkStart = intPreferencesKey("auto_dark_start")
    val hasSeenOnboarding = booleanPreferencesKey("has_seen_onboarding")
    val currencySymbol = stringPreferencesKey("currency_symbol")
    val symbolAfter = booleanPreferencesKey("symbol_after")
    val privacyMode = booleanPreferencesKey("privacy_mode")
    val hideBalance = booleanPreferencesKey("hide_balance")
    val firstDayOfWeek = intPreferencesKey("first_day_of_week")
    val skipEnabled = booleanPreferencesKey("skip_enabled")
    val habitReminders = booleanPreferencesKey("habit_reminders")
    val taskReminders = booleanPreferencesKey("task_reminders")
    val budgetAlerts = booleanPreferencesKey("budget_alerts")
    val autoBackup = booleanPreferencesKey("auto_backup")
    val lastBackupAt = longPreferencesKey("last_backup_at")
    val appLock = booleanPreferencesKey("app_lock")
    val billReminders = booleanPreferencesKey("bill_reminders")
    val weeklyReview = booleanPreferencesKey("weekly_review")
    val focusTaskId = longPreferencesKey("focus_task_id")
    val focusStartedAt = longPreferencesKey("focus_started_at")
    val monthStartDay = intPreferencesKey("month_start_day")
    val planDay = longPreferencesKey("plan_day")
    val planTasks = stringPreferencesKey("plan_tasks")
    val planHabits = stringPreferencesKey("plan_habits")
    val planReminder = booleanPreferencesKey("plan_reminder")
    val planReminderMinute = intPreferencesKey("plan_reminder_minute")
    val morningSummary = booleanPreferencesKey("morning_summary")
    val morningSummaryMinute = intPreferencesKey("morning_summary_minute")
    val funReward = booleanPreferencesKey("fun_reward")
    val funPerTaskMinor = longPreferencesKey("fun_per_task")
    val funFromWalletId = longPreferencesKey("fun_from_wallet")
    val funToWalletId = longPreferencesKey("fun_to_wallet")
    val funOnlyPlanned = booleanPreferencesKey("fun_only_planned")
    val homeOrder = stringPreferencesKey("home_order")
    val backupTreeUri = stringPreferencesKey("backup_tree_uri")
    val geminiOn = booleanPreferencesKey("gemini_on")
    val geminiCoach = booleanPreferencesKey("gemini_coach")
    val prayerCity = stringPreferencesKey("prayer_city")
    val prayerLat = stringPreferencesKey("prayer_lat")
    val prayerLon = stringPreferencesKey("prayer_lon")
    val prayerMethod = stringPreferencesKey("prayer_method")
    val prayerHanafi = booleanPreferencesKey("prayer_hanafi")
    val habitNudge = booleanPreferencesKey("habit_nudge")
    val habitNudgeMinute = intPreferencesKey("habit_nudge_minute")
    val geminiKeySealed = stringPreferencesKey("gemini_key_sealed")
    val geminiModel = stringPreferencesKey("gemini_model")
    val backupPasswordSealed = stringPreferencesKey("backup_password_sealed")
    val driveAccount = stringPreferencesKey("drive_account")
    val driveFileId = stringPreferencesKey("drive_file_id")
    val driveAuto = booleanPreferencesKey("drive_auto")
    val lastDriveBackupAt = longPreferencesKey("last_drive_backup_at")
    val checkinReminder = booleanPreferencesKey("checkin_reminder")
    val checkinMinute = intPreferencesKey("checkin_minute")
    val homeHidden = stringPreferencesKey("home_hidden")
    val disabledFeatures = stringPreferencesKey("disabled_features")
}

class PrefsRepository(private val context: Context) {

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            themeMode = p[Keys.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            dynamicColor = p[Keys.dynamicColor] ?: d.dynamicColor,
            strongBorders = p[Keys.strongBorders] ?: d.strongBorders,
            highContrast = p[Keys.highContrast] ?: d.highContrast,
            reducedMotion = p[Keys.reducedMotion] ?: d.reducedMotion,
            autoLightStart = p[Keys.autoLightStart] ?: d.autoLightStart,
            autoDarkStart = p[Keys.autoDarkStart] ?: d.autoDarkStart,
            hasSeenOnboarding = p[Keys.hasSeenOnboarding] ?: false,
            currencySymbol = p[Keys.currencySymbol] ?: d.currencySymbol,
            symbolAfter = p[Keys.symbolAfter] ?: d.symbolAfter,
            privacyMode = p[Keys.privacyMode] ?: d.privacyMode,
            hideBalance = p[Keys.hideBalance] ?: d.hideBalance,
            firstDayOfWeek = p[Keys.firstDayOfWeek] ?: d.firstDayOfWeek,
            skipEnabled = p[Keys.skipEnabled] ?: d.skipEnabled,
            habitReminders = p[Keys.habitReminders] ?: d.habitReminders,
            taskReminders = p[Keys.taskReminders] ?: d.taskReminders,
            budgetAlerts = p[Keys.budgetAlerts] ?: d.budgetAlerts,
            autoBackup = p[Keys.autoBackup] ?: d.autoBackup,
            lastBackupAt = p[Keys.lastBackupAt] ?: d.lastBackupAt,
            appLock = p[Keys.appLock] ?: d.appLock,
            billReminders = p[Keys.billReminders] ?: d.billReminders,
            weeklyReview = p[Keys.weeklyReview] ?: d.weeklyReview,
            focusTaskId = p[Keys.focusTaskId] ?: d.focusTaskId,
            focusStartedAt = p[Keys.focusStartedAt] ?: d.focusStartedAt,
            monthStartDay = p[Keys.monthStartDay] ?: d.monthStartDay,
            planDay = p[Keys.planDay] ?: d.planDay,
            planTasks = p[Keys.planTasks] ?: d.planTasks,
            planHabits = p[Keys.planHabits] ?: d.planHabits,
            planReminder = p[Keys.planReminder] ?: d.planReminder,
            planReminderMinute = p[Keys.planReminderMinute] ?: d.planReminderMinute,
            morningSummary = p[Keys.morningSummary] ?: d.morningSummary,
            morningSummaryMinute = p[Keys.morningSummaryMinute] ?: d.morningSummaryMinute,
            funReward = p[Keys.funReward] ?: d.funReward,
            funPerTaskMinor = p[Keys.funPerTaskMinor] ?: d.funPerTaskMinor,
            funFromWalletId = p[Keys.funFromWalletId] ?: d.funFromWalletId,
            funToWalletId = p[Keys.funToWalletId] ?: d.funToWalletId,
            funOnlyPlanned = p[Keys.funOnlyPlanned] ?: d.funOnlyPlanned,
            homeOrder = p[Keys.homeOrder] ?: d.homeOrder,
            backupTreeUri = p[Keys.backupTreeUri] ?: d.backupTreeUri,
            geminiOn = p[Keys.geminiOn] ?: d.geminiOn,
            geminiCoach = p[Keys.geminiCoach] ?: d.geminiCoach,
            prayerCity = p[Keys.prayerCity] ?: d.prayerCity,
            prayerLat = p[Keys.prayerLat]?.toDoubleOrNull() ?: d.prayerLat,
            prayerLon = p[Keys.prayerLon]?.toDoubleOrNull() ?: d.prayerLon,
            prayerMethod = p[Keys.prayerMethod] ?: d.prayerMethod,
            prayerHanafi = p[Keys.prayerHanafi] ?: d.prayerHanafi,
            habitNudge = p[Keys.habitNudge] ?: d.habitNudge,
            habitNudgeMinute = p[Keys.habitNudgeMinute] ?: d.habitNudgeMinute,
            geminiKeySealed = p[Keys.geminiKeySealed] ?: d.geminiKeySealed,
            geminiModel = p[Keys.geminiModel] ?: d.geminiModel,
            backupPasswordSealed = p[Keys.backupPasswordSealed] ?: d.backupPasswordSealed,
            driveAccount = p[Keys.driveAccount] ?: d.driveAccount,
            driveFileId = p[Keys.driveFileId] ?: d.driveFileId,
            driveAuto = p[Keys.driveAuto] ?: d.driveAuto,
            lastDriveBackupAt = p[Keys.lastDriveBackupAt] ?: d.lastDriveBackupAt,
            checkinReminder = p[Keys.checkinReminder] ?: d.checkinReminder,
            checkinMinute = p[Keys.checkinMinute] ?: d.checkinMinute,
            homeHidden = p[Keys.homeHidden] ?: d.homeHidden,
            disabledFeatures = p[Keys.disabledFeatures] ?: d.disabledFeatures,
        )
    }.distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    suspend fun savePlan(day: Long, tasks: List<Long>, habits: List<Long>) = context.dataStore.edit {
        it[Keys.planDay] = day; it[Keys.planTasks] = tasks.joinToString(","); it[Keys.planHabits] = habits.joinToString(",")
    }

    suspend fun startFocus(taskId: Long, at: Long) = context.dataStore.edit { it[Keys.focusTaskId] = taskId; it[Keys.focusStartedAt] = at }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.dataStore.edit { it[key] = value }
    }
}
