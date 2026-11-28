package com.hos.app.feature.budget

import com.hos.app.core.i18n.tr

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
        ScreenHeader(tr("Wallets"), subtitle = tr("Available money and savings"), onBack = onBack) {
            IconAction(HosIcons.Plus, tr("New wallet")) { editing = Wallet(name = "", sortOrder = wallets.size) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            item(key = "liquidTitle") {
                SectionTitle(tr("Available · {0}", settings.money(wallets.totalOf(WalletKind.LIQUID))))
                Text(tr("Money you can spend any time. This is your Home balance."), fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            }
            items(liquid, key = { it.wallet.id }) { wb -> WalletRow(wb, settings, null, today) { editing = wb.wallet } }
            item(key = "savingsTitle") {
                SectionTitle(tr("Savings · {0}", settings.money(wallets.totalOf(WalletKind.SAVINGS))), Modifier.padding(top = 12.dp))
                Text(tr("Put away for later. Not counted in your balance. Add a goal to track progress."), fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            }
            if (savings.isEmpty()) item(key = "savingsEmpty") {
                PillButton(tr("Add a savings account"), { editing = Wallet(name = "", kind = WalletKind.SAVINGS, emoji = "savings", sortOrder = wallets.size) },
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
                Text(listOfNotNull(w.currency, goalTitle, tr("hidden from total").takeIf { w.isHidden }, tr("archived").takeIf { w.isArchived }).joinToString(" · "), fontSize = 12.sp, color = c.faint)
            }
            Text(fmt(wb.balance), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (wb.balance < 0) c.terra else c.text)
        }
        val goal = w.goalMinor?.takeIf { it > 0 } ?: return@Column
        ProgressBar((wb.balance.toFloat() / goal).coerceIn(0f, 1f), Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp))
        val perMonth = w.goalEpochDay?.let { BudgetMath.savingsPerMonth(goal, wb.balance, today, it) }
        Text(
            when {
                wb.balance >= goal -> tr("Goal of {0} reached", fmt(goal))
                perMonth != null -> tr("{0} to go · save {1}/month to reach it by {2}", fmt(goal - wb.balance), fmt(perMonth), Dates.shortDate(w.goalEpochDay))
                w.goalEpochDay != null -> tr("{0} to go · deadline passed", fmt(goal - wb.balance))
                else -> tr("{0} to go of {1}", fmt(goal - wb.balance), fmt(goal))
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
        title = { Text(if (initial.id == 0L) tr("New wallet") else tr("Edit wallet"), color = c.text) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Segmented(listOf(tr("Available"), tr("Savings")), w.kind, { w = w.copy(kind = it) }, Modifier.padding(bottom = 8.dp))
                HosTextField(w.name, { w = w.copy(name = it) }, if (w.kind == WalletKind.SAVINGS) tr("Name, e.g. Emergency fund") else tr("Name, e.g. bKash"))
                HosTextField(initialText, { initialText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == '-' } }, tr("Starting balance"), keyboardType = KeyboardType.Decimal)
                if (w.kind == WalletKind.SAVINGS) {
                    HosTextField(goalText, { goalText = it.filter { ch -> ch.isDigit() || ch == '.' } }, tr("Savings goal (optional)"), keyboardType = KeyboardType.Decimal)
                    ValueRow(tr("Reach by"), w.goalEpochDay?.let { Dates.shortDate(it) } ?: tr("No deadline"), { picker = "date" }, HosIcons.Calendar)
                    if (goals.isNotEmpty()) ValueRow(tr("Life goal"), goals.firstOrNull { it.id == w.goalId }?.title ?: tr("None"), { picker = "goal" }, HosIcons.Target)
                }
                HosTextField(w.currency, { w = w.copy(currency = it.uppercase().take(4)) }, tr("Currency code"))
                HosTextField(rateText, { rateText = it.filter { ch -> ch.isDigit() || ch == '.' } }, "1 ${w.currency} = ? in main currency", keyboardType = KeyboardType.Decimal)
                IconPicker(w.emoji) { w = w.copy(emoji = it) }
                ColorPicker(w.color) { w = w.copy(color = it) }
                SwitchRow(tr("Hide from total"), w.isHidden, { w = w.copy(isHidden = it) })
                if (initial.id != 0L) SwitchRow(tr("Archived"), w.isArchived, { w = w.copy(isArchived = it) })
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
            }) { Text(tr("Save"), color = c.sage) }
        },
        dismissButton = {
            Row {
                if (initial.id != 0L) TextButton(onClick = {
                    scope.launch {
                        if (!app.money.deleteWalletIfUnused(initial)) snackbar?.show(tr("Wallet has records — archive it instead"))
                    }
                    onDismiss()
                }) { Text(tr("Delete"), color = c.terra) }
                TextButton(onClick = onDismiss) { Text(tr("Cancel"), color = c.dim) }
            }
        },
    )
    when (picker) {
        "date" -> DayPickerDialog(w.goalEpochDay ?: (Dates.today() + 365), { w = w.copy(goalEpochDay = it) }, { picker = null })
        "goal" -> ChoiceDialog(tr("Life goal"), listOf(tr("None")) + goals.map { it.title }, goals.indexOfFirst { it.id == w.goalId } + 1,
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
        ScreenHeader(tr("Categories"), onBack = onBack) {
            IconAction(HosIcons.Plus, tr("New category")) { editing = Category(name = "", emoji = "other", type = type, sortOrder = list.size) }
        }
        Segmented(listOf(tr("Expense"), tr("Income")), type, { type = it }, Modifier.padding(horizontal = 16.dp))
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            items(list, key = { it.id }) { cat ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).clickable { editing = cat }.padding(12.dp),
                ) {
                    IconBadge(cat.emoji, paletteColor(cat.color), 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(cat.name + if (cat.isArchived) tr(" (archived)") else "", fontSize = 15.sp, color = if (cat.isArchived) c.faint else c.text)
                }
            }
        }
    }
    editing?.let { initial ->
        val scope = rememberCoroutineScope()
        var cat by remember(initial) { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { editing = null }, shape = DialogShape, containerColor = c.card,
            title = { Text(if (initial.id == 0L) tr("New category") else tr("Edit category"), color = c.text) },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    HosTextField(cat.name, { cat = cat.copy(name = it) }, tr("Name"))
                    IconPicker(cat.emoji) { cat = cat.copy(emoji = it) }
                    ColorPicker(cat.color) { cat = cat.copy(color = it) }
                    if (initial.id != 0L) SwitchRow(tr("Archived"), cat.isArchived, { cat = cat.copy(isArchived = it) }, tr("Hidden from pickers, records kept"))
                }
            },
            confirmButton = {
                TextButton(enabled = cat.name.isNotBlank(), onClick = { scope.launch { dao.upsertCategory(cat.copy(name = cat.name.trim())) }; editing = null }) {
                    Text(tr("Save"), color = c.sage)
                }
            },
            dismissButton = {
                Row {
                    if (initial.id != 0L) TextButton(onClick = { scope.launch { dao.deleteCategory(initial) }; editing = null }) { Text(tr("Delete"), color = c.terra) }
                    TextButton(onClick = { editing = null }) { Text(tr("Cancel"), color = c.dim) }
                }
            },
        )
    }
}

