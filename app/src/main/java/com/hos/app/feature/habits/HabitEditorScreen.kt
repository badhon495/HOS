@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.hos.app.feature.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.TargetType
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.ColorPicker
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.IconAction
import com.hos.app.ui.MinutePickerDialog
import com.hos.app.ui.PillButton
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.Segmented
import com.hos.app.ui.SwitchRow
import com.hos.app.ui.ValueRow
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.launch

private val weekdayNames = listOf("M", "T", "W", "T", "F", "S", "S")

private enum class FreqPreset(val label: String) { DAILY("Every day"), PER_WEEK("Times per week"), PER_MONTH("Times per month"), EVERY_N("Every N days"), CUSTOM("X times in Y days"), DAYS("Specific days"), PER_DAY("Times per day") }

@Composable
fun HabitEditorScreen(app: HosApplication, id: Long, presetGoalId: Long, onBack: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.habitDao()
    val goals by dao.observeGoals().collectAsStateWithLifecycle(emptyList())
    var h by remember { mutableStateOf(Habit(goalId = presetGoalId, name = "")) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var numText by remember { mutableStateOf("1") }
    var denText by remember { mutableStateOf("1") }
    var preset by remember { mutableStateOf(FreqPreset.DAILY) }
    var targetText by remember { mutableStateOf("") }
    var rewardText by remember { mutableStateOf("") }
    val wallets by app.database.moneyDao().observeWalletBalances().collectAsStateWithLifecycle(emptyList())
    val activeWallets = wallets.map { it.wallet }.filter { !it.isArchived }
    var dialog by remember { mutableStateOf<String?>(null) }
    val askNotifications = com.hos.app.ui.rememberNotificationPermissionRequest()

    LaunchedEffect(id) {
        if (id != 0L) dao.habit(id)?.let {
            h = it
            numText = it.freqNum.toString(); denText = it.freqDen.toString()
            preset = when {
                it.scheduleDays and 127 != 127 -> FreqPreset.DAYS
                HabitMath.isCounter(it) && it.freqNum == 1 && it.freqDen == 1 -> FreqPreset.PER_DAY
                it.freqNum == 1 && it.freqDen == 1 -> FreqPreset.DAILY
                it.freqDen == 7 -> FreqPreset.PER_WEEK
                it.freqDen == 30 -> FreqPreset.PER_MONTH
                it.freqNum == 1 -> FreqPreset.EVERY_N
                else -> FreqPreset.CUSTOM
            }
            targetText = if (it.targetValue > 0) trimNumber(it.targetValue) else ""
            rewardText = it.rewardMinor?.let { m -> com.hos.app.core.money.Money.toInput(m) } ?: ""
        }
        loaded = true
    }
    LaunchedEffect(goals) {
        if (h.goalId == 0L) goals.firstOrNull { !it.isArchived }?.let { h = h.copy(goalId = it.id) }
    }

    fun frequency(): Pair<Int, Int> {
        val n = numText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val d = denText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        return when (preset) {
            FreqPreset.DAILY, FreqPreset.DAYS, FreqPreset.PER_DAY -> 1 to 1
            FreqPreset.PER_WEEK -> n.coerceAtMost(7) to 7
            FreqPreset.PER_MONTH -> n.coerceAtMost(30) to 30
            FreqPreset.EVERY_N -> 1 to d
            FreqPreset.CUSTOM -> n.coerceAtMost(d) to d
        }
    }
    val rewardOn = h.rewardFromWalletId != null
    val rewardMinor = rewardText.toDoubleOrNull()?.let { com.hos.app.core.money.Money.toMinor(it) } ?: 0L
    val rewardOk = !rewardOn || (rewardMinor > 0 && h.rewardToWalletId != null && h.rewardToWalletId != h.rewardFromWalletId)
    val autoOk = when (h.autoRule) {
        com.hos.app.core.habits.AutoRule.NO_SPEND_CATEGORY -> h.autoCategoryId != null
        com.hos.app.core.habits.AutoRule.SPEND_UNDER -> (h.autoAmountMinor ?: 0) > 0
        else -> true
    }
    val valid = h.name.isNotBlank() && h.goalId != 0L && rewardOk && autoOk && (preset != FreqPreset.DAYS || h.scheduleDays and 127 != 0) && (h.kind == HabitKind.YES_NO || (targetText.toDoubleOrNull() ?: 0.0) > 0)

    // goalId is left out: a new habit gets the first goal by itself once goals load.
    val guardedBack = com.hos.app.ui.rememberDiscardGuard(listOf(h.copy(goalId = 0), numText, denText, preset, targetText, rewardText), loaded, onBack)
    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader(if (id == 0L) "New habit" else "Edit habit", onBack = guardedBack) {
            if (id != 0L) IconAction(HosIcons.Trash, "Delete", { dialog = "delete" }, tint = c.terra)
        }
        if (!loaded) return@Column
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val goal = goals.firstOrNull { it.id == h.goalId }
            HosCard(padding = 8.dp) {
                ValueRow("Life goal", goal?.title ?: "Choose…", { dialog = "goal" }, HosIcons.Target)
            }
            HosTextField(h.name, { h = h.copy(name = it) }, "Habit name, e.g. Walk 30 minutes")
            HosTextField(h.question, { h = h.copy(question = it) }, "Question for reminders, e.g. Did you walk today?")

            SectionTitle("Type")
            Segmented(listOf("Yes / No", "Measurable"), h.kind, { h = h.copy(kind = it) })
            if (h.kind == HabitKind.NUMERICAL) {
                Spacer(Modifier.height(8.dp))
                Segmented(listOf("At least", "At most"), h.targetType, { h = h.copy(targetType = it) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { HosTextField(targetText, { targetText = it.filter { ch -> ch.isDigit() || ch == '.' } }, "Target", keyboardType = KeyboardType.Decimal) }
                    Column(Modifier.weight(1f)) { HosTextField(h.unit, { h = h.copy(unit = it) }, "Unit, e.g. pages") }
                }
            }

            SectionTitle("How often")
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FreqPreset.entries.forEach { p -> HosChip(p.label, preset == p, {
                            preset = p
                            // "Times per day" is a measurable habit counted in taps; the target field below sets how many.
                            if (p == FreqPreset.PER_DAY) {
                                h = h.copy(kind = HabitKind.NUMERICAL, targetType = TargetType.AT_LEAST, unit = HabitMath.COUNTER_UNIT)
                                if (targetText.isBlank()) targetText = "2"
                            }
                        }) }
            }
            when (preset) {
                FreqPreset.PER_WEEK, FreqPreset.PER_MONTH -> HosTextField(numText, { numText = it.filter(Char::isDigit).take(2) }, "How many times", keyboardType = KeyboardType.Number)
                FreqPreset.EVERY_N -> HosTextField(denText, { denText = it.filter(Char::isDigit).take(3) }, "Every how many days", keyboardType = KeyboardType.Number)
                FreqPreset.CUSTOM -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { HosTextField(numText, { numText = it.filter(Char::isDigit).take(3) }, "Times", keyboardType = KeyboardType.Number) }
                    Column(Modifier.weight(1f)) { HosTextField(denText, { denText = it.filter(Char::isDigit).take(3) }, "In days", keyboardType = KeyboardType.Number) }
                }
                FreqPreset.DAYS -> androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(4.dp)) {
                    weekdayNames.forEachIndexed { i, n ->
                        val bit = 1 shl i
                        HosChip(n, h.scheduleDays and bit != 0, { h = h.copy(scheduleDays = h.scheduleDays xor bit) })
                    }
                }
                FreqPreset.PER_DAY -> Text("Tap the day to count one; long-press to correct.", color = c.faint, fontSize = 12.sp, modifier = Modifier.padding(4.dp))
                else -> {}
            }
            val (fn, fd) = frequency()
            Text(HabitMath.frequencyLabel(h.copy(freqNum = fn, freqDen = fd, scheduleDays = if (preset == FreqPreset.DAYS) h.scheduleDays else 127,
                targetValue = targetText.toDoubleOrNull() ?: 0.0, unit = if (preset == FreqPreset.PER_DAY) HabitMath.COUNTER_UNIT else h.unit)), color = c.dim, fontSize = 13.sp, modifier = Modifier.padding(4.dp))

            SectionTitle("Priority")
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("High", "Medium", "Low", "Lowest").forEachIndexed { i, l -> HosChip(l, h.priority == i + 1, { h = h.copy(priority = i + 1) }) }
            }

            SectionTitle("Time of day")
            HosCard(padding = 8.dp) {
                ValueRow("Usually done", timeOfDayLabels[h.timeOfDay], { dialog = "timeOfDay" }, HosIcons.Calendar)
            }

            SectionTitle("Colour")
            ColorPicker(h.color) { h = h.copy(color = it) }

            SectionTitle("Reminder")
            HosCard(padding = 8.dp) {
                SwitchRow("Remind me", h.reminderMinute != null, { if (it) askNotifications(); h = h.copy(reminderMinute = if (it) 8 * 60 else null) })
                if (h.reminderMinute != null) {
                    val prayer = h.prayer?.let { com.hos.app.core.prayer.Prayer.entries.getOrNull(it) }
                    ValueRow("Remind at", prayer?.let { it.title + offsetLabel(h.prayerOffset) } ?: "A set time", { dialog = "remindAt" }, HosIcons.Bell)
                    if (prayer == null) ValueRow("Time", Dates.time(h.reminderMinute!!), { dialog = "time" }, HosIcons.Bell)
                    else ValueRow("Offset", offsetLabel(h.prayerOffset).ifEmpty { "At the prayer time" }.trim(), { dialog = "prayerOffset" }, HosIcons.Bell)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(4.dp)) {
                        weekdayNames.forEachIndexed { i, n ->
                            val bit = 1 shl i
                            HosChip(n, h.reminderDays and bit != 0, { h = h.copy(reminderDays = h.reminderDays xor bit) })
                        }
                    }
                }
            }
            if (h.kind == HabitKind.YES_NO) {
                SectionTitle("Track automatically")
                val cats by app.database.moneyDao().observeCategories().collectAsStateWithLifecycle(emptyList())
                val expenseCats = cats.filter { !it.isArchived && it.type == com.hos.app.core.database.TxnType.EXPENSE }
                HosCard(padding = 8.dp) {
                    ValueRow("From money records", com.hos.app.core.habits.AutoRule.labels[h.autoRule ?: 0], { dialog = "auto" }, HosIcons.Wallet)
                    when (h.autoRule) {
                        com.hos.app.core.habits.AutoRule.NO_SPEND_CATEGORY ->
                            ValueRow("Category", expenseCats.firstOrNull { it.id == h.autoCategoryId }?.name ?: "Choose…", { dialog = "autoCat" }, HosIcons.Grid)
                        com.hos.app.core.habits.AutoRule.SPEND_UNDER -> HosTextField(
                            h.autoAmountMinor?.let { com.hos.app.core.money.Money.toInput(it) } ?: "",
                            { v -> h = h.copy(autoAmountMinor = v.filter { it.isDigit() || it == '.' }.toDoubleOrNull()?.let { com.hos.app.core.money.Money.toMinor(it) }) },
                            "Daily spending limit", keyboardType = KeyboardType.Decimal,
                        )
                        else -> {}
                    }
                    if (h.autoRule != null) Text("Ticks itself from your records (last 7 days are re-checked). Days count once they end, unless already decided.",
                        fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(4.dp))
                }
                when (dialog) {
                    "auto" -> ChoiceDialog("Track automatically", com.hos.app.core.habits.AutoRule.labels, h.autoRule ?: 0,
                        { i -> h = h.copy(autoRule = i.takeIf { it > 0 }) }, { dialog = null })
                    "autoCat" -> ChoiceDialog("Category", expenseCats.map { it.name }, expenseCats.indexOfFirst { it.id == h.autoCategoryId },
                        { i -> h = h.copy(autoCategoryId = expenseCats[i].id) }, { dialog = null })
                }
            }

            SectionTitle("Habit stack")
            val others by app.database.habitDao().observeHabits().collectAsStateWithLifecycle(emptyList())
            val candidates = others.filter { !it.isArchived && it.id != h.id && it.afterHabitId != h.id }
            HosCard(padding = 8.dp) {
                ValueRow("Do after", candidates.firstOrNull { it.id == h.afterHabitId }?.name ?: "Nothing", { dialog = "after" }, HosIcons.Repeat)
                Text("When that habit is done, you get a nudge for this one.", fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(4.dp))
            }
            if (dialog == "after") ChoiceDialog("Do after", listOf("Nothing") + candidates.map { it.name },
                candidates.indexOfFirst { it.id == h.afterHabitId } + 1,
                { i -> h = h.copy(afterHabitId = if (i == 0) null else candidates[i - 1].id) }, { dialog = null })

            SectionTitle("Savings reward")
            HosCard(padding = 8.dp) {
                SwitchRow("Reward myself", rewardOn, { on ->
                    h = if (on) h.copy(
                        rewardFromWalletId = activeWallets.firstOrNull { it.kind == com.hos.app.core.database.WalletKind.LIQUID }?.id ?: activeWallets.firstOrNull()?.id,
                        rewardToWalletId = activeWallets.firstOrNull { it.kind == com.hos.app.core.database.WalletKind.SAVINGS }?.id,
                    ) else h.copy(rewardFromWalletId = null, rewardToWalletId = null, rewardMinor = null)
                }, "Each day it's done, move money into savings")
                if (rewardOn) {
                    HosTextField(rewardText, { rewardText = it.filter { ch -> ch.isDigit() || ch == '.' } }, "Amount per day", keyboardType = KeyboardType.Decimal)
                    ValueRow("From", activeWallets.firstOrNull { it.id == h.rewardFromWalletId }?.name ?: "Choose…", { dialog = "rewardFrom" }, HosIcons.Wallet)
                    ValueRow("Into", activeWallets.firstOrNull { it.id == h.rewardToWalletId }?.name ?: "Choose…", { dialog = "rewardTo" }, HosIcons.Wallet)
                    if (h.rewardToWalletId != null && h.rewardToWalletId == h.rewardFromWalletId) Text("Pick two different wallets", fontSize = 12.sp, color = c.terra, modifier = Modifier.padding(4.dp))
                }
            }
            if (id != 0L) SwitchRow("Archived", h.isArchived, { h = h.copy(isArchived = it) }, "Hidden from lists, history kept")
            Spacer(Modifier.height(24.dp))
        }
        PillButton("Save", {
            val (n, d) = frequency()
            val habit = h.copy(name = h.name.trim(), question = h.question.trim(), freqNum = n, freqDen = d,
                scheduleDays = if (preset == FreqPreset.DAYS) h.scheduleDays else 127, targetValue = targetText.toDoubleOrNull() ?: 0.0,
                rewardMinor = if (rewardOn) rewardMinor else null)
            app.applicationScope.launch { app.habits.saveHabit(habit) }
            onBack()
        }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), enabled = valid)
    }

    when (dialog) {
        "goal" -> {
            val active = goals.filter { !it.isArchived }
            ChoiceDialog("Life goal", active.map { it.title }, active.indexOfFirst { it.id == h.goalId }, { h = h.copy(goalId = active[it].id) }, { dialog = null })
        }
        "rewardFrom", "rewardTo" -> {
            val from = dialog == "rewardFrom"
            ChoiceDialog(if (from) "From" else "Into", activeWallets.map { it.name },
                activeWallets.indexOfFirst { it.id == if (from) h.rewardFromWalletId else h.rewardToWalletId },
                { i -> h = if (from) h.copy(rewardFromWalletId = activeWallets[i].id) else h.copy(rewardToWalletId = activeWallets[i].id) }, { dialog = null })
        }
        "timeOfDay" -> ChoiceDialog("Usually done", timeOfDayLabels, h.timeOfDay, { h = h.copy(timeOfDay = it) }, { dialog = null })
        "remindAt" -> ChoiceDialog("Remind at", listOf("A set time") + com.hos.app.core.prayer.Prayer.entries.map { "${it.title} prayer time" },
            (h.prayer ?: -1) + 1, { i -> h = h.copy(prayer = if (i == 0) null else i - 1) }, { dialog = null })
        "prayerOffset" -> ChoiceDialog("Offset", prayerOffsets.map { offsetLabel(it).ifEmpty { "At the prayer time" }.trim() }, prayerOffsets.indexOf(h.prayerOffset).coerceAtLeast(0),
            { i -> h = h.copy(prayerOffset = prayerOffsets[i]) }, { dialog = null })
        "time" -> MinutePickerDialog(h.reminderMinute ?: 480, { h = h.copy(reminderMinute = it) }, { dialog = null })
        "delete" -> ConfirmDialog("Delete habit?", "All its history is deleted. Linked tasks are kept but unlinked. Archive instead to keep history.", "Delete", {
            app.applicationScope.launch { app.habits.deleteHabit(h) }
            onBack()
        }, { dialog = null })
    }
}

private val timeOfDayLabels = listOf("Any time", "Morning", "Afternoon", "Evening", "Night")
private val prayerOffsets = listOf(-30, -15, -10, 0, 10, 15, 20, 30, 45, 60)

/** " · 15 min after", " · 10 min before" or "" for the prayer time itself. */
private fun offsetLabel(min: Int) = when {
    min > 0 -> " · $min min after"
    min < 0 -> " · ${-min} min before"
    else -> ""
}
