package com.hos.app.feature.budget

import com.hos.app.core.i18n.tr

import com.hos.app.ui.appIcon
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.database.Budget
import com.hos.app.core.database.BudgetType
import com.hos.app.core.database.Debt
import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.WalletBalance
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Cycle
import com.hos.app.core.time.Dates
import com.hos.app.feature.home.TxnLine
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.IconBadge
import com.hos.app.ui.EmptyState
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.IconAction
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ProgressBar
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.Segmented
import com.hos.app.ui.money
import com.hos.app.ui.paletteColor
import com.hos.app.ui.revealWhenLoaded
import com.hos.app.ui.tapAndHold
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import com.hos.app.ui.theme.PillShape
import java.time.LocalDate
import kotlin.math.roundToLong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class BudgetProgress(val budget: Budget, val cycle: Cycle?, val total: Long, val safePerDay: Long)

@Immutable
data class BudgetUiState(
    val isLoaded: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val month: LocalDate = LocalDate.now().withDayOfMonth(1),
    val wallets: List<WalletBalance> = emptyList(),
    val records: List<TxnRow> = emptyList(),
    val budgets: List<BudgetProgress> = emptyList(),
    val sixMonths: List<TxnRow> = emptyList(),
)

fun cycleMillis(c: Cycle) = Dates.startOfDay(c.startDay) to Dates.startOfDay(c.endDayExclusive)

/** Live progress for every budget; one indexed range query per budget cycle. */
@OptIn(ExperimentalCoroutinesApi::class)
fun observeBudgetProgress(app: HosApplication, today: Long): Flow<List<BudgetProgress>> {
    val dao = app.database.moneyDao()
    return dao.observeBudgets().flatMapLatest { budgets ->
        if (budgets.isEmpty()) return@flatMapLatest flowOf(emptyList())
        combine(budgets.map { b ->
            val cycle = BudgetMath.cycle(b, today) ?: BudgetMath.cycle(b, b.startEpochDay)
            if (cycle == null) flowOf(BudgetProgress(b, null, 0, 0))
            else {
                val (from, to) = cycleMillis(cycle)
                kotlinx.coroutines.flow.flow {
                    dao.observeBetween(from, to).collect { rows ->
                        val total = BudgetMath.total(b, rows)
                        emit(BudgetProgress(b, cycle, total, BudgetMath.safePerDay(b.targetMinor, total, cycle, today)))
                    }
                }
            }
        }) { it.toList() }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModel(private val app: HosApplication) : ViewModel() {
    val today = Dates.today()
    val month = MutableStateFlow(LocalDate.now().withDayOfMonth(1))
    private val dao = app.database.moneyDao()

    private val records = month.flatMapLatest { m ->
        dao.observeBetween(Dates.startOfDay(m.toEpochDay()), Dates.startOfDay(m.plusMonths(1).toEpochDay()))
    }
    private val six = month.flatMapLatest { m ->
        dao.observeBetween(Dates.startOfDay(m.minusMonths(5).toEpochDay()), Dates.startOfDay(m.plusMonths(1).toEpochDay()))
    }

    val state = combine(
        combine(app.prefs.settings, month, ::Pair),
        dao.observeWalletBalances(), records, observeBudgetProgress(app, today), six,
    ) { (s, m), wallets, recs, budgets, sixRows ->
        BudgetUiState(true, s, m, wallets.filter { !it.wallet.isArchived }, recs, budgets, sixRows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BudgetUiState())

    fun shiftMonth(by: Long) { month.value = month.value.plusMonths(by) }
    fun delete(ids: List<Long>) = app.applicationScope.launch { app.money.deleteTxns(ids) }
}

@Composable
fun BudgetScreen(app: HosApplication, nav: NavController) {
    val vm: BudgetViewModel = viewModel { BudgetViewModel(app) }
    val s by vm.state.collectAsStateWithLifecycle()
    val c = HosTheme.colors
    var tab by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var query by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf<Int?>(null) }
    var searching by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val debts by remember { app.database.moneyDao().observeDebts() }.collectAsStateWithLifecycle(emptyList())
    var debt by remember { mutableStateOf<Debt?>(null) }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        if (selected.isNotEmpty()) {
            ScreenHeader(tr("{0} selected", selected.size), onBack = { selected = emptySet() }) {
                IconAction(HosIcons.Trash, tr("Delete selected"), { confirmDelete = true }, tint = c.terra)
            }
        } else {
            ScreenHeader(tr("Budget")) {
                IconAction(HosIcons.Search, tr("Search")) { searching = !searching; if (!searching) query = "" }
                IconAction(HosIcons.Wallet, "Wallets") { nav.navigate(Routes.WALLETS) }
                IconAction(HosIcons.Grid, "Categories") { nav.navigate(Routes.CATEGORIES) }
                IconAction(HosIcons.Repeat, "Recurring") { nav.navigate(Routes.RECURRING) }
            }
        }
        Segmented(listOf(tr("Records"), tr("Budgets"), tr("Stats"), tr("Debts")), tab, { tab = it }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize().revealWhenLoaded(s.isLoaded),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        ) {
            when (tab) {
                0 -> recordsTab(s, vm, nav, query, typeFilter, searching, selected,
                    onQuery = { query = it }, onType = { typeFilter = it },
                    onSelect = { id -> selected = if (id in selected) selected - id else selected + id })
                1 -> budgetsTab(s, nav)
                2 -> statsTab(s, vm)
                else -> debtsTab(debts, s.settings, vm.today) { debt = it }
            }
        }
    }
    if (tab != 1 && selected.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomEnd) {
            if (tab == 3) PillButton(tr("New debt"), { debt = Debt(person = "", amountMinor = 0, iOwe = false) }, icon = HosIcons.Plus)
            else PillButton("Record", { nav.navigate(Routes.txn()) }, icon = HosIcons.Plus)
        }
    }
    debt?.let { DebtDialog(app, it, s.wallets) { debt = null } }
    if (confirmDelete) {
        ConfirmDialog(tr("Delete {0} records?", selected.size), tr("Wallet balances will update."), tr("Delete"), {
            vm.delete(selected.toList()); selected = emptySet()
        }, { confirmDelete = false })
    }
}

