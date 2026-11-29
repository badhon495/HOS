package com.hos.app.feature.budget

import com.hos.app.ui.HosCard
import androidx.compose.runtime.produceState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.Category
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.Wallet
import com.hos.app.core.database.WalletBalance
import com.hos.app.core.database.WalletKind
import com.hos.app.core.database.totalOf
import com.hos.app.core.money.BudgetMath
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ProgressBar
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.ValueRow
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import com.hos.app.ui.ColorPicker
import com.hos.app.ui.IconBadge
import com.hos.app.ui.IconPicker
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.IconAction
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.EmptyState
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.Segmented
import com.hos.app.ui.SwitchRow
import com.hos.app.ui.money
import com.hos.app.ui.paletteColor
import com.hos.app.ui.theme.DialogShape
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import kotlinx.coroutines.launch

@Composable
fun WalletsScreen(app: HosApplication, onBack: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.moneyDao()
    val wallets by dao.observeWalletBalances().collectAsStateWithLifecycle(emptyList())
    val goals by app.database.habitDao().observeGoals().collectAsStateWithLifecycle(emptyList())
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    var editing by remember { mutableStateOf<Wallet?>(null) }
    val today = remember { Dates.today() }
    val (savings, liquid) = wallets.partition { it.wallet.kind == WalletKind.SAVINGS }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Wallets", subtitle = "Available money and savings", onBack = onBack) {
            IconAction(HosIcons.Plus, "New wallet") { editing = Wallet(name = "", sortOrder = wallets.size) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            item(key = "liquidTitle") {
                SectionTitle("Available · ${settings.money(wallets.totalOf(WalletKind.LIQUID))}")
                Text("Money you can spend any time. This is your Home balance.", fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            }
            items(liquid, key = { it.wallet.id }) { wb -> WalletRow(wb, settings, null, today) { editing = wb.wallet } }
            item(key = "savingsTitle") {
                SectionTitle("Savings · ${settings.money(wallets.totalOf(WalletKind.SAVINGS))}", Modifier.padding(top = 12.dp))
                Text("Put away for later. Not counted in your balance. Add a goal to track progress.", fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            }
            if (savings.isEmpty()) item(key = "savingsEmpty") {
                PillButton("Add a savings account", { editing = Wallet(name = "", kind = WalletKind.SAVINGS, emoji = "savings", sortOrder = wallets.size) },
                    Modifier.fillMaxWidth().padding(vertical = 4.dp), PillStyle.TONAL)
            }
            items(savings, key = { it.wallet.id }) { wb ->
                WalletRow(wb, settings, goals.firstOrNull { it.id == wb.wallet.goalId }?.title, today) { editing = wb.wallet }
            }
        }
    }
    editing?.let { w -> WalletDialog(app, w, goals) { editing = null } }
}

@Composable
private fun WalletRow(wb: WalletBalance, settings: AppSettings, goalTitle: String?, today: Long, onClick: () -> Unit) {
    val c = HosTheme.colors
    val w = wb.wallet
    val symbol = if (w.rateToMain == 1.0) settings.currencySymbol else w.currency + " "
    fun fmt(minor: Long) = Money.format(minor, symbol, settings.symbolAfter, settings.privacyMode)
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(ListRowShape).background(c.card).clickable(onClick = onClick).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(w.emoji, paletteColor(w.color))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(w.name, fontSize = 15.sp, color = if (w.isArchived) c.faint else c.text)
                Text(listOfNotNull(w.currency, goalTitle, "hidden from total".takeIf { w.isHidden }, "archived".takeIf { w.isArchived }).joinToString(" · "), fontSize = 12.sp, color = c.faint)
            }
            Text(fmt(wb.balance), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (wb.balance < 0) c.terra else c.text)
        }
        val goal = w.goalMinor?.takeIf { it > 0 } ?: return@Column
        ProgressBar((wb.balance.toFloat() / goal).coerceIn(0f, 1f), Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp))
        val perMonth = w.goalEpochDay?.let { BudgetMath.savingsPerMonth(goal, wb.balance, today, it) }
        Text(
            when {
                wb.balance >= goal -> "Goal of ${fmt(goal)} reached"
                perMonth != null -> "${fmt(goal - wb.balance)} to go · save ${fmt(perMonth)}/month to reach it by ${Dates.shortDate(w.goalEpochDay)}"
                w.goalEpochDay != null -> "${fmt(goal - wb.balance)} to go · deadline passed"
                else -> "${fmt(goal - wb.balance)} to go of ${fmt(goal)}"
            },
            fontSize = 12.sp, color = c.dim,
        )
    }
}

