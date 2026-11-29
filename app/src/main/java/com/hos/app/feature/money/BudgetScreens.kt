package com.hos.app.feature.budget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.database.Budget
import com.hos.app.core.database.BudgetType
import com.hos.app.core.database.PeriodUnit
import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Expression
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import com.hos.app.feature.home.TxnLine
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.IconAction
import com.hos.app.ui.PillButton
import com.hos.app.ui.ProgressBar
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.Segmented
import com.hos.app.ui.SwitchRow
import com.hos.app.ui.ValueRow
import com.hos.app.ui.money
import com.hos.app.ui.paletteColor
import com.hos.app.ui.theme.DisplayNumberStyle
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private val periodLabels = listOf("Daily", "Weekly", "Monthly", "Yearly")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BudgetEditorScreen(app: HosApplication, id: Long, onBack: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.moneyDao()
    val categories by dao.observeCategories().collectAsStateWithLifecycle(emptyList())
    val wallets by dao.observeWalletBalances().collectAsStateWithLifecycle(emptyList())
    val goals by remember { app.database.habitDao().observeGoals() }.collectAsStateWithLifecycle(emptyList())
    val activeGoals = goals.filter { !it.isArchived }
    var b by remember { mutableStateOf(Budget(name = "", targetMinor = 0, startEpochDay = java.time.LocalDate.now().withDayOfMonth(1).toEpochDay())) }
    var target by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(id == 0L) }
    var dialog by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { if (id != 0L) dao.budget(id)?.let { b = it; target = Money.toInput(it.targetMinor) }; loaded = true }

    val cats = BudgetMath.ids(b.categoryIds)
    val ws = BudgetMath.ids(b.walletIds)
    val targetMinor = Expression.evaluate(target)?.let { Money.toMinor(it) } ?: 0
    val valid = b.name.isNotBlank() && targetMinor > 0 && (b.unit != null || (b.endEpochDay ?: -1) >= b.startEpochDay)

    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader(if (id == 0L) "New budget" else "Edit budget", onBack = onBack)
        if (!loaded) return@Column
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Segmented(listOf("Spending limit", "Saving goal"), b.type, { b = b.copy(type = it) })
            HosTextField(b.name, { b = b.copy(name = it) }, if (b.type == BudgetType.SAVING) "Name, e.g. Eid trip" else "Name, e.g. Food & groceries")
            HosTextField(target, { target = it.filter { ch -> ch.isDigit() || ch == '.' } }, "Target amount", keyboardType = KeyboardType.Decimal)

            SectionTitle("Period")
            HosCard(padding = 8.dp) {
                SwitchRow("Repeats", b.unit != null, { b = b.copy(unit = if (it) PeriodUnit.MONTH else null, endEpochDay = if (it) null else b.startEpochDay + 30) })
                if (b.unit != null) ValueRow("Every", periodLabels[b.unit!!], { dialog = "period" }, HosIcons.Repeat)
                ValueRow("Starts", Dates.shortDate(b.startEpochDay), { dialog = "start" }, HosIcons.Calendar)
                if (b.unit == null) ValueRow("Ends", b.endEpochDay?.let { Dates.shortDate(it) } ?: "Pick", { dialog = "end" }, HosIcons.Calendar)
            }

            SectionTitle("Categories")
            Text(if (cats.isEmpty()) "All categories" else "${cats.size} selected", fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                categories.filter { !it.isArchived && (b.type == BudgetType.SAVING || it.type == TxnType.EXPENSE) }.forEach { cat ->
                    HosChip(cat.name, cat.id in cats, icon = cat.emoji, onClick = {
                        val next = if (cat.id in cats) cats - cat.id else cats + cat.id
                        b = b.copy(categoryIds = next.joinToString(","))
                    })
                }
            }
            SectionTitle("Wallets")
            Text(if (ws.isEmpty()) "All wallets" else "${ws.size} selected", fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                wallets.filter { !it.wallet.isArchived }.forEach { w ->
                    HosChip(w.wallet.name, w.wallet.id in ws, icon = w.wallet.emoji, onClick = {
                        val next = if (w.wallet.id in ws) ws - w.wallet.id else ws + w.wallet.id
                        b = b.copy(walletIds = next.joinToString(","))
                    })
                }
            }
            HosTextField(b.tags, { b = b.copy(tags = it.replace(" ", "")) }, "Only records with tags (optional, comma separated)")
            if (activeGoals.isNotEmpty()) HosCard(padding = 8.dp) {
                ValueRow("Life goal", activeGoals.firstOrNull { it.id == b.goalId }?.title ?: "None", { dialog = "goal" }, HosIcons.Target)
            }

            if (b.type == BudgetType.EXPENSE) {
                SectionTitle("Alert")
                Text(if (b.alertPercent == 0) "Only when over budget" else "Notify at ${b.alertPercent}% and when over", fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(start = 4.dp))
                Slider(
                    value = b.alertPercent.toFloat(), onValueChange = { b = b.copy(alertPercent = (it / 5).toInt() * 5) }, valueRange = 0f..95f,
                    colors = SliderDefaults.colors(thumbColor = c.sage, activeTrackColor = c.sage, inactiveTrackColor = c.track),
                )
            }
            if (b.unit != null) SwitchRow(
                "Roll over", b.rollover, { b = b.copy(rollover = it) },
                if (b.type == BudgetType.SAVING) "A shortfall is added to next period's target" else "What's left is added to next period; overspending is taken off",
            )
            if (id != 0L) SwitchRow("Archived", b.isArchived, { b = b.copy(isArchived = it) })
            Spacer(Modifier.height(24.dp))
        }
        PillButton("Save", {
            val saved = b.copy(name = b.name.trim(), targetMinor = targetMinor, lastAlertLevel = 0, lastAlertCycleStart = Long.MIN_VALUE)
            app.applicationScope.launch { dao.upsertBudget(saved); app.money.checkBudgetAlerts() }
            onBack()
        }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), enabled = valid)
    }
    when (dialog) {
        "goal" -> ChoiceDialog("Life goal", listOf("None") + activeGoals.map { it.title }, activeGoals.indexOfFirst { it.id == b.goalId } + 1,
            { i -> b = b.copy(goalId = if (i == 0) null else activeGoals[i - 1].id) }, { dialog = null })
        "period" -> ChoiceDialog("Repeats", periodLabels, b.unit ?: 2, { b = b.copy(unit = it) }, { dialog = null })
        "start" -> DayPickerDialog(b.startEpochDay, { b = b.copy(startEpochDay = it) }, { dialog = null })
        "end" -> DayPickerDialog(b.endEpochDay ?: b.startEpochDay, { b = b.copy(endEpochDay = it) }, { dialog = null })
    }
}

