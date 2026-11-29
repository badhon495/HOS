package com.hos.app.feature.budget

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hos.app.HosApplication
import com.hos.app.core.database.Debt
import com.hos.app.core.database.WalletBalance
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.EmptyState
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.Segmented
import com.hos.app.ui.ValueRow
import com.hos.app.ui.money
import com.hos.app.ui.theme.DialogShape
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import kotlinx.coroutines.launch

fun LazyListScope.debtsTab(debts: List<Debt>, settings: AppSettings, today: Long, onOpen: (Debt) -> Unit) {
    val open = debts.filter { it.settledAt == null }
    item(key = "debtSummary") {
        val c = HosTheme.colors
        HosCard(Modifier.padding(top = 10.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Owed to me", fontSize = 12.sp, color = c.dim)
                    Text(settings.money(open.filter { !it.iOwe }.sumOf { it.remainingMinor }), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.sage)
                }
                Column(Modifier.weight(1f)) {
                    Text("I owe", fontSize = 12.sp, color = c.dim)
                    Text(settings.money(open.filter { it.iOwe }.sumOf { it.remainingMinor }), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.terra)
                }
            }
        }
    }
    if (debts.isEmpty()) item(key = "debtEmpty") {
        EmptyState("cash", "No debts", "Track money you lent or borrowed. Settle it when it's paid back.")
    }
    items(open, key = { "d${it.id}" }) { d -> DebtRow(d, settings, today) { onOpen(d) } }
    val settled = debts.filter { it.settledAt != null }
    if (settled.isNotEmpty()) {
        item(key = "settledTitle") { SectionTitle("Settled", Modifier.padding(top = 10.dp)) }
        items(settled, key = { "s${it.id}" }) { d -> DebtRow(d, settings, today) { onOpen(d) } }
    }
}

@Composable
private fun DebtRow(d: Debt, settings: AppSettings, today: Long, onClick: () -> Unit) {
    val c = HosTheme.colors
    val settled = d.settledAt != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(ListRowShape).background(c.card).clickable(onClick = onClick).padding(14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(d.person, fontSize = 15.sp, color = if (settled) c.faint else c.text)
            val due = d.dueEpochDay?.let { if (!settled && it < today) "overdue since ${Dates.relativeDay(it)}" else "due ${Dates.relativeDay(it)}" }
            Text(listOfNotNull(if (d.iOwe) "I owe" else "Owes me", if (settled) "paid back" else due, d.note.ifBlank { null }).joinToString(" · "),
                fontSize = 12.sp, color = if (!settled && (d.dueEpochDay ?: Long.MAX_VALUE) < today) c.terra else c.faint)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(settings.money(if (settled) d.amountMinor else d.remainingMinor), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (settled) c.faint else if (d.iOwe) c.terra else c.sage)
            if (!settled && d.paidMinor > 0) Text("of ${settings.money(d.amountMinor)}", fontSize = 11.sp, color = c.faint)
        }
    }
}

/** Create or edit a debt. New debts can move money in a wallet; open debts can be settled. */
@Composable
fun DebtDialog(app: HosApplication, initial: Debt, wallets: List<WalletBalance>, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    val scope = app.applicationScope
    val isNew = initial.id == 0L
    var d by remember { mutableStateOf(initial) }
    var amount by remember { mutableStateOf(if (isNew) "" else Money.toInput(initial.amountMinor)) }
    var walletIndex by remember { mutableStateOf(0) } // 0 = don't record
    var picker by remember { mutableStateOf<String?>(null) }
    val walletNames = listOf("Don't record") + wallets.map { it.wallet.name }
    fun walletId() = if (walletIndex == 0) null else wallets[walletIndex - 1].wallet.id
    val minor = amount.toDoubleOrNull()?.let { Money.toMinor(it) } ?: 0
    var payment by remember { mutableStateOf("") }
    val paymentMinor = payment.toDoubleOrNull()?.let { Money.toMinor(it) } ?: 0

    AlertDialog(
        onDismissRequest = onDismiss, shape = DialogShape, containerColor = c.card,
        title = { Text(if (isNew) "New debt" else d.person, color = c.text) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Segmented(listOf("They owe me", "I owe them"), if (d.iOwe) 1 else 0, { d = d.copy(iOwe = it == 1) }, Modifier.padding(bottom = 8.dp))
                HosTextField(d.person, { d = d.copy(person = it) }, "Person")
                HosTextField(amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' } }, "Amount", keyboardType = KeyboardType.Decimal)
                HosTextField(d.note, { d = d.copy(note = it) }, "Note (optional)")
                ValueRow("Due", d.dueEpochDay?.let { Dates.shortDate(it) } ?: "No date", { picker = "due" }, HosIcons.Calendar)
                if (!isNew && d.settledAt == null) {
                    if (d.paidMinor > 0) Text("Paid back ${Money.format(d.paidMinor, "", false)} · ${Money.format(d.remainingMinor, "", false)} left", fontSize = 13.sp, color = c.sage, modifier = Modifier.padding(top = 6.dp))
                    HosTextField(payment, { payment = it.filter { ch -> ch.isDigit() || ch == '.' } }, "Part payment (optional)", keyboardType = KeyboardType.Decimal)
                }
                if (isNew || d.settledAt == null) {
                    ValueRow(if (isNew) "Record in wallet" else "Repayment wallet", walletNames[walletIndex], { picker = "wallet" }, HosIcons.Wallet)
                    Text(if (isNew) "Pick a wallet to record the money leaving or arriving now." else "Pick a wallet to record the repayment.", fontSize = 12.sp, color = c.faint)
                }
            }
        },
        confirmButton = {
            Row {
                if (!isNew && d.settledAt == null && paymentMinor > 0) TextButton(onClick = {
                    scope.launch { app.money.repayDebt(d.copy(amountMinor = minor.takeIf { it > 0 } ?: d.amountMinor), paymentMinor, walletId()) }
                    onDismiss()
                }) { Text("Record payment", color = c.sage) }
                else if (!isNew && d.settledAt == null) TextButton(onClick = {
                    scope.launch { app.money.settleDebt(d.copy(amountMinor = minor.takeIf { it > 0 } ?: d.amountMinor), walletId()) }
                    onDismiss()
                }) { Text("Mark paid", color = c.sage) }
                TextButton(enabled = d.person.isNotBlank() && minor > 0, onClick = {
                    val saved = d.copy(person = d.person.trim(), amountMinor = minor, note = d.note.trim())
                    scope.launch { if (isNew) app.money.addDebt(saved, walletId()) else app.money.saveDebt(saved) }
                    onDismiss()
                }) { Text("Save", color = c.sage) }
            }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = { scope.launch { app.money.deleteDebt(initial) }; onDismiss() }) { Text("Delete", color = c.terra) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = c.dim) }
            }
        },
    )
    when (picker) {
        "due" -> DayPickerDialog(d.dueEpochDay ?: Dates.today(), { d = d.copy(dueEpochDay = it) }, { picker = null })
        "wallet" -> ChoiceDialog("Wallet", walletNames, walletIndex, { walletIndex = it }, { picker = null })
    }
}
