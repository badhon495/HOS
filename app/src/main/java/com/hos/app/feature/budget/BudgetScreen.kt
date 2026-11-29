package com.hos.app.feature.budget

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.RectangleShape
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
import androidx.compose.ui.semantics.selected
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
import com.hos.app.core.database.WalletKind
import com.hos.app.core.database.totalOf
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Cycle
import com.hos.app.core.time.Dates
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
    /** Epoch day shown on the Records tab; null = every day of [month]. */
    val day: Long? = null,
    val wallets: List<WalletBalance> = emptyList(),
    val records: List<TxnRow> = emptyList(),
    val budgets: List<BudgetProgress> = emptyList(),
    val sixMonths: List<TxnRow> = emptyList(),
)

/** Current month opens on today, past months on their last day, future months on day 1. */
fun defaultDay(month: LocalDate, today: Long): Long {
    val first = month.toEpochDay()
    val last = month.plusMonths(1).toEpochDay() - 1
    return today.coerceIn(first, last)
}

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
    val day = MutableStateFlow<Long?>(today)
    private val dao = app.database.moneyDao()

    private val records = month.flatMapLatest { m ->
        dao.observeBetween(Dates.startOfDay(m.toEpochDay()), Dates.startOfDay(m.plusMonths(1).toEpochDay()))
    }
    private val six = month.flatMapLatest { m ->
        dao.observeBetween(Dates.startOfDay(m.minusMonths(5).toEpochDay()), Dates.startOfDay(m.plusMonths(1).toEpochDay()))
    }

    val state = combine(
        combine(app.prefs.settings, month, day, ::Triple),
        dao.observeWalletBalances(), records, observeBudgetProgress(app, today), six,
    ) { (s, m, d), wallets, recs, budgets, sixRows ->
        BudgetUiState(true, s, m, d, wallets.filter { !it.wallet.isArchived }, recs, budgets, sixRows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BudgetUiState())

    fun shiftMonth(by: Long) {
        val m = month.value.plusMonths(by)
        month.value = m
        day.value = defaultDay(m, today)
    }
    fun selectDay(d: Long?) { day.value = d }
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
            ScreenHeader("${selected.size} selected", onBack = { selected = emptySet() }) {
                IconAction(HosIcons.Trash, "Delete selected", { confirmDelete = true }, tint = c.terra)
            }
        } else {
            ScreenHeader("Budget") {
                IconAction(HosIcons.Search, "Search") { searching = !searching; if (!searching) query = "" }
                IconAction(HosIcons.Wallet, "Wallets") { nav.navigate(Routes.WALLETS) }
                IconAction(HosIcons.Grid, "Categories") { nav.navigate(Routes.CATEGORIES) }
                IconAction(HosIcons.Repeat, "Recurring") { nav.navigate(Routes.RECURRING) }
            }
        }
        Segmented(listOf("Records", "Budgets", "Stats", "Debts"), tab, { tab = it }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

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
            if (tab == 3) PillButton("New debt", { debt = Debt(person = "", amountMinor = 0, iOwe = false) }, icon = HosIcons.Plus)
            else PillButton("Record", { nav.navigate(Routes.txn()) }, icon = HosIcons.Plus)
        }
    }
    debt?.let { DebtDialog(app, it, s.wallets) { debt = null } }
    if (confirmDelete) {
        ConfirmDialog("Delete ${selected.size} records?", "Wallet balances will update.", "Delete", {
            vm.delete(selected.toList()); selected = emptySet()
        }, { confirmDelete = false })
    }
}

@Composable
private fun MonthSwitcher(month: LocalDate, onShift: (Long) -> Unit) {
    val c = HosTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        IconAction(HosIcons.ChevronLeft, "Previous month", { onShift(-1) })
        Text(Dates.month(month.toEpochDay()), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconAction(HosIcons.ChevronRight, "Next month", { onShift(1) })
    }
}

