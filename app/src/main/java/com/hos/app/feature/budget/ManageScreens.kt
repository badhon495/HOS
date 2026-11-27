package com.hos.app.feature.budget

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
import com.hos.app.core.database.Wallet
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import com.hos.app.ui.ColorPicker
import com.hos.app.ui.EmojiBadge
import com.hos.app.ui.EmojiPicker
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
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    var editing by remember { mutableStateOf<Wallet?>(null) }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Wallets", subtitle = "Cash, bank, mobile wallets", onBack = onBack) {
            IconAction(HosIcons.Plus, "New wallet") { editing = Wallet(name = "", sortOrder = wallets.size) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            items(wallets, key = { it.wallet.id }) { wb ->
                val w = wb.wallet
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(ListRowShape).background(c.card).clickable { editing = w }.padding(14.dp),
                ) {
                    EmojiBadge(w.emoji, paletteColor(w.color))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(w.name, fontSize = 15.sp, color = if (w.isArchived) c.faint else c.text)
                        Text(listOfNotNull(w.currency, "hidden from total".takeIf { w.isHidden }, "archived".takeIf { w.isArchived }).joinToString(" · "), fontSize = 12.sp, color = c.faint)
                    }
                    Text(Money.format(wb.balance, if (w.rateToMain == 1.0) settings.currencySymbol else w.currency + " ", settings.symbolAfter, settings.privacyMode),
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (wb.balance < 0) c.terra else c.text)
                }
            }
        }
    }
    editing?.let { w -> WalletDialog(app, w) { editing = null } }
}

@Composable
private fun WalletDialog(app: HosApplication, initial: Wallet, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var w by remember { mutableStateOf(initial) }
    var initialText by remember { mutableStateOf(Money.toInput(initial.initialMinor)) }
    var rateText by remember { mutableStateOf(initial.rateToMain.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss, shape = DialogShape, containerColor = c.card,
        title = { Text(if (initial.id == 0L) "New wallet" else "Edit wallet", color = c.text) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                HosTextField(w.name, { w = w.copy(name = it) }, "Name, e.g. bKash")
                HosTextField(initialText, { initialText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == '-' } }, "Starting balance", keyboardType = KeyboardType.Decimal)
                HosTextField(w.currency, { w = w.copy(currency = it.uppercase().take(4)) }, "Currency code")
                HosTextField(rateText, { rateText = it.filter { ch -> ch.isDigit() || ch == '.' } }, "1 ${w.currency} = ? in main currency", keyboardType = KeyboardType.Decimal)
                EmojiPicker(w.emoji) { w = w.copy(emoji = it) }
                ColorPicker(w.color) { w = w.copy(color = it) }
                SwitchRow("Hide from total", w.isHidden, { w = w.copy(isHidden = it) })
                if (initial.id != 0L) SwitchRow("Archived", w.isArchived, { w = w.copy(isArchived = it) })
            }
        },
        confirmButton = {
            TextButton(enabled = w.name.isNotBlank(), onClick = {
                val saved = w.copy(name = w.name.trim(), initialMinor = initialText.toDoubleOrNull()?.let { Money.toMinor(it) } ?: 0,
                    rateToMain = rateText.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0)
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
            IconAction(HosIcons.Plus, "New category") { editing = Category(name = "", emoji = "📦", type = type, sortOrder = list.size) }
        }
        Segmented(listOf("Expense", "Income"), type, { type = it }, Modifier.padding(horizontal = 16.dp))
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            items(list, key = { it.id }) { cat ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).clickable { editing = cat }.padding(12.dp),
                ) {
                    EmojiBadge(cat.emoji, paletteColor(cat.color), 36.dp)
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
                    EmojiPicker(cat.emoji) { cat = cat.copy(emoji = it) }
                    HosTextField(cat.emoji, { if (it.isNotBlank()) cat = cat.copy(emoji = it.trim().take(4)) }, "Or type any emoji")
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
fun RecurringScreen(app: HosApplication, onBack: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.moneyDao()
    val scope = rememberCoroutineScope()
    val list by dao.observeRecurring().collectAsStateWithLifecycle(emptyList())
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Recurring records", subtitle = "Added automatically when due", onBack = onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            if (list.isEmpty()) item { Text("Set \"Repeat\" when adding a record to make it recurring.", color = c.faint, fontSize = 13.sp) }
            items(list, key = { it.id }) { r ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(r.title.ifBlank { if (r.type == TxnType.INCOME) "Income" else if (r.type == TxnType.EXPENSE) "Expense" else "Transfer" }, fontSize = 15.sp, color = c.text)
                        Text("${Dates.unitName(r.unit, r.every)} · next ${Dates.relativeDay(Dates.dayOf(r.nextMillis))}", fontSize = 12.sp, color = c.faint)
                    }
                    Text(settings.money(if (r.type == TxnType.EXPENSE) -r.amountMinor else r.amountMinor, signed = r.type != TxnType.TRANSFER), fontSize = 14.sp,
                        color = if (r.type == TxnType.EXPENSE) c.terra else c.sage)
                    IconAction(HosIcons.Trash, "Stop repeating", { scope.launch { dao.deleteRecurring(r) } }, tint = c.faint)
                }
            }
        }
    }
}
