package com.hos.app.feature.settings

import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.rotate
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
import com.hos.app.ui.CurrencyPicker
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
import com.hos.app.ui.PasswordDialog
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
    var localCopies by remember { mutableStateOf<List<com.hos.app.core.backup.BackupRepository.LocalCopy>?>(null) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    val walletRows by remember { app.database.moneyDao().observeWalletBalances() }.collectAsStateWithLifecycle(emptyList())
    val wallets = walletRows.map { it.wallet }.filter { !it.isArchived }
    var funText by remember { mutableStateOf("") }
    LaunchedEffect(s.funPerTaskMinor) { if (funText.isEmpty() && s.funPerTaskMinor > 0) funText = com.hos.app.core.money.Money.toInput(s.funPerTaskMinor) }
    var lockedFile by remember { mutableStateOf<ByteArray?>(null) }
    fun <T> set(key: androidx.datastore.preferences.core.Preferences.Key<T>, v: T) = scope.launch { app.prefs.set(key, v) }

    val onExportUri = { uri: android.net.Uri? ->
        if (uri == null) { exportPassword?.fill(' '); exportPassword = null }
        else scope.launch {
            runCatching { app.backup.exportTo(uri, exportPassword) }.also { exportPassword?.fill(' '); exportPassword = null }
                .onSuccess { app.prefs.set(Keys.lastBackupAt, System.currentTimeMillis()); snackbar?.show("Backup saved") }
                .onFailure { snackbar?.show("Backup failed: ${it.message}") }
        }
        Unit
    }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), onExportUri)
    val exportLocked = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), onExportUri)
    val importJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val bytes = app.backup.readBytes(uri)
                if (com.hos.app.core.backup.BackupCrypto.isEncrypted(bytes)) lockedFile = bytes else pendingRestore = app.backup.decodeBytes(bytes)
            }.onFailure { snackbar?.show(it.message ?: "Could not read file") }
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            set(Keys.backupTreeUri, uri.toString())
            set(Keys.autoBackup, true)
        }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch { runCatching { app.backup.exportCsv(uri) }.onSuccess { snackbar?.show("CSV exported") }.onFailure { snackbar?.show("Export failed") } }
    }
    // Google Drive: the action waiting on the consent screen, retried once the person approves.
    var driveBusy by remember { mutableStateOf(false) }
    var drivePending by rememberSaveable { mutableStateOf<String?>(null) }
    var driveAction: (String) -> Unit = {}
    val driveConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val action = drivePending
        drivePending = null
        if (r.resultCode == android.app.Activity.RESULT_OK && action != null) driveAction(action)
    }
    driveAction = { action ->
        if (!driveBusy) {
            driveBusy = true
            scope.launch {
                try {
                    when (action) {
                        "signIn" -> com.hos.app.core.backup.Drive.signIn(context, com.hos.app.BuildConfig.DRIVE_WEB_CLIENT_ID)?.let { email ->
                            app.prefs.set(Keys.driveAccount, email)
                            app.prefs.set(Keys.driveFileId, "")
                            // Ask for Drive permission straight away, so the first backup doesn't stop for it later.
                            com.hos.app.core.backup.Drive.token(context, email)
                            snackbar?.show("Signed in as $email")
                        }
                        "backup" -> { app.driveBackup(context); snackbar?.show("Backed up to Google Drive") }
                        "restore" -> {
                            val bytes = app.driveDownload(context)
                            when {
                                bytes == null -> snackbar?.show("No HOS backup on this Google Drive yet")
                                com.hos.app.core.backup.BackupCrypto.isEncrypted(bytes) -> lockedFile = bytes
                                else -> pendingRestore = app.backup.decodeBytes(bytes)
                            }
                        }
                    }
                } catch (e: com.hos.app.core.backup.Drive.NeedsConsent) {
                    drivePending = action
                    driveConsent.launch(androidx.activity.result.IntentSenderRequest.Builder(e.intent.intentSender).build())
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    snackbar?.show(e.message ?: "Google Drive didn't work")
                } finally {
                    driveBusy = false
                }
            }
        }
    }
    var canPost by remember { mutableStateOf(Reminders.canPost(context)) }
    // Also re-read on return from system settings, where the user may have turned them on.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { canPost = Reminders.canPost(context); onPauseOrDispose { } }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canPost = Reminders.canPost(context) }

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
                CurrencyPicker("Currency symbol", s.currencySymbol, { set(Keys.currencySymbol, it.symbol) })
                SwitchRow("Symbol after amount", s.symbolAfter, { set(Keys.symbolAfter, it) }, "100 ৳ instead of ৳100")
                ValueRow("Month starts on", if (s.monthStartDay <= 1) "1st (calendar month)" else ordinal(s.monthStartDay), { dialog = "monthStart" }, HosIcons.Calendar)
                SwitchRow("Privacy mode", s.privacyMode, { set(Keys.privacyMode, it) }, "Hide amounts")
                if (s.on(com.hos.app.core.datastore.Feature.FUN_MONEY)) SwitchRow("Earn fun money", s.funReward, { on ->
                    set(Keys.funReward, on)
                    if (on && s.funFromWalletId == 0L) {
                        wallets.firstOrNull { it.kind == com.hos.app.core.database.WalletKind.LIQUID }?.let { set(Keys.funFromWalletId, it.id) }
                    }
                }, "Finishing tasks moves money into a guilt-free fun wallet")
                if (s.funReward && s.on(com.hos.app.core.datastore.Feature.FUN_MONEY)) {
                    HosTextField(funText, { v ->
                        funText = v.filter { it.isDigit() || it == '.' }
                        set(Keys.funPerTaskMinor, funText.toDoubleOrNull()?.let { com.hos.app.core.money.Money.toMinor(it) } ?: 0L)
                    }, "Amount per task", keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                    ValueRow("From", wallets.firstOrNull { it.id == s.funFromWalletId }?.name ?: "Choose…", { dialog = "funFrom" }, HosIcons.Wallet)
                    ValueRow("Into", wallets.firstOrNull { it.id == s.funToWalletId }?.name ?: "Choose…", { dialog = "funTo" }, HosIcons.Wallet)
                    SwitchRow("Only tasks in today's plan", s.funOnlyPlanned, { set(Keys.funOnlyPlanned, it) })
                    if (s.funToWalletId == 0L || s.funToWalletId == s.funFromWalletId) Text("Pick two different wallets, e.g. Cash into a \"Fun\" wallet.", fontSize = 12.sp, color = c.terra)
                }
                ValueRow("Wallets", "Manage", { nav.navigate(Routes.WALLETS) }, HosIcons.Wallet)
                ValueRow("Categories", "Manage", { nav.navigate(Routes.CATEGORIES) }, HosIcons.Grid)
                ValueRow("Subscriptions & bills", "Manage", { nav.navigate(Routes.RECURRING) }, HosIcons.Repeat)
            }
            Section("Habits", open == "habits", { open = if (open == "habits") "" else "habits" }) {
                ValueRow("First day of week", DayOfWeek.of(s.firstDayOfWeek).getDisplayName(TextStyle.FULL, Locale.US), { dialog = "week" })
                SwitchRow("Allow skip days", s.skipEnabled, { set(Keys.skipEnabled, it) }, "Skipped days don't break streaks")
                ValueRow("Life goals", "Manage", { nav.navigate(Routes.GOALS) }, HosIcons.Target)
                // Prayer times for habits reminded at Fajr, Dhuhr, …
                ValueRow("Prayer times for", s.prayerCity, { dialog = "prayerCity" }, HosIcons.Calendar)
                ValueRow("Calculation", runCatching { com.hos.app.core.prayer.PrayerMethod.valueOf(s.prayerMethod).title }.getOrDefault(s.prayerMethod), { dialog = "prayerMethod" })
                SwitchRow("Hanafi Asr", s.prayerHanafi, { set(Keys.prayerHanafi, it) }, "Later Asr time, used in Bangladesh")
                val todayTimes = remember(s.prayerLat, s.prayerLon, s.prayerMethod, s.prayerHanafi) {
                    com.hos.app.core.prayer.PrayerTimes.minutes(java.time.LocalDate.now(), s.prayerLat, s.prayerLon, java.time.ZoneId.systemDefault(),
                        runCatching { com.hos.app.core.prayer.PrayerMethod.valueOf(s.prayerMethod) }.getOrDefault(com.hos.app.core.prayer.PrayerMethod.KARACHI), s.prayerHanafi)
                }
                Text(com.hos.app.core.prayer.Prayer.entries.mapIndexed { i, p -> "${p.title} ${Dates.time(todayTimes[i])}" }.joinToString(" · "),
                    fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(vertical = 4.dp))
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
                if (!canPost) {
                    Text("Notifications are off for HOS.", color = c.terra, fontSize = 13.sp)
                    PillButton("Allow notifications", {
                        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }, Modifier.padding(vertical = 8.dp), PillStyle.TONAL)
                }
                NotifSwitch(canPost, "Habit reminders", s.habitReminders, { set(Keys.habitReminders, it) })
                NotifSwitch(canPost, "Evening habit nudge", s.habitNudge, {
                    set(Keys.habitNudge, it)
                    Reminders.scheduleDaily(context, Reminders.ACTION_HABIT_NUDGE, Reminders.HABIT_NUDGE_CODE, s.habitNudgeMinute, it)
                }, "One reminder listing habits still undone at ${Dates.time(s.habitNudgeMinute)}")
                if (s.habitNudge) ValueRow("Nudge time", Dates.time(s.habitNudgeMinute), { dialog = "nudgeTime" })
                NotifSwitch(canPost, "Task reminders", s.taskReminders, { set(Keys.taskReminders, it) })
                NotifSwitch(canPost, "Budget alerts", s.budgetAlerts, { set(Keys.budgetAlerts, it) })
                NotifSwitch(canPost, "Bill reminders", s.billReminders, { set(Keys.billReminders, it) }, "The day before a recurring expense")
                NotifSwitch(canPost, "Morning summary", s.morningSummary, {
                    set(Keys.morningSummary, it)
                    Reminders.scheduleDaily(context, Reminders.ACTION_MORNING, Reminders.MORNING_CODE, s.morningSummaryMinute, it)
                }, "Today's tasks, habits, bills and debts at ${Dates.time(s.morningSummaryMinute)}")
                if (s.morningSummary) ValueRow("Summary time", Dates.time(s.morningSummaryMinute), { dialog = "morning" })
                if (s.on(com.hos.app.core.datastore.Feature.PLAN)) NotifSwitch(canPost, "Plan tomorrow reminder", s.planReminder, {
                    set(Keys.planReminder, it)
                    Reminders.scheduleDaily(context, Reminders.ACTION_PLAN, Reminders.PLAN_CODE, s.planReminderMinute, it)
                }, "Skipped when tomorrow is already planned")
                if (s.planReminder && s.on(com.hos.app.core.datastore.Feature.PLAN)) ValueRow("Reminder time", Dates.time(s.planReminderMinute), { dialog = "planTime" })
                if (s.on(com.hos.app.core.datastore.Feature.CHECKIN)) NotifSwitch(canPost, "Evening check-in", s.checkinReminder, {
                    set(Keys.checkinReminder, it)
                    Reminders.scheduleDaily(context, Reminders.ACTION_CHECKIN, Reminders.CHECKIN_CODE, s.checkinMinute, it)
                }, "Mood buttons right in the notification; skipped if you already checked in")
                if (s.checkinReminder && s.on(com.hos.app.core.datastore.Feature.CHECKIN)) ValueRow("Check-in time", Dates.time(s.checkinMinute), { dialog = "checkinTime" })
                NotifSwitch(canPost, "Weekly review", s.weeklyReview, {
                    set(Keys.weeklyReview, it)
                    Reminders.scheduleReview(context, s.firstDayOfWeek, it)
                }, "Evening before your week starts")
            }
            Section("Gemini (optional)", open == "gemini", { open = if (open == "gemini") "" else "gemini" },
                description = if (s.geminiOn && s.geminiKeySealed.isNotEmpty()) "On · tap ✨ in quick add" else "Off") {
                Text(
                    "With your own Gemini API key, the ✨ button in quick add rewrites any note — casual wording, Bangla, long sentences — " +
                        "into a line HOS understands. You still check the preview and tap Add.\n\n" +
                        "Only what you typed, today's date and the names of your categories, wallets, habits, goals and people you have open debts with " +
                        "are sent to Google, and only when you tap ✨. Get a key at aistudio.google.com.",
                    fontSize = 12.sp, color = c.dim,
                )
                ValueRow("API key", if (s.geminiKeySealed.isEmpty()) "Not set" else "Saved", { dialog = "geminiKey" }, HosIcons.Tag)
                SwitchRow("Use Gemini in quick add", s.geminiOn && s.geminiKeySealed.isNotEmpty(), { on ->
                    if (on && s.geminiKeySealed.isEmpty()) dialog = "geminiKey" else set(Keys.geminiOn, on)
                })
                HosTextField(s.geminiModel, { set(Keys.geminiModel, it.trim().take(60)) }, "Model (empty = ${com.hos.app.core.ai.Gemini.DEFAULT_MODEL})")
                SwitchRow("Weekly coach", s.geminiCoach, { set(Keys.geminiCoach, it) },
                    "A ✨ button on Week in review. Sends habit names and counts, tasks done and overdue, and your average mood — no money, no notes.")
                Text("✨ Break it down in the task editor sends only that task's title and notes.", fontSize = 12.sp, color = c.faint)
                if (s.geminiKeySealed.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Test key", {
                        scope.launch {
                            val key = com.hos.app.core.backup.KeystoreBox.open(s.geminiKeySealed)
                            if (key == null) { snackbar?.show("Key couldn't be read — enter it again"); return@launch }
                            runCatching { com.hos.app.core.ai.Gemini.test(key, s.geminiModel) }
                                .onSuccess { snackbar?.show("Gemini is working") }
                                .onFailure { snackbar?.show(it.message ?: "Gemini didn't answer") }
                            key.fill(' ')
                        }
                    }, style = PillStyle.OUTLINE)
                    PillButton("Remove key", { set(Keys.geminiKeySealed, ""); set(Keys.geminiOn, false) }, style = PillStyle.OUTLINE)
                }
            }
            Section("Backup & data", open == "data", { open = if (open == "data") "" else "data" },
                description = if (s.lastBackupAt > 0) "Last backup ${Dates.relativeDay(Dates.dayOf(s.lastBackupAt))}" else "Never backed up") {
                PillButton("Export backup (JSON)", { dialog = "exportPw" }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.TONAL)
                PillButton("Restore from backup", { importJson.launch(arrayOf("application/json", "*/*")) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.OUTLINE)
                PillButton("Restore a copy kept on this phone", {
                    scope.launch {
                        val copies = app.backup.localCopies()
                        if (copies.isEmpty()) snackbar?.show("No copies on this phone yet") else localCopies = copies
                    }
                }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.OUTLINE)
                PillButton("Export CSV (zip)", { exportCsv.launch("hos-export-${Dates.date(Dates.today())}.zip") }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.OUTLINE)
                SwitchRow("Daily auto-backup", s.autoBackup, { set(Keys.autoBackup, it) },
                    if (s.backupTreeUri.isEmpty()) "Keeps the last 7 days and 6 monthly copies on this phone — lost if the phone is reset or lost. Pick a folder below." else "Keeps the last 7 days and 6 monthly copies on this phone and in your chosen folder")
                ValueRow("Backup folder", if (s.backupTreeUri.isEmpty()) "App storage" else android.net.Uri.parse(s.backupTreeUri).lastPathSegment?.substringAfterLast(':')?.ifBlank { "Chosen folder" } ?: "Chosen folder",
                    { pickFolder.launch(null) }, HosIcons.Archive)
                if (s.backupTreeUri.isNotEmpty()) {
                    SwitchRow("Protect auto-backups", s.backupPasswordSealed.isNotEmpty(), { on ->
                        if (on) dialog = "autoPw" else set(Keys.backupPasswordSealed, "")
                    }, "Encrypt daily files with a password (kept in the phone's secure key store)")
                    PillButton("Back up now", {
                        scope.launch {
                            runCatching { app.runAutoBackup() }
                                .onSuccess { app.prefs.set(Keys.lastBackupAt, System.currentTimeMillis()); snackbar?.show("Backup saved to your folder") }
                                .onFailure { snackbar?.show("Backup failed: ${it.message ?: "folder not available"}") }
                        }
                    }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.OUTLINE)
                    Text("Use app storage instead", fontSize = 13.sp, color = c.sage, modifier = Modifier.clickable { set(Keys.backupTreeUri, ""); set(Keys.backupPasswordSealed, "") }.padding(vertical = 6.dp))
                }
                // Builds without a Drive client ID show no Drive section at all.
                if (com.hos.app.BuildConfig.DRIVE_WEB_CLIENT_ID.isNotBlank()) com.hos.app.ui.SectionTitle("Google Drive")
                if (com.hos.app.BuildConfig.DRIVE_WEB_CLIENT_ID.isBlank()) {
                } else if (s.driveAccount.isEmpty()) {
                    Text("Keep a copy in your own Google Drive, so a lost or reset phone doesn't take your data with it. HOS can only see the file it creates.", fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(vertical = 4.dp))
                    PillButton(if (driveBusy) "Signing in…" else "Sign in to Google Drive", { driveAction("signIn") }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.TONAL, enabled = !driveBusy)
                } else {
                    Text(s.driveAccount + " · " + if (s.lastDriveBackupAt > 0) "last backup ${Dates.relativeDay(Dates.dayOf(s.lastDriveBackupAt))} at ${Dates.time(Dates.minuteOfDay(s.lastDriveBackupAt))}" else "not backed up yet",
                        fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(vertical = 4.dp))
                    SwitchRow("Back up to Drive daily", s.driveAuto, { set(Keys.driveAuto, it) }, "With the daily auto-backup, when there's internet")
                    if (s.backupTreeUri.isEmpty()) SwitchRow("Protect backups", s.backupPasswordSealed.isNotEmpty(), { on ->
                        if (on) dialog = "autoPw" else set(Keys.backupPasswordSealed, "")
                    }, "Encrypt the Drive copy with a password (kept in the phone's secure key store)")
                    PillButton(if (driveBusy) "Working…" else "Back up to Drive now", { driveAction("backup") }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.TONAL, enabled = !driveBusy)
                    PillButton("Restore from Drive", { driveAction("restore") }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.OUTLINE, enabled = !driveBusy)
                    Text("Sign out of Google Drive", fontSize = 13.sp, color = c.sage, modifier = Modifier.clickable(enabled = !driveBusy) {
                        scope.launch {
                            com.hos.app.core.backup.Drive.signOut(context)
                            app.prefs.set(Keys.driveAccount, ""); app.prefs.set(Keys.driveFileId, "")
                        }
                    }.padding(vertical = 6.dp))
                }
                PillButton("Delete all data", { dialog = "wipe" }, Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.TERRA)
            }
            Section("Home & features", open == "features", { open = if (open == "features") "" else "features" }) {
                ValueRow("Customise Home", "Order & hide cards", { nav.navigate(Routes.HOME_LAYOUT) }, HosIcons.Home)
                val off = s.disabledFeatures.split(',').filter { it.isNotEmpty() }.toSet()
                com.hos.app.core.datastore.Feature.entries.forEach { f ->
                    SwitchRow(f.title, s.on(f), { on ->
                        set(Keys.disabledFeatures, (if (on) off - f.key else off + f.key).joinToString(","))
                    }, f.description)
                }
            }
            Section("About", open == "about", { open = if (open == "about") "" else "about" }) {
                Text("HOS · budget, habits and tasks in one calm place.\nOffline. No account. No ads. Your data stays on this device, unless you turn on Gemini, which sends only the quick-add lines you choose.", color = c.dim, fontSize = 13.sp)
                Text("Version ${com.hos.app.BuildConfig.VERSION_NAME}", color = c.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }

    when (dialog) {
        "theme" -> ChoiceDialog("Theme", listOf("System", "Light", "Dark", "By time of day"), s.themeMode.ordinal, { set(Keys.themeMode, ThemeMode.entries[it].name) }, { dialog = null })
        "light" -> MinutePickerDialog(s.autoLightStart, { set(Keys.autoLightStart, it) }, { dialog = null })
        "dark" -> MinutePickerDialog(s.autoDarkStart, { set(Keys.autoDarkStart, it) }, { dialog = null })
        "morning" -> MinutePickerDialog(s.morningSummaryMinute, {
            set(Keys.morningSummaryMinute, it); Reminders.scheduleDaily(context, Reminders.ACTION_MORNING, Reminders.MORNING_CODE, it, true)
        }, { dialog = null })
        "checkinTime" -> MinutePickerDialog(s.checkinMinute, {
            set(Keys.checkinMinute, it); Reminders.scheduleDaily(context, Reminders.ACTION_CHECKIN, Reminders.CHECKIN_CODE, it, true)
        }, { dialog = null })
        "planTime" -> MinutePickerDialog(s.planReminderMinute, {
            set(Keys.planReminderMinute, it); Reminders.scheduleDaily(context, Reminders.ACTION_PLAN, Reminders.PLAN_CODE, it, true)
        }, { dialog = null })
        "week" -> {
            val days = listOf(6, 7, 1)
            ChoiceDialog("First day of week", days.map { DayOfWeek.of(it).getDisplayName(TextStyle.FULL, Locale.US) }, days.indexOf(s.firstDayOfWeek),
                { set(Keys.firstDayOfWeek, days[it]); Reminders.scheduleReview(context, days[it], s.weeklyReview) }, { dialog = null })
        }
        "funFrom", "funTo" -> ChoiceDialog(if (dialog == "funFrom") "From" else "Into", wallets.map { it.name },
            wallets.indexOfFirst { it.id == if (dialog == "funFrom") s.funFromWalletId else s.funToWalletId },
            { i -> set(if (dialog == "funFrom") Keys.funFromWalletId else Keys.funToWalletId, wallets[i].id) }, { dialog = null })
        "monthStart" -> ChoiceDialog(
            "Month starts on", (1..28).map { if (it == 1) "1st (calendar month)" else ordinal(it) }, s.monthStartDay - 1,
            { set(Keys.monthStartDay, it + 1) }, { dialog = null },
        )
        "prayerCity" -> ChoiceDialog("Prayer times for", com.hos.app.core.prayer.CITIES.map { it.name } + "Other place (coordinates)…",
            com.hos.app.core.prayer.CITIES.indexOfFirst { it.name == s.prayerCity }, { i ->
                if (i < com.hos.app.core.prayer.CITIES.size) {
                    val city = com.hos.app.core.prayer.CITIES[i]
                    set(Keys.prayerCity, city.name); set(Keys.prayerLat, city.lat.toString()); set(Keys.prayerLon, city.lon.toString())
                } else dialog = "prayerCoords"
            }, { if (dialog == "prayerCity") dialog = null })
        "prayerCoords" -> {
            var lat by remember { mutableStateOf(s.prayerLat.toString()) }
            var lon by remember { mutableStateOf(s.prayerLon.toString()) }
            val la = lat.toDoubleOrNull()?.takeIf { it in -66.0..66.0 } // beyond the polar circles prayer times aren't defined every day
            val lo = lon.toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { dialog = null }, containerColor = c.card,
                title = { Text("Your coordinates", color = c.text) },
                text = {
                    Column {
                        Text("Find them in any map app (long-press your place).", fontSize = 12.sp, color = c.dim)
                        HosTextField(lat, { lat = it }, "Latitude, e.g. 23.81", keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                        HosTextField(lon, { lon = it }, "Longitude, e.g. 90.41", keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                    }
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(enabled = la != null && lo != null, onClick = {
                        set(Keys.prayerCity, "%.2f, %.2f".format(la, lo)); set(Keys.prayerLat, la.toString()); set(Keys.prayerLon, lo.toString()); dialog = null
                    }) { Text("Save", color = c.sage) }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { dialog = null }) { Text("Cancel", color = c.dim) } },
            )
        }
        "prayerMethod" -> ChoiceDialog("Calculation", com.hos.app.core.prayer.PrayerMethod.entries.map { it.title },
            com.hos.app.core.prayer.PrayerMethod.entries.indexOfFirst { it.name == s.prayerMethod }, { set(Keys.prayerMethod, com.hos.app.core.prayer.PrayerMethod.entries[it].name) }, { dialog = null })
        "nudgeTime" -> MinutePickerDialog(s.habitNudgeMinute, {
            set(Keys.habitNudgeMinute, it); Reminders.scheduleDaily(context, Reminders.ACTION_HABIT_NUDGE, Reminders.HABIT_NUDGE_CODE, it, true)
        }, { dialog = null })
        "geminiKey" -> PasswordDialog(
            "Gemini API key", "Paste your key from aistudio.google.com. It's kept encrypted on this phone.", "Save",
            confirmTwice = false, allowBlank = false,
            onConfirm = { k ->
                k?.let {
                    val trimmed = String(it).trim().toCharArray()
                    set(Keys.geminiKeySealed, com.hos.app.core.backup.KeystoreBox.seal(trimmed))
                    set(Keys.geminiOn, true)
                    trimmed.fill(' '); it.fill(' ')
                }
            },
            onDismiss = { if (dialog == "geminiKey") dialog = null },
        )
        "autoPw" -> PasswordDialog(
            "Protect auto-backups", "Daily files will need this password to restore. A forgotten password can't be recovered.", "Save",
            confirmTwice = true, allowBlank = false,
            onConfirm = { pw -> pw?.let { set(Keys.backupPasswordSealed, com.hos.app.core.backup.KeystoreBox.seal(it)); it.fill(' ') } },
            onDismiss = { if (dialog == "autoPw") dialog = null },
        )
        "exportPw" -> PasswordDialog(
            "Protect backup?", "Add a password so nobody else can read the file. Leave it empty to save without one. A forgotten password can't be recovered.",
            "Export", confirmTwice = true, allowBlank = true,
            onConfirm = { pw -> exportPassword = pw; val name = "hos-backup-${Dates.date(Dates.today())}"
                if (pw != null) exportLocked.launch("$name.hosbackup") else exportJson.launch("$name.json") },
            onDismiss = { if (dialog == "exportPw") dialog = null },
        )
        "wipe" -> ConfirmDialog("Delete everything?", "All wallets, records, goals, habits and tasks are erased. A safety copy stays on this phone (Restore a copy kept on this phone), but export a backup too if you're resetting the phone.", "Delete all", {
            dialog = "wipe2"
        }, { if (dialog == "wipe") dialog = null })
        "wipe2" -> ConfirmDialog("Are you sure?", "Last chance — this erases all data.", "Erase", {
            scope.launch {
                runCatching { app.backup.wipe(); app.database.moneyDao().insertCategories(com.hos.app.core.database.Seed.categories); app.database.taskDao().insertLists(com.hos.app.core.database.Seed.lists) }
                    .onSuccess { snackbar?.show("All data deleted") }.onFailure { snackbar?.show("Couldn't save a safety copy — nothing deleted") }
            }
        }, { dialog = null })
    }
    lockedFile?.let { bytes ->
        PasswordDialog(
            "Backup password", "This backup is protected. Enter its password to restore it.", "Unlock", confirmTwice = false, allowBlank = false,
            onConfirm = { pw ->
                scope.launch {
                    runCatching { app.backup.decodeBytes(bytes, pw) }.also { pw?.fill(' ') }
                        .onSuccess { pendingRestore = it }
                        .onFailure { snackbar?.show(it.message ?: "Could not read file") }
                }
            },
            onDismiss = { lockedFile = null },
        )
    }
    localCopies?.let { copies ->
        val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
        ChoiceDialog("Copies on this phone", copies.map { "${it.label} · ${fmt.format(java.util.Date(it.at))}" }, -1, { i ->
            scope.launch {
                runCatching { app.backup.load(copies[i]) }.onSuccess { pendingRestore = it }.onFailure { snackbar?.show(it.message ?: "Could not read that copy") }
            }
        }, { localCopies = null })
    }
    pendingRestore?.let { b ->
        ConfirmDialog(
            "Restore backup?",
            "From ${Dates.shortDate(Dates.dayOf(b.createdAt))}: ${b.txns.size} records, ${b.goals.size} goals, ${b.habits.size} habits, ${b.tasks.size} tasks. This replaces all current data; a safety copy of it stays on this phone.",
            "Restore",
            { scope.launch { runCatching { app.backup.restore(b); app.rescheduleAll() }.onSuccess { snackbar?.show("Backup restored") }.onFailure { android.util.Log.w("HOS", "Restore failed", it); snackbar?.show("Restore failed — nothing changed") } } },
            { pendingRestore = null },
        )
    }
}

private fun ordinal(n: Int): String = n.toString() + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

/** A reminder switch, shown off and disabled while HOS can't post notifications; the stored value stays for when permission returns. */
@Composable
private fun NotifSwitch(canPost: Boolean, title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null) =
    SwitchRow(title, checked, onChange, subtitle, enabled = canPost)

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
            Icon(HosIcons.ChevronDown, null, tint = c.faint, modifier = Modifier.rotate(if (expanded) 180f else 0f))
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
        }
    }
}