@Composable
private fun WalletDialog(app: HosApplication, initial: Wallet, goals: List<LifeGoal>, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var w by remember { mutableStateOf(initial) }
    var initialText by remember { mutableStateOf(Money.toInput(initial.initialMinor)) }
    var rateText by remember { mutableStateOf(initial.rateToMain.toString()) }
    var goalText by remember { mutableStateOf(initial.goalMinor?.let { Money.toInput(it) } ?: "") }
    var picker by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss, shape = DialogShape, containerColor = c.card,
        title = { Text(if (initial.id == 0L) "New wallet" else "Edit wallet", color = c.text) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Segmented(listOf("Available", "Savings"), w.kind, { w = w.copy(kind = it) }, Modifier.padding(bottom = 8.dp))
                HosTextField(w.name, { w = w.copy(name = it) }, if (w.kind == WalletKind.SAVINGS) "Name, e.g. Emergency fund" else "Name, e.g. bKash")
                HosTextField(initialText, { initialText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == '-' } }, "Starting balance", keyboardType = KeyboardType.Decimal)
                if (w.kind == WalletKind.SAVINGS) {
                    HosTextField(goalText, { goalText = it.filter { ch -> ch.isDigit() || ch == '.' } }, "Savings goal (optional)", keyboardType = KeyboardType.Decimal)
                    ValueRow("Reach by", w.goalEpochDay?.let { Dates.shortDate(it) } ?: "No deadline", { picker = "date" }, HosIcons.Calendar)
                    if (goals.isNotEmpty()) ValueRow("Life goal", goals.firstOrNull { it.id == w.goalId }?.title ?: "None", { picker = "goal" }, HosIcons.Target)
                }
                HosTextField(w.currency, { w = w.copy(currency = it.uppercase().take(4)) }, "Currency code")
                HosTextField(rateText, { rateText = it.filter { ch -> ch.isDigit() || ch == '.' } }, "1 ${w.currency} = ? in main currency", keyboardType = KeyboardType.Decimal)
                IconPicker(w.emoji) { w = w.copy(emoji = it) }
                ColorPicker(w.color) { w = w.copy(color = it) }
                SwitchRow("Hide from total", w.isHidden, { w = w.copy(isHidden = it) })
                if (initial.id != 0L) SwitchRow("Archived", w.isArchived, { w = w.copy(isArchived = it) })
            }
        },
        confirmButton = {
            TextButton(enabled = w.name.isNotBlank(), onClick = {
                val savings = w.kind == WalletKind.SAVINGS
                val saved = w.copy(name = w.name.trim(), initialMinor = initialText.toDoubleOrNull()?.let { Money.toMinor(it) } ?: 0,
                    rateToMain = rateText.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0,
                    // Goal fields only mean something on savings accounts.
                    goalMinor = goalText.toDoubleOrNull()?.takeIf { savings && it > 0 }?.let { Money.toMinor(it) },
                    goalEpochDay = w.goalEpochDay.takeIf { savings }, goalId = w.goalId.takeIf { savings })
                scope.launch { app.database.moneyDao().upsertWallet(saved) }
                onDismiss()
            }) { Text("Save", color = c.sage) }
        },
        dismissButton = {
            Row {
                if (initial.id != 0L) TextButton(onClick = {
                    scope.launch {
                        if (!app.money.deleteWalletIfUnused(initial)) snackbar?.show("Wallet has records — archive it instead")
                    }
                    onDismiss()
                }) { Text("Delete", color = c.terra) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = c.dim) }
            }
        },
    )
    when (picker) {
        "date" -> DayPickerDialog(w.goalEpochDay ?: (Dates.today() + 365), { w = w.copy(goalEpochDay = it) }, { picker = null })
        "goal" -> ChoiceDialog("Life goal", listOf("None") + goals.map { it.title }, goals.indexOfFirst { it.id == w.goalId } + 1,
            { w = w.copy(goalId = if (it == 0) null else goals[it - 1].id) }, { picker = null })
    }
}