@Composable
fun RecurringScreen(app: HosApplication, onBack: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.moneyDao()
    val scope = rememberCoroutineScope()
    val list by dao.observeRecurring().collectAsStateWithLifecycle(emptyList())
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(tr("Recurring records"), subtitle = tr("Added automatically when due"), onBack = onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            if (list.isEmpty()) item { Text(tr("Set \"Repeat\" when adding a record to make it recurring."), color = c.faint, fontSize = 13.sp) }
            items(list, key = { it.id }) { r ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(r.title.ifBlank { if (r.type == TxnType.INCOME) tr("Income") else if (r.type == TxnType.EXPENSE) tr("Expense") else tr("Transfer") }, fontSize = 15.sp, color = c.text)
                        Text(tr("{0} · next {1}", Dates.unitName(r.unit, r.every), Dates.relativeDay(Dates.dayOf(r.nextMillis))), fontSize = 12.sp, color = c.faint)
                    }
                    Text(settings.money(if (r.type == TxnType.EXPENSE) -r.amountMinor else r.amountMinor, signed = r.type != TxnType.TRANSFER), fontSize = 14.sp,
                        color = if (r.type == TxnType.EXPENSE) c.terra else c.sage)
                    IconAction(HosIcons.Trash, tr("Stop repeating"), { scope.launch { app.money.deleteRecurring(r) } }, tint = c.faint)
                }
            }
        }
    }
}
