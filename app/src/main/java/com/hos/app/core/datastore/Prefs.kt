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
    val autoBackup: Boolean = false,
    val lastBackupAt: Long = 0L,
    val appLock: Boolean = false,
    val billReminders: Boolean = true,
    val weeklyReview: Boolean = true,
    /** Running focus timer: task id (0 = none) and start time. */
    val focusTaskId: Long = 0L,
    val focusStartedAt: Long = 0L,
    /** Day of month money periods start (1 = calendar months; e.g. 25 for payday). */
    val monthStartDay: Int = 1,
    /** Suggest records from bank / mobile-money SMS. */
    val smsSuggest: Boolean = false,
    /** Day plan: the day it is for, and the chosen task / habit ids (comma separated). */
    val planDay: Long = 0L,
    val planTasks: String = "",
    val planHabits: String = "",
    val planReminder: Boolean = true,
    val planReminderMinute: Int = 21 * 60,
    val morningSummary: Boolean = true,
    val morningSummaryMinute: Int = 8 * 60,
)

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
    val smsSuggest = booleanPreferencesKey("sms_suggest")
    val planDay = longPreferencesKey("plan_day")
    val planTasks = stringPreferencesKey("plan_tasks")
    val planHabits = stringPreferencesKey("plan_habits")
    val planReminder = booleanPreferencesKey("plan_reminder")
    val planReminderMinute = intPreferencesKey("plan_reminder_minute")
    val morningSummary = booleanPreferencesKey("morning_summary")
    val morningSummaryMinute = intPreferencesKey("morning_summary_minute")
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
            smsSuggest = p[Keys.smsSuggest] ?: d.smsSuggest,
            planDay = p[Keys.planDay] ?: d.planDay,
            planTasks = p[Keys.planTasks] ?: d.planTasks,
            planHabits = p[Keys.planHabits] ?: d.planHabits,
            planReminder = p[Keys.planReminder] ?: d.planReminder,
            planReminderMinute = p[Keys.planReminderMinute] ?: d.planReminderMinute,
            morningSummary = p[Keys.morningSummary] ?: d.morningSummary,
            morningSummaryMinute = p[Keys.morningSummaryMinute] ?: d.morningSummaryMinute,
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