@Composable
fun CategoriesScreen(app: HosApplication, onBack: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.moneyDao()
    val all by dao.observeCategories().collectAsStateWithLifecycle(emptyList())
    var type by remember { mutableIntStateOf(TxnType.EXPENSE) }
    var editing by remember { mutableStateOf<Category?>(null) }
    val list = all.filter { it.type == type }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Categories", onBack = onBack) {
            IconAction(HosIcons.Plus, "New category") { editing = Category(name = "", emoji = "other", type = type, sortOrder = list.size) }
        }
        Segmented(listOf("Expense", "Income"), type, { type = it }, Modifier.padding(horizontal = 16.dp))
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            items(list, key = { it.id }) { cat ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).clickable { editing = cat }.padding(12.dp),
                ) {
                    IconBadge(cat.emoji, paletteColor(cat.color), 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(cat.name + if (cat.isArchived) " (archived)" else "", fontSize = 15.sp, color = if (cat.isArchived) c.faint else c.text)
                }
            }
        }
    }
    editing?.let { initial ->
        val scope = rememberCoroutineScope()
        var cat by remember(initial) { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { editing = null }, shape = DialogShape, containerColor = c.card,
            title = { Text(if (initial.id == 0L) "New category" else "Edit category", color = c.text) },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    HosTextField(cat.name, { cat = cat.copy(name = it) }, "Name")
                    IconPicker(cat.emoji) { cat = cat.copy(emoji = it) }
                    ColorPicker(cat.color) { cat = cat.copy(color = it) }
                    if (initial.id != 0L) SwitchRow("Archived", cat.isArchived, { cat = cat.copy(isArchived = it) }, "Hidden from pickers, records kept")
                }
            },
            confirmButton = {
                TextButton(enabled = cat.name.isNotBlank(), onClick = { scope.launch { dao.upsertCategory(cat.copy(name = cat.name.trim())) }; editing = null }) {
                    Text("Save", color = c.sage)
                }
            },
            dismissButton = {
                Row {
                    if (initial.id != 0L) TextButton(onClick = { scope.launch { dao.deleteCategory(initial) }; editing = null }) { Text("Delete", color = c.terra) }
                    TextButton(onClick = { editing = null }) { Text("Cancel", color = c.dim) }
                }
            },
        )
    }
}

@Composable
fun RecurringScreen(app: HosApplication, onBack: () -> Unit, onNewRecord: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.moneyDao()
    val scope = rememberCoroutineScope()
    val list by dao.observeRecurring().collectAsStateWithLifecycle(emptyList())
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Subscriptions & bills", subtitle = "Recurring records, added automatically when due", onBack = onBack)
        // Price changes: compare the two newest records each rule generated (they may have been edited).
        val lastTwo by produceState(emptyMap<Long, List<Long>>(), list) { value = list.associate { it.id to dao.lastRecurringAmounts(it.id) } }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            if (list.isEmpty()) item {
                EmptyState("receipt", "No subscriptions or bills", "Set \"Repeat\" when adding a record and it shows up here, added by itself when due.",
                    action = "New repeating record", onAction = onNewRecord)
            }
            val ongoing = list.filter { it.endMillis == null || it.endMillis > System.currentTimeMillis() }
            val out = ongoing.filter { it.type == TxnType.EXPENSE }.sumOf { com.hos.app.core.money.BudgetMath.monthlyEquivalent(it.amountMinor, it.unit, it.every) }
            val inc = ongoing.filter { it.type == TxnType.INCOME }.sumOf { com.hos.app.core.money.BudgetMath.monthlyEquivalent(it.amountMinor, it.unit, it.every) }
            if (out > 0 || inc > 0) item {
                HosCard(Modifier.padding(bottom = 10.dp)) {
                    Text("You pay", fontSize = 12.sp, color = c.dim)
                    Text("${settings.money(out)} a month", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = c.terra)
                    Text("${settings.money(out * 12)} a year · ${ongoing.count { it.type == TxnType.EXPENSE }} subscriptions and bills", fontSize = 12.sp, color = c.faint)
                    if (inc > 0) Text("Recurring income ${settings.money(inc)} a month", fontSize = 12.sp, color = c.sage, modifier = Modifier.padding(top = 6.dp))
                }
            }
            items(list, key = { it.id }) { r ->
                val amounts = lastTwo[r.id].orEmpty()
                val rise = if (r.type == TxnType.EXPENSE && amounts.size == 2 && amounts[0] > amounts[1]) amounts[1] else null
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(r.title.ifBlank { if (r.type == TxnType.INCOME) "Income" else if (r.type == TxnType.EXPENSE) "Expense" else "Transfer" }, fontSize = 15.sp, color = c.text)
                        Text("${Dates.unitName(r.unit, r.every)} · next ${Dates.relativeDay(Dates.dayOf(r.nextMillis))}", fontSize = 12.sp, color = c.faint)
                        if (rise != null) Text("Went up from ${settings.money(rise)} to ${settings.money(amounts[0])}", fontSize = 12.sp, color = c.terra)
                    }
                    Text(settings.money(if (r.type == TxnType.EXPENSE) -r.amountMinor else r.amountMinor, signed = r.type != TxnType.TRANSFER), fontSize = 14.sp,
                        color = if (r.type == TxnType.EXPENSE) c.terra else c.sage)
                    IconAction(HosIcons.Trash, "Stop repeating", { scope.launch { app.money.deleteRecurring(r) } }, tint = c.faint)
                }
            }
        }
    }
}