@Composable
fun BudgetDetailScreen(app: HosApplication, id: Long, nav: NavController) {
    val c = HosTheme.colors
    val dao = app.database.moneyDao()
    val scope = rememberCoroutineScope()
    val today = remember { Dates.today() }
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val budgets by dao.observeBudgets().collectAsStateWithLifecycle(null)
    var offset by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val b = budgets?.firstOrNull { it.id == id }
    LaunchedEffect(budgets) { if (budgets != null && b == null) nav.popBackStack() }
    if (b == null) return
    val ref = if (today < b.startEpochDay) b.startEpochDay else today
    val cycle = BudgetMath.cycle(b, ref, offset)
    val loaded by remember(b, cycle) {
        cycle?.let { dao.observeBetween(Dates.startOfDay(BudgetMath.loadFrom(b, it)), Dates.startOfDay(it.endDayExclusive)) } ?: flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList<TxnRow>())
    val start = cycle?.let { Dates.startOfDay(it.startDay) } ?: 0L
    val rows = loaded.filter { it.txn.epochMillis >= start }
    val matching = rows.filter { BudgetMath.contribution(b, it) != 0L }
    val total = BudgetMath.total(b, rows)
    val limit = cycle?.let { BudgetMath.limit(b, it, loaded) } ?: b.targetMinor
    val frac = if (limit > 0) total.toFloat() / limit else if (total > 0) 2f else 0f
    val over = b.type == BudgetType.EXPENSE && total > limit

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(b.name, subtitle = if (b.type == BudgetType.SAVING) "Saving goal" else "Spending limit", onBack = { nav.popBackStack() }) {
            IconAction(HosIcons.Edit, "Edit") { nav.navigate(Routes.budgetEdit(b.id)) }
            IconAction(HosIcons.Trash, "Delete", { confirm = true }, tint = c.terra)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item {
                HosCard {
                    if (b.unit != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconAction(HosIcons.ChevronLeft, "Previous period", { if (BudgetMath.cycle(b, ref, offset - 1) != null) offset-- })
                            Text(cycle?.let { "${Dates.shortDate(it.startDay)} – ${Dates.shortDate(it.lastDay)}" } ?: "", fontSize = 13.sp, color = c.dim,
                                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            IconAction(HosIcons.ChevronRight, "Next period", { if (offset < 0) offset++ })
                        }
                    } else cycle?.let { Text("${Dates.shortDate(it.startDay)} – ${Dates.shortDate(it.lastDay)}", fontSize = 13.sp, color = c.dim) }
                    Text(settings.money(total), style = DisplayNumberStyle, color = if (over) c.terra else c.text)
                    Text("${(frac * 100).toInt()}% of ${settings.money(limit)}", fontSize = 13.sp, color = c.dim)
                    if (limit != b.targetMinor) Text(
                        "${settings.money(b.targetMinor)} + ${settings.money(limit - b.targetMinor, signed = true)} rolled over from last period",
                        fontSize = 12.sp, color = c.faint,
                    )
                    Spacer(Modifier.height(10.dp))
                    ProgressBar(frac, color = if (over) c.terra else c.sage, height = 10.dp)
                    if (cycle != null && offset == 0 && b.type == BudgetType.EXPENSE) {
                        Text(
                            if (over) "Over by ${settings.money(total - limit)}"
                            else "${settings.money(limit - total)} left · ${settings.money(BudgetMath.safePerDay(limit, total, cycle, today))} per day for ${(cycle.endDayExclusive - today).coerceAtLeast(1)} days",
                            fontSize = 13.sp, color = if (over) c.terra else c.sage, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            item { SectionTitle("Records (${matching.size})") }
            items(matching, key = { it.txn.id }) { r -> TxnLine(r, settings) { nav.navigate(Routes.txn(id = r.txn.id)) } }
        }
    }
    if (confirm) ConfirmDialog("Delete budget?", "Records are kept.", "Delete", { scope.launch { dao.deleteBudget(b) } }, { confirm = false })
}