@Composable
private fun MonthSwitcher(month: LocalDate, onShift: (Long) -> Unit) {
    val c = HosTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        IconAction(HosIcons.ChevronLeft, tr("Previous month"), { onShift(-1) })
        Text(Dates.month(month.toEpochDay()), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconAction(HosIcons.ChevronRight, tr("Next month"), { onShift(1) })
    }
}

private fun LazyListScope.recordsTab(
    s: BudgetUiState, vm: BudgetViewModel, nav: NavController, query: String, typeFilter: Int?, searching: Boolean, selected: Set<Long>,
    onQuery: (String) -> Unit, onType: (Int?) -> Unit, onSelect: (Long) -> Unit,
) {
    item(key = "wallets") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(s.wallets, key = { it.wallet.id }) { w ->
                val c = HosTheme.colors
                Column(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(22.dp))
                        .clickable { nav.navigate(Routes.WALLETS) }.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(appIcon(w.wallet.emoji), null, tint = paletteColor(w.wallet.color), modifier = Modifier.size(14.dp))
                        Text(" " + w.wallet.name, fontSize = 12.sp, color = c.dim)
                    }
                    Text(
                        (if (w.wallet.currency != "BDT" || w.wallet.rateToMain != 1.0) w.wallet.currency + " " else "") +
                            com.hos.app.core.money.Money.format(w.balance, "", false, s.settings.privacyMode),
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text,
                    )
                }
            }
        }
    }
    item(key = "month") { MonthSwitcher(s.month, vm::shiftMonth) }
    item(key = "summary") {
        val c = HosTheme.colors
        val inc = s.records.filter { it.txn.type == TxnType.INCOME }.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
        val exp = s.records.filter { it.txn.type == TxnType.EXPENSE }.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
        HosCard {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Summary(tr("Income"), s.settings.money(inc), c.sage)
                Summary(tr("Expense"), s.settings.money(exp), c.terra)
                Summary(tr("Net"), s.settings.money(inc - exp, signed = true), c.text)
            }
        }
    }
    if (searching) {
        item(key = "search") {
            val c = HosTheme.colors
            OutlinedTextField(
                value = query, onValueChange = onQuery, singleLine = true, shape = PillShape,
                placeholder = { Text(tr("Search title, note, category, #tag"), color = c.faint) },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.sage, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text, focusedContainerColor = c.card, unfocusedContainerColor = c.card),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
        }
    }
    item(key = "types") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
            HosChip(tr("All"), typeFilter == null, { onType(null) })
            HosChip(tr("Expense"), typeFilter == TxnType.EXPENSE, { onType(TxnType.EXPENSE) })
            HosChip(tr("Income"), typeFilter == TxnType.INCOME, { onType(TxnType.INCOME) })
            HosChip(tr("Transfer"), typeFilter == TxnType.TRANSFER, { onType(TxnType.TRANSFER) })
        }
    }
    val q = query.trim().lowercase()
    val rows = s.records.filter { r ->
        (typeFilter == null || r.txn.type == typeFilter) &&
            (q.isEmpty() || listOf(r.txn.title, r.txn.note, r.catName ?: "", r.txn.tags, r.walletName).any { it.lowercase().contains(q.removePrefix("#")) })
    }
    if (rows.isEmpty()) {
        item(key = "empty") { EmptyState("receipt", tr("No records"), tr("Tap Record to add income, an expense or a transfer.")) }
    }
    rows.groupBy { Dates.dayOf(it.txn.epochMillis) }.forEach { (day, dayRows) ->
        item(key = "d$day") {
            val c = HosTheme.colors
            val net = dayRows.sumOf { r -> when (r.txn.type) { TxnType.INCOME -> r.txn.amountMinor; TxnType.EXPENSE -> -r.txn.amountMinor; else -> 0L } }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp, start = 4.dp, end = 4.dp)) {
                Text(Dates.relativeDay(day), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.dim, modifier = Modifier.weight(1f))
                Text(s.settings.money(net, signed = true), fontSize = 13.sp, color = c.faint)
            }
        }
        items(dayRows, key = { it.txn.id }) { r ->
            val c = HosTheme.colors
            Box(
                Modifier.clip(ListRowShape).background(if (r.txn.id in selected) c.sageSoft else c.card)
                    .tapAndHold(onClick = { if (selected.isNotEmpty()) onSelect(r.txn.id) else nav.navigate(Routes.txn(id = r.txn.id)) }, onLongClick = { onSelect(r.txn.id) })
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            ) {
                TxnLine(r, s.settings) { if (selected.isNotEmpty()) onSelect(r.txn.id) else nav.navigate(Routes.txn(id = r.txn.id)) }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun Summary(label: String, value: String, color: Color) {
    Column {
        Text(label, fontSize = 12.sp, color = HosTheme.colors.dim)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

private fun LazyListScope.budgetsTab(s: BudgetUiState, nav: NavController) {
    item(key = "add") {
        PillButton("New budget", { nav.navigate(Routes.budgetEdit()) }, Modifier.padding(vertical = 10.dp), PillStyle.TONAL, HosIcons.Plus)
    }
    val active = s.budgets.filter { !it.budget.isArchived }
    if (active.isEmpty()) {
        item(key = "empty") { EmptyState("savings", tr("No budgets yet"), tr("Set a monthly limit for food, or save toward a trip.")) }
    }
    items(active, key = { it.budget.id }) { p -> BudgetCard(p, s.settings, Modifier.padding(bottom = 10.dp)) { nav.navigate(Routes.budgetDetail(p.budget.id)) } }
    val archived = s.budgets.filter { it.budget.isArchived }
    if (archived.isNotEmpty()) {
        item(key = "archTitle") { SectionTitle(tr("Archived")) }
        items(archived, key = { "a${it.budget.id}" }) { p -> BudgetCard(p, s.settings, Modifier.padding(bottom = 10.dp)) { nav.navigate(Routes.budgetDetail(p.budget.id)) } }
    }
}

@Composable
fun BudgetCard(p: BudgetProgress, settings: AppSettings, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = HosTheme.colors
    val b = p.budget
    val saving = b.type == BudgetType.SAVING
    val frac = if (b.targetMinor > 0) p.total.toFloat() / b.targetMinor else 0f
    val over = !saving && frac > 1f
    HosCard(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(if (saving) "savings" else "receipt", if (saving) c.sage else c.terra, 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(b.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                p.cycle?.let { Text("${Dates.shortDate(it.startDay)} – ${Dates.shortDate(it.lastDay)}", fontSize = 12.sp, color = c.faint) }
            }
            Text("${(frac * 100).toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (over) c.terra else c.text)
        }
        Spacer(Modifier.height(10.dp))
        ProgressBar(frac, color = if (over) c.terra else if (saving) c.sage else c.sageMid)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(tr("{0} of {1}", settings.money(p.total), settings.money(b.targetMinor)), fontSize = 12.sp, color = c.dim, modifier = Modifier.weight(1f))
            if (!saving && p.cycle != null && !over) Text(tr("{0}/day left", settings.money(p.safePerDay)), fontSize = 12.sp, color = c.sage)
            if (over) Text(tr("Over by {0}", settings.money(p.total - b.targetMinor)), fontSize = 12.sp, color = c.terra)
        }
    }
}

private fun LazyListScope.statsTab(s: BudgetUiState, vm: BudgetViewModel) {
    item(key = "month") { MonthSwitcher(s.month, vm::shiftMonth) }
    val expenses = s.records.filter { it.txn.type == TxnType.EXPENSE }
    val byCat = expenses.groupBy { it.txn.categoryId }.map { (_, rows) ->
        Triple(rows.first().catName ?: tr("Uncategorised"), rows.first().catEmoji ?: "other", rows.first().catColor ?: 10) to
            rows.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
    }.sortedByDescending { it.second }
    val total = byCat.sumOf { it.second }
    item(key = "donut") {
        HosCard {
            Text(tr("Spending by category"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = HosTheme.colors.text)
            Spacer(Modifier.height(12.dp))
            if (total == 0L) Text(tr("No expenses this month."), color = HosTheme.colors.faint, fontSize = 13.sp)
            else Donut(byCat.map { paletteColor(it.first.third) to it.second }, s.settings.money(total))
            byCat.forEach { (cat, amount) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Icon(appIcon(cat.second), null, tint = paletteColor(cat.third), modifier = Modifier.size(16.dp))
                    Text("  ${cat.first}", fontSize = 13.sp, color = HosTheme.colors.text, modifier = Modifier.weight(1f))
                    Text("${(amount * 100 / total)}%", fontSize = 12.sp, color = HosTheme.colors.faint, modifier = Modifier.padding(end = 10.dp))
                    Text(s.settings.money(amount), fontSize = 13.sp, color = HosTheme.colors.text)
                }
            }
        }
    }
    item(key = "daily") {
        val days = s.month.lengthOfMonth()
        val start = s.month.toEpochDay()
        val perDay = LongArray(days)
        expenses.forEach { val d = (Dates.dayOf(it.txn.epochMillis) - start).toInt(); if (d in 0 until days) perDay[d] += (it.txn.amountMinor * it.walletRate).roundToLong() }
        HosCard(Modifier.padding(top = 12.dp)) {
            Text(tr("Daily spending"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = HosTheme.colors.text)
            Spacer(Modifier.height(12.dp))
            Bars(perDay.map { listOf(HosTheme.colors.terra to it) }, height = 100)
        }
    }
    item(key = "six") {
        val months = (5 downTo 0).map { s.month.minusMonths(it.toLong()) }
        val data = months.map { m ->
            val from = Dates.startOfDay(m.toEpochDay()); val to = Dates.startOfDay(m.plusMonths(1).toEpochDay())
            val rows = s.sixMonths.filter { it.txn.epochMillis in from until to }
            val inc = rows.filter { it.txn.type == TxnType.INCOME }.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
            val exp = rows.filter { it.txn.type == TxnType.EXPENSE }.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
            listOf(HosTheme.colors.sage to inc, HosTheme.colors.terra to exp)
        }
        HosCard(Modifier.padding(top = 12.dp)) {
            Text(tr("Income vs expense · 6 months"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = HosTheme.colors.text)
            Spacer(Modifier.height(12.dp))
            Bars(data, height = 120, labels = months.map { it.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase) })
        }
    }
}

@Composable
private fun Donut(slices: List<Pair<Color, Long>>, center: String) {
    val c = HosTheme.colors
    val total = slices.sumOf { it.second }.toFloat()
    Box(Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = tr("Spending total {0}", center) }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(160.dp)) {
            val stroke = 26.dp.toPx()
            var start = -90f
            slices.forEach { (color, v) ->
                val sweep = 360f * v / total
                drawArc(color, start, (sweep - 1.5f).coerceAtLeast(0.5f), false, Offset(stroke / 2, stroke / 2), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
                start += sweep
            }
        }
        Text(center, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
    }
}

/** Grouped bar chart: one group per entry, one bar per (colour, value). */
@Composable
private fun Bars(groups: List<List<Pair<Color, Long>>>, height: Int, labels: List<String>? = null) {
    val c = HosTheme.colors
    val max = groups.flatten().maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    Canvas(Modifier.fillMaxWidth().height(height.dp)) {
        val gw = size.width / groups.size
        groups.forEachIndexed { gi, bars ->
            val bw = (gw * 0.7f) / bars.size
            bars.forEachIndexed { bi, (color, v) ->
                val h = size.height * v / max
                val x = gi * gw + gw * 0.15f + bi * bw
                drawRoundRect(color, Offset(x, size.height - h), Size(bw * 0.9f, h), androidx.compose.ui.geometry.CornerRadius(bw / 3))
            }
        }
        drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), 1f)
    }
    if (labels != null) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            labels.forEach { Text(it, fontSize = 11.sp, color = c.faint, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
    }
}