@Composable
private fun WalletTile(w: WalletBalance, settings: AppSettings) {
    val c = HosTheme.colors
    val foreign = w.wallet.currency != "BDT" || w.wallet.rateToMain != 1.0
    val amount = (if (foreign) w.wallet.currency + " " else "") +
        com.hos.app.core.money.Money.format(w.balance, if (foreign) "" else settings.currencySymbol, settings.symbolAfter, settings.privacyMode)
    Column(
        Modifier.width(132.dp).clip(RoundedCornerShape(16.dp)).background(c.surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(w.wallet.emoji, paletteColor(w.wallet.color), size = 26.dp)
            Text(w.wallet.name, fontSize = 13.sp, color = c.dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Column {
            if (w.wallet.kind == WalletKind.SAVINGS) Text("Savings", fontSize = 10.sp, color = c.sage)
            Text(
                amount, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = when { w.wallet.isHidden -> c.faint; w.balance < 0 -> c.terra; else -> c.text },
            )
        }
    }
}

@Composable
private fun DayStrip(month: LocalDate, selected: Long?, today: Long, withRecords: Set<Long>, onSelect: (Long?) -> Unit) {
    val c = HosTheme.colors
    val first = month.toEpochDay()
    val days = (first until month.plusMonths(1).toEpochDay()).toList()
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(month, selected) {
        // Index 0 is the "All" tile, so day d sits at d - first + 1; keep two tiles of context on the left.
        state.scrollToItem(if (selected == null) 0 else (selected - first - 1).toInt().coerceAtLeast(0))
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
        item(key = "all") {
            DayTile("All", "days", selected == null, false, false) { onSelect(null) }
        }
        items(days, key = { it }) { d ->
            val date = LocalDate.ofEpochDay(d)
            DayTile(
                date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()),
                date.dayOfMonth.toString(), d == selected, d == today, d in withRecords,
            ) { onSelect(d) }
        }
    }
}

@Composable
private fun DayTile(top: String, main: String, selected: Boolean, isToday: Boolean, dot: Boolean, onClick: () -> Unit) {
    val c = HosTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(48.dp).clip(shape).background(if (selected) c.sage else c.surface)
            .border(1.dp, if (isToday && !selected) c.sageMid else Color.Transparent, shape)
            .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick).padding(vertical = 8.dp),
    ) {
        Text(top, fontSize = 11.sp, color = if (selected) c.onSage else c.faint, maxLines = 1)
        Text(main, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (selected) c.onSage else c.text, maxLines = 1)
        Box(Modifier.padding(top = 3.dp).size(4.dp).clip(CircleShape).background(if (!dot) Color.Transparent else if (selected) c.onSage else c.terra))
    }
}

@Composable
private fun RecordRow(row: TxnRow, settings: AppSettings, modifier: Modifier, selecting: Boolean = false, checked: Boolean = false) {
    val c = HosTheme.colors
    val t = row.txn
    val transfer = t.type == TxnType.TRANSFER
    val cat = row.catName ?: "Uncategorised"
    val meta = listOfNotNull(
        if (!transfer && t.title.isNotBlank()) cat else null,
        if (transfer) "${row.walletName} → ${row.toWalletName}" else row.walletName,
        Dates.time(Dates.minuteOfDay(t.epochMillis)),
    ).joinToString(" · ")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp)) {
        when {
            checked -> Box(contentAlignment = Alignment.Center, modifier = Modifier.size(40.dp).clip(CircleShape).background(c.sage)) {
                Icon(HosIcons.Check, null, tint = c.onSage, modifier = Modifier.size(22.dp))
            }
            selecting -> Box(Modifier.size(40.dp).clip(CircleShape).border(2.dp, c.faint, CircleShape))
            else -> IconBadge(if (transfer) "transfer" else row.catEmoji ?: "other", paletteColor(row.catColor ?: 10), size = 40.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title.ifBlank { if (transfer) "Transfer" else cat }, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta, fontSize = 12.sp, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        val signed = when (t.type) { TxnType.INCOME -> t.amountMinor; TxnType.EXPENSE -> -t.amountMinor; else -> 0L }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                if (transfer) settings.money(t.amountMinor) else settings.money(signed, signed = true),
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = when (t.type) { TxnType.INCOME -> c.sage; TxnType.EXPENSE -> c.terra; else -> c.dim },
            )
            if (t.photoPath != null || t.recurringId != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
                    if (t.recurringId != null) Icon(HosIcons.Repeat, "Recurring", tint = c.faint, modifier = Modifier.size(12.dp))
                    if (t.photoPath != null) Icon(appIcon("receipt"), "Has receipt", tint = c.faint, modifier = Modifier.size(12.dp))
                }
            }
        }
    }
}

