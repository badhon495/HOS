package com.hos.app.feature.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.backup.BackupFile
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.datastore.Keys
import com.hos.app.core.datastore.ThemeMode
import com.hos.app.core.notifications.Reminders
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.MinutePickerDialog
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SwitchRow
import com.hos.app.MainActivity
import com.hos.app.core.security.AppLock
import com.hos.app.ui.ValueRow
import com.hos.app.ui.headingSemantics
import com.hos.app.ui.minTapTarget
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import com.hos.app.ui.theme.supportsDynamicColor
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(app: HosApplication, nav: NavController) {
    val c = HosTheme.colors
    val s by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    var open by rememberSaveable { mutableStateOf("appearance") }
    var dialog by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<BackupFile?>(null) }
    fun <T> set(key: androidx.datastore.preferences.core.Preferences.Key<T>, v: T) = scope.launch { app.prefs.set(key, v) }

    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching { app.backup.exportTo(uri) }
                .onSuccess { app.prefs.set(Keys.lastBackupAt, System.currentTimeMillis()); snackbar?.show("Backup saved") }
                .onFailure { snackbar?.show("Backup failed: ${it.message}") }
        }
    }
    val importJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { app.backup.readFrom(uri) }.onSuccess { pendingRestore = it }.onFailure { snackbar?.show(it.message ?: "Could not read file") }
        }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch { runCatching { app.backup.exportCsv(uri) }.onSuccess { snackbar?.show("CSV exported") }.onFailure { snackbar?.show("Export failed") } }
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Settings")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Section("Appearance", open == "appearance", { open = if (open == "appearance") "" else "appearance" }) {
                ValueRow("Theme", when (s.themeMode) { ThemeMode.SYSTEM -> "System"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark"; ThemeMode.AUTO_TIME -> "By time of day" }, { dialog = "theme" })
                if (s.themeMode == ThemeMode.AUTO_TIME) {
                    ValueRow("Light from", Dates.time(s.autoLightStart), { dialog = "light" })
                    ValueRow("Dark from", Dates.time(s.autoDarkStart), { dialog = "dark" })
                }
                if (supportsDynamicColor()) SwitchRow("Wallpaper colours", s.dynamicColor, { set(Keys.dynamicColor, it) }, "Material You")
                SwitchRow("High contrast", s.highContrast, { set(Keys.highContrast, it) })
                SwitchRow("Stronger borders", s.strongBorders, { set(Keys.strongBorders, it) })
                SwitchRow("Reduce motion", s.reducedMotion, { set(Keys.reducedMotion, it) })
            }
            Section("Money", open == "money", { open = if (open == "money") "" else "money" }) {
                HosTextField(s.currencySymbol, { if (it.isNotBlank()) set(Keys.currencySymbol, it.take(4)) }, "Currency symbol")
                SwitchRow("Symbol after amount", s.symbolAfter, { set(Keys.symbolAfter, it) }, "100 ৳ instead of ৳100")
                SwitchRow("Privacy mode", s.privacyMode, { set(Keys.privacyMode, it) }, "Hide amounts")
                ValueRow("Wallets", "Manage", { nav.navigate(Routes.WALLETS) }, HosIcons.Wallet)
                ValueRow("Categories", "Manage", { nav.navigate(Routes.CATEGORIES) }, HosIcons.Grid)
                ValueRow("Recurring records", "Manage", { nav.navigate(Routes.RECURRING) }, HosIcons.Repeat)
            }
            Section("Habits", open == "habits", { open = if (open == "habits") "" else "habits" }) {
                ValueRow("First day of week", DayOfWeek.of(s.firstDayOfWeek).getDisplayName(TextStyle.FULL, Locale.US), { dialog = "week" })
                SwitchRow("Allow skip days", s.skipEnabled, { set(Keys.skipEnabled, it) }, "Skipped days don't break streaks")
                ValueRow("Life goals", "Manage", { nav.navigate(Routes.GOALS) }, HosIcons.Target)
            }
            Section("Privacy & lock", open == "lock", { open = if (open == "lock") "" else "lock" }) {
                SwitchRow("App lock", s.appLock, { on ->
                    when {
                        !on -> set(Keys.appLock, false)
                        !AppLock.isAvailable(context) -> snackbar?.show("Set a screen lock on your phone first")
                        // Prove the unlock works before turning it on, so nobody locks themselves out.
                        else -> (context as? MainActivity)?.let { act ->
                            AppLock.authenticate(act, "Turn on app lock") { act.markUnlocked(); set(Keys.appLock, true) }
                        }
                    }
                }, "Fingerprint, face or phone PIN to open HOS")
            }
            Section("Notifications", open == "notif", { open = if (open == "notif") "" else "notif" }) {
                if (!Reminders.canPost(context)) {
                    Text("Notifications are off for HOS.", color = c.terra, fontSize = 13.sp)
                    PillButton("Allow notifications", {
                        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }, Modifier.padding(vertical = 8.dp), PillStyle.TONAL)
                }
                SwitchRow("Habit reminders", s.habitReminders, { set(Keys.habitReminders, it) })
                SwitchRow("Task reminders", s.taskReminders, { set(Keys.taskReminders, it) })
                SwitchRow("Budget alerts", s.budgetAlerts, { set(Keys.budgetAlerts, it) })
                SwitchRow("Bill reminders", s.billReminders, { set(Keys.billReminders, it) }, "The day before a recurring expense")
                SwitchRow("Weekly review", s.weeklyReview, {
                    set(Keys.weeklyReview, it)
                    Reminders.scheduleReview(context, s.firstDayOfWeek, it)
                }, "Evening before your week starts")
            }
            Section("Backup & data", open == "data", { open = if (open == "data") "" else "data" },
                description = if (s.lastBackupAt > 0) "Last backup ${Dates.relativeDay(Dates.dayOf(s.lastBackupAt))}" else "Never backed up") {
                PillButton("Export backup (JSON)", { exportJson.launch("hos-backup-${Dates.date(Dates.today())}.json") }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.TONAL)
                PillButton("Restore from backup", { importJson.launch(arrayOf("application/json", "*/*")) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.OUTLINE)
                PillButton("Export CSV (zip)", { exportCsv.launch("hos-export-${Dates.date(Dates.today())}.zip") }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.OUTLINE)
                SwitchRow("Daily auto-backup", s.autoBackup, { set(Keys.autoBackup, it) }, "Keeps 7 days in ${app.backup.autoBackupDir()}")
                PillButton("Delete all data", { dialog = "wipe" }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.TERRA)
            }
            Section("About", open == "about", { open = if (open == "about") "" else "about" }) {
                Text("HOS · budget, habits and tasks in one calm place.\nOffline. No account. No ads. Your data stays on this device.", color = c.dim, fontSize = 13.sp)
                Text("Version ${com.hos.app.BuildConfig.VERSION_NAME}", color = c.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }

    when (dialog) {
        "theme" -> ChoiceDialog("Theme", listOf("System", "Light", "Dark", "By time of day"), s.themeMode.ordinal, { set(Keys.themeMode, ThemeMode.entries[it].name) }, { dialog = null })
        "light" -> MinutePickerDialog(s.autoLightStart, { set(Keys.autoLightStart, it) }, { dialog = null })
        "dark" -> MinutePickerDialog(s.autoDarkStart, { set(Keys.autoDarkStart, it) }, { dialog = null })
        "week" -> {
            val days = listOf(6, 7, 1)
            ChoiceDialog("First day of week", days.map { DayOfWeek.of(it).getDisplayName(TextStyle.FULL, Locale.US) }, days.indexOf(s.firstDayOfWeek),
                { set(Keys.firstDayOfWeek, days[it]); Reminders.scheduleReview(context, days[it], s.weeklyReview) }, { dialog = null })
        }
        "wipe" -> ConfirmDialog("Delete everything?", "All wallets, records, goals, habits and tasks are erased. Export a backup first. This can't be undone.", "Delete all", {
            dialog = "wipe2"
        }, { if (dialog == "wipe") dialog = null })
        "wipe2" -> ConfirmDialog("Are you sure?", "Last chance — this permanently erases all data.", "Erase", {
            scope.launch { app.backup.wipe(); app.database.moneyDao().insertCategories(com.hos.app.core.database.Seed.categories); app.database.taskDao().insertLists(com.hos.app.core.database.Seed.lists); snackbar?.show("All data deleted") }
        }, { dialog = null })
    }
    pendingRestore?.let { b ->
        ConfirmDialog(
            "Restore backup?",
            "From ${Dates.shortDate(Dates.dayOf(b.createdAt))}: ${b.txns.size} records, ${b.goals.size} goals, ${b.habits.size} habits, ${b.tasks.size} tasks. This replaces all current data.",
            "Restore",
            { scope.launch { runCatching { app.backup.restore(b); app.rescheduleAll() }.onSuccess { snackbar?.show("Backup restored") }.onFailure { snackbar?.show("Restore failed — nothing changed") } } },
            { pendingRestore = null },
        )
    }
}

/** dhikr's SettingsSection accordion card. */
@Composable
private fun Section(title: String, expanded: Boolean, onToggle: () -> Unit, description: String? = null, content: @Composable () -> Unit) {
    val c = HosTheme.colors
    Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(ListRowShape).background(c.card).border(1.dp, c.line, ListRowShape)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = title, onClick = onToggle).minTapTarget().padding(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.headingSemantics())
                if (description != null) Text(description, fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(top = 2.dp))
            }
            Icon(if (expanded) HosIcons.ChevronLeft else HosIcons.ChevronRight, null, tint = c.faint)
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
        }
    }
}