private fun LazyListScope.recordsTab(
    s: BudgetUiState, vm: BudgetViewModel, nav: NavController, query: String, typeFilter: Int?, searching: Boolean, selected: Set<Long>,
    onQuery: (String) -> Unit, onType: (Int?) -> Unit, onSelect: (Long) -> Unit,
) {
    item(key = "wallets") {
        val c = HosTheme.colors
        val available = s.wallets.totalOf(WalletKind.LIQUID)
        val savings = s.wallets.totalOf(WalletKind.SAVINGS)
        HosCard(Modifier.padding(top = 8.dp), onClick = { nav.navigate(Routes.WALLETS) }, padding = 0.dp) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Available balance", fontSize = 12.sp, color = c.dim)
                    Text(s.settings.money(available), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = if (available < 0) c.terra else c.text)
                }
                if (savings != 0L) Column(horizontalAlignment = Alignment.End) {
                    Text("Savings", fontSize = 12.sp, color = c.dim)
                    Text(s.settings.money(savings), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.sage)
                }
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            ) {
                items(s.wallets, key = { it.wallet.id }) { w -> WalletTile(w, s.settings) }
            }
        }
    }
    item(key = "summary") {
        val c = HosTheme.colors
        fun List<TxnRow>.sumOf(type: Int) = filter { it.txn.type == type }.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
        val scope = if (s.day == null) s.records else s.records.filter { Dates.dayOf(it.txn.epochMillis) == s.day }
        val inc = scope.sumOf(TxnType.INCOME)
        val exp = scope.sumOf(TxnType.EXPENSE)
        HosCard(Modifier.padding(top = 12.dp), padding = 0.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                IconAction(HosIcons.ChevronLeft, "Previous month", { vm.shiftMonth(-1) })
                Text(Dates.month(s.month.toEpochDay()), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                IconAction(HosIcons.ChevronRight, "Next month", { vm.shiftMonth(1) })
            }
            DayStrip(s.month, s.day, vm.today, s.records.mapTo(HashSet()) { Dates.dayOf(it.txn.epochMillis) }, vm::selectDay)
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Summary("Income", s.settings.money(inc), c.sage, Modifier.weight(1f))
                    Summary("Expense", s.settings.money(exp), c.terra, Modifier.weight(1f))
                    Summary("Net", s.settings.money(inc - exp, signed = true), if (inc - exp < 0) c.terra else c.text, Modifier.weight(1f), end = true)
                }
                if (inc + exp > 0) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().height(6.dp).clip(PillShape).background(c.track)) {
                        if (inc > 0) Box(Modifier.weight(inc.toFloat()).fillMaxHeight().background(c.sage))
                        if (inc > 0 && exp > 0) Spacer(Modifier.width(2.dp))
                        if (exp > 0) Box(Modifier.weight(exp.toFloat()).fillMaxHeight().background(c.terra))
                    }
                }
                if (s.day != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "This month: spent ${s.settings.money(s.records.sumOf(TxnType.EXPENSE))} · earned ${s.settings.money(s.records.sumOf(TxnType.INCOME))}",
                            fontSize = 12.sp, color = c.faint, modifier = Modifier.weight(1f),
                        )
                        Text(
                            "All days ›", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.sage,
                            modifier = Modifier.clip(PillShape).clickable(role = androidx.compose.ui.semantics.Role.Button) { vm.selectDay(null) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
    if (searching) {
        item(key = "search") {
            val c = HosTheme.colors
            OutlinedTextField(
                value = query, onValueChange = onQuery, singleLine = true, shape = PillShape,
                placeholder = { Text("Search title, note, category, #tag", color = c.faint) },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.sage, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text, focusedContainerColor = c.card, unfocusedContainerColor = c.card),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
        }
    }
    item(key = "types") {
        val types = listOf(null, TxnType.EXPENSE, TxnType.INCOME, TxnType.TRANSFER)
        Segmented(listOf("All", "Expense", "Income", "Transfer"), types.indexOf(typeFilter), { onType(types[it]) }, Modifier.padding(top = 14.dp),
            accents = HosTheme.colors.let { listOf(it.sage, it.terra, it.sage, it.text) })
    }
    val q = query.trim().lowercase()
    val rows = s.records.filter { r ->
        (s.day == null || q.isNotEmpty() || Dates.dayOf(r.txn.epochMillis) == s.day) &&
            (typeFilter == null || r.txn.type == typeFilter) &&
            (q.isEmpty() || listOf(r.txn.title, r.txn.note, r.catName ?: "", r.txn.tags, r.walletName).any { it.lowercase().contains(q.removePrefix("#")) })
    }
    if (rows.isEmpty()) {
        item(key = "empty") {
            if (s.day != null && q.isEmpty()) EmptyState("receipt", "Nothing recorded", "${Dates.relativeDay(s.day)} has no records. Tap Record to add one, or pick another day.")
            else EmptyState("receipt", "No records", "Tap Record to add income, an expense or a transfer.")
        }
    }
    val open = { r: TxnRow -> if (selected.isNotEmpty()) onSelect(r.txn.id) else nav.navigate(Routes.txn(id = r.txn.id)) }
    // One day selected: the summary card already names the day, so the list needs no day headers.
    val showHeaders = s.day == null || q.isNotEmpty()
    rows.groupBy { Dates.dayOf(it.txn.epochMillis) }.forEach { (day, dayRows) ->
        if (showHeaders) item(key = "d$day") {
            val c = HosTheme.colors
            val net = dayRows.sumOf { r -> when (r.txn.type) { TxnType.INCOME -> r.txn.amountMinor; TxnType.EXPENSE -> -r.txn.amountMinor; else -> 0L } }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 8.dp)) {
                Text(Dates.relativeDay(day), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.dim, modifier = Modifier.weight(1f))
                Text(s.settings.money(net, signed = true), fontSize = 13.sp, color = c.faint)
            }
        } else item(key = "gap$day") { Spacer(Modifier.height(12.dp)) }
        itemsIndexed(dayRows, key = { _, r -> r.txn.id }) { i, r ->
            val c = HosTheme.colors
            val shape = RoundedCornerShape(
                topStart = if (i == 0) 22.dp else 0.dp, topEnd = if (i == 0) 22.dp else 0.dp,
                bottomStart = if (i == dayRows.lastIndex) 22.dp else 0.dp, bottomEnd = if (i == dayRows.lastIndex) 22.dp else 0.dp,
            )
            val checked = r.txn.id in selected
            val prevChecked = i > 0 && dayRows[i - 1].txn.id in selected
            Column(Modifier.fillMaxWidth().clip(shape).background(c.card).padding(horizontal = 4.dp, vertical = if (selected.isEmpty()) 0.dp else 2.dp)) {
                if (i > 0 && !checked && !prevChecked) Box(Modifier.padding(start = 66.dp, end = 12.dp).fillMaxWidth().height(1.dp).background(c.line.copy(alpha = 0.35f)))
                val hl = RoundedCornerShape(18.dp)
                RecordRow(
                    r, s.settings, Modifier.clip(hl)
                        .then(if (checked) Modifier.background(c.sage.copy(alpha = 0.22f)).border(2.dp, c.sage, hl) else Modifier)
                        .tapAndHold(onClick = { open(r) }, onLongClick = { onSelect(r.txn.id) })
                        .semantics { this.selected = checked },
                    selecting = selected.isNotEmpty(), checked = checked,
                )
            }
        }
    }
}

@Composable
private fun Summary(label: String, value: String, color: Color, modifier: Modifier = Modifier, end: Boolean = false) {
    Column(modifier, horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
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
        item(key = "empty") { EmptyState("savings", "No budgets yet", "Set a monthly limit for food, or save toward a trip.") }
    }
    items(active, key = { it.budget.id }) { p -> BudgetCard(p, s.settings, Modifier.padding(bottom = 10.dp)) { nav.navigate(Routes.budgetDetail(p.budget.id)) } }
    val archived = s.budgets.filter { it.budget.isArchived }
    if (archived.isNotEmpty()) {
        item(key = "archTitle") { SectionTitle("Archived") }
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
            Text("${settings.money(p.total)} of ${settings.money(b.targetMinor)}", fontSize = 12.sp, color = c.dim, modifier = Modifier.weight(1f))
            if (!saving && p.cycle != null && !over) Text("${settings.money(p.safePerDay)}/day left", fontSize = 12.sp, color = c.sage)
            if (over) Text("Over by ${settings.money(p.total - b.targetMinor)}", fontSize = 12.sp, color = c.terra)
        }
    }
}

private fun LazyListScope.statsTab(s: BudgetUiState, vm: BudgetViewModel) {
    item(key = "month") { MonthSwitcher(s.month, vm::shiftMonth) }
    val expenses = s.records.filter { it.txn.type == TxnType.EXPENSE }
    val byCat = expenses.groupBy { it.txn.categoryId }.map { (_, rows) ->
        Triple(rows.first().catName ?: "Uncategorised", rows.first().catEmoji ?: "other", rows.first().catColor ?: 10) to
            rows.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
    }.sortedByDescending { it.second }
    val total = byCat.sumOf { it.second }
    item(key = "donut") {
        HosCard {
            Text("Spending by category", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = HosTheme.colors.text)
            Spacer(Modifier.height(12.dp))
            if (total == 0L) Text("No expenses this month.", color = HosTheme.colors.faint, fontSize = 13.sp)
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
            Text("Daily spending", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = HosTheme.colors.text)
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
            Text("Income vs expense · 6 months", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = HosTheme.colors.text)
            Spacer(Modifier.height(12.dp))
            Bars(data, height = 120, labels = months.map { it.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase) })
        }
    }
}

@Composable
private fun Donut(slices: List<Pair<Color, Long>>, center: String) {
    val c = HosTheme.colors
    val total = slices.sumOf { it.second }.toFloat()
    Box(Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = "Spending total $center" }, contentAlignment = Alignment.Center) {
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
