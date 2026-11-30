@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.hos.app.feature.money

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import com.hos.app.core.money.Receipts
import com.hos.app.ui.appIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.Category
import com.hos.app.core.database.Debt
import com.hos.app.core.database.Favorite
import com.hos.app.core.database.RecurringTxn
import com.hos.app.core.database.Txn
import com.hos.app.core.database.TxnType
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.Expression
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.money
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.IconAction
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.MinutePickerDialog
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.Segmented
import com.hos.app.ui.ValueRow
import com.hos.app.ui.paletteColor
import com.hos.app.ui.theme.DisplayNumberStyle
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.launch

private val repeatLabels = listOf("Doesn't repeat", "Daily", "Weekly", "Monthly", "Yearly")

@Composable
fun TxnEditorScreen(
    app: HosApplication, id: Long, presetType: Int, onBack: () -> Unit,
    presetAmount: Long = 0, presetTitle: String = "", presetWallet: Long = 0,
) {
    val c = HosTheme.colors
    val dao = app.database.moneyDao()
    val snackbar = LocalSnackbar.current
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val wallets by dao.observeWalletBalances().collectAsStateWithLifecycle(emptyList())
    val categories by dao.observeCategories().collectAsStateWithLifecycle(emptyList<Category>())

    var type by remember { mutableStateOf(presetType) }
    var expr by remember { mutableStateOf(if (presetAmount > 0) Money.toInput(presetAmount) else "") }
    val amountFocus = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    // New record: open straight into the amount with the system keyboard up.
    LaunchedEffect(Unit) { if (id == 0L && presetAmount == 0L) amountFocus.requestFocus() }
    var walletId by remember { mutableStateOf(presetWallet) }
    var toWalletId by remember { mutableStateOf<Long?>(null) }
    var toAmount by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf<Long?>(null) }
    var title by remember { mutableStateOf(presetTitle) }
    var note by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var millis by remember { mutableStateOf(System.currentTimeMillis()) }
    var repeat by remember { mutableStateOf(0) }
    var favorite by remember { mutableStateOf(false) }
    var goalId by remember { mutableStateOf<Long?>(null) }
    val goals by remember { app.database.habitDao().observeGoals() }.collectAsStateWithLifecycle(emptyList())
    val activeGoals = goals.filter { !it.isArchived }
    // Split: extra parts (a category, or a friend's share); the main category keeps the rest of the total.
    var parts by remember { mutableStateOf(listOf<SplitPart>()) }
    var partPicker by remember { mutableStateOf<Int?>(null) }
    var existing by remember { mutableStateOf<Txn?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingShot by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) photo = pendingShot }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { runCatching { Receipts.copyFrom(context, uri) }.onSuccess { photo = it }.onFailure { snackbar?.show("Couldn't add that image") } }
    }

    LaunchedEffect(id) {
        if (id != 0L) dao.txn(id)?.let { t ->
            existing = t; type = t.type; expr = Money.toInput(t.amountMinor); walletId = t.walletId; toWalletId = t.toWalletId
            toAmount = t.toAmountMinor?.let { Money.toInput(it) } ?: ""; categoryId = t.categoryId; title = t.title; note = t.note
            tags = t.tags; millis = t.epochMillis; photo = t.photoPath; goalId = t.goalId
        }
    }
    LaunchedEffect(wallets) {
        if (walletId == 0L) wallets.firstOrNull { !it.wallet.isArchived }?.let { walletId = it.wallet.id }
    }
    LaunchedEffect(title) { suggestions = if (title.length >= 2 && existing == null) dao.titleSuggestions(title).filter { it != title } else emptyList() }

    // walletId is left out: it is filled in by itself once wallets load.
    val guardedBack = com.hos.app.ui.rememberDiscardGuard(
        listOf(type, expr, toWalletId, toAmount, categoryId, title, note, tags, millis, repeat, favorite, goalId, parts, photo),
        id == 0L || existing != null, onBack,
    )
    val amount = Expression.evaluate(expr)
    val amountMinor = amount?.let { Money.toMinor(it) } ?: 0L
    val activeWallets = wallets.filter { !it.wallet.isArchived }
    val cats = categories.filter { !it.isArchived && it.type == (if (type == TxnType.INCOME) TxnType.INCOME else TxnType.EXPENSE) }
    val fromWallet = activeWallets.firstOrNull { it.wallet.id == walletId }?.wallet
    val toWallet = activeWallets.firstOrNull { it.wallet.id == toWalletId }?.wallet
    val crossCurrency = type == TxnType.TRANSFER && fromWallet != null && toWallet != null && fromWallet.currency != toWallet.currency
    val splitting = parts.isNotEmpty() && type != TxnType.TRANSFER && existing == null
    val partMinors = parts.map { p -> Expression.evaluate(p.amount)?.let { Money.toMinor(it) } ?: 0L }
    val mainMinor = if (splitting) amountMinor - partMinors.sum() else amountMinor
    val splitOk = !splitting || (mainMinor > 0 && partMinors.all { it > 0 } && parts.all { it.person == null || it.person.isNotBlank() })
    val valid = amountMinor > 0 && walletId != 0L && splitOk && (type != TxnType.TRANSFER || (toWalletId != null && toWalletId != walletId))

    fun save() {
        if (!valid) return
        val group = if (splitting) System.currentTimeMillis() else existing?.splitGroup
        val t = Txn(
            id = existing?.id ?: 0, type = type, amountMinor = mainMinor, walletId = walletId, splitGroup = group,
            rewardHabitId = existing?.rewardHabitId, goalId = goalId,
            costTaskId = existing?.costTaskId, rewardTaskId = existing?.rewardTaskId,
            toWalletId = if (type == TxnType.TRANSFER) toWalletId else null,
            toAmountMinor = if (crossCurrency) Expression.evaluate(toAmount)?.let { Money.toMinor(it) } else null,
            categoryId = if (type == TxnType.TRANSFER) null else categoryId,
            title = title.trim(), note = note.trim(), tags = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(","),
            epochMillis = millis, recurringId = existing?.recurringId, photoPath = photo,
        )
        app.applicationScope.launch {
            app.money.saveTxn(t)
            if (splitting) parts.forEachIndexed { i, p ->
                if (p.person != null) {
                    // A friend's share: money still left this wallet, as a loan they owe back.
                    app.money.addDebt(Debt(person = p.person.trim(), amountMinor = partMinors[i], iOwe = false, note = t.title), t.walletId, t.epochMillis)
                } else {
                    app.money.saveTxn(t.copy(id = 0, amountMinor = partMinors[i], categoryId = p.categoryId, photoPath = null))
                }
            }
            if (favorite) dao.upsertFavorite(
                Favorite(type = t.type, amountMinor = t.amountMinor, walletId = t.walletId, toWalletId = t.toWalletId, categoryId = t.categoryId,
                    title = t.title.ifBlank { if (t.type == TxnType.TRANSFER) "Transfer" else cats.firstOrNull { it.id == t.categoryId }?.name ?: "Record" },
                    tags = t.tags),
            )
            if (repeat > 0) {
                val unit = repeat - 1
                val day = Dates.dayOf(millis)
                val next = Dates.startOfDay(Dates.plus(day, unit, 1)) + (millis - Dates.startOfDay(day))
                app.money.saveRecurring(
                    RecurringTxn(type = t.type, amountMinor = t.amountMinor, walletId = t.walletId, toWalletId = t.toWalletId, categoryId = t.categoryId,
                        title = t.title, note = t.note, tags = t.tags, unit = unit, every = 1, nextMillis = next),
                )
            }
        }
        onBack()
    }

    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader(if (id == 0L) "New record" else "Edit record", onBack = guardedBack) {
            if (settings.on(com.hos.app.core.datastore.Feature.FAVORITES)) IconAction(HosIcons.Star, if (favorite) "Don't save as favourite" else "Save as favourite", {
                favorite = !favorite
                if (favorite) snackbar?.show("Will be saved to favourites")
            }, tint = if (favorite) c.sage else c.dim)
            if (existing != null) IconAction(HosIcons.Trash, "Delete", { dialog = "delete" }, tint = c.terra)
        }
        Segmented(listOf("Expense", "Income", "Transfer"), type, { type = it; categoryId = null }, Modifier.padding(horizontal = 16.dp))

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            // System keyboard; ASCII + - * / still work for quick sums on keyboards that have them.
            val amountColor = when (type) { TxnType.EXPENSE -> c.terra; TxnType.INCOME -> c.sage; else -> c.text }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text(
                    (if (type == TxnType.EXPENSE) "−" else if (type == TxnType.INCOME) "+" else "") + settings.currencySymbol,
                    style = DisplayNumberStyle, color = amountColor,
                )
                BasicTextField(
                    value = expr,
                    onValueChange = { v -> expr = v.filter { it.isDigit() || it in ".+-*/" }.take(18) },
                    textStyle = DisplayNumberStyle.copy(color = amountColor, textAlign = TextAlign.End),
                    singleLine = true,
                    cursorBrush = SolidColor(amountColor),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    modifier = Modifier.weight(1f).focusRequester(amountFocus).semantics { contentDescription = "Amount" },
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterEnd) {
                            if (expr.isEmpty()) Text("0", style = DisplayNumberStyle, color = c.faint)
                            inner()
                        }
                    },
                )
            }
            if (amount != null && expr.any { it in "+-*/" }) {
                Text("= ${Money.format(amountMinor, settings.currencySymbol, settings.symbolAfter)}", color = c.dim, fontSize = 14.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
            }

            Text(if (type == TxnType.TRANSFER) "From" else "Wallet", fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(activeWallets, key = { it.wallet.id }) { w -> HosChip(w.wallet.name, w.wallet.id == walletId, { walletId = w.wallet.id }, icon = w.wallet.emoji) }
            }
            if (type == TxnType.TRANSFER) {
                Text("To", fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(activeWallets.filter { it.wallet.id != walletId }, key = { it.wallet.id }) { w ->
                        HosChip(w.wallet.name, w.wallet.id == toWalletId, { toWalletId = w.wallet.id }, icon = w.wallet.emoji)
                    }
                }
                if (crossCurrency) HosTextField(toAmount, { toAmount = it.filter { ch -> ch.isDigit() || ch == '.' } }, "Amount received (${toWallet.currency})",
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
            } else {
                Text("Category", fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                CategoryGrid(cats, categoryId) { categoryId = if (categoryId == it) null else it }
                if (existing == null) SplitSection(
                    parts, cats, mainMinor, cats.firstOrNull { it.id == categoryId }?.name ?: "Uncategorised", settings,
                    canShare = type == TxnType.EXPENSE && settings.on(com.hos.app.core.datastore.Feature.DEBTS),
                    onAdd = { parts = parts + SplitPart() },
                    onAddFriend = { parts = parts + SplitPart(person = "") },
                    onAmount = { i, v -> parts = parts.toMutableList().also { it[i] = it[i].copy(amount = v.filter { ch -> ch.isDigit() || ch in ".+-*/" }) } },
                    onPerson = { i, v -> parts = parts.toMutableList().also { it[i] = it[i].copy(person = v) } },
                    onPick = { partPicker = it },
                    onRemove = { i -> parts = parts.toMutableList().also { it.removeAt(i) } },
                )
            }

            ValueRow("Date", Dates.relativeDay(Dates.dayOf(millis)) + " · " + Dates.time(Dates.minuteOfDay(millis)), { dialog = "date" }, HosIcons.Calendar)
            HosTextField(title, { title = it }, "Title (optional)")
            if (suggestions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(suggestions) { s -> HosChip(s, false, { title = s }) } }
            }
            HosTextField(note, { note = it }, "Note", singleLine = false)
            HosTextField(tags, { tags = it }, "Tags (comma separated)")
            if (activeGoals.isNotEmpty() && type != TxnType.TRANSFER) ValueRow(
                "Life goal", activeGoals.firstOrNull { it.id == goalId }?.title ?: "None", { dialog = "goal" }, HosIcons.Target,
            )
            if (existing == null) ValueRow("Repeat", repeatLabels[repeat], { dialog = "repeat" }, HosIcons.Repeat)
            ReceiptRow(
                photo,
                onTake = { Receipts.newName().also { pendingShot = it; takePhoto.launch(Receipts.uriFor(context, it)) } },
                onPick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onRemove = { photo = null },
            )
            Spacer(Modifier.height(12.dp))
        }

        PillButton(
            if (existing == null) "Save" else "Update", {
                if (!valid && amountMinor > 0 && type == TxnType.TRANSFER) snackbar?.show("Pick a different wallet to transfer to")
                save()
            },
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = 4.dp),
            style = if (type == TxnType.EXPENSE) PillStyle.FILLED else PillStyle.FILLED, enabled = valid,
        )
    }

    when (dialog) {
        "date" -> DayPickerDialog(Dates.dayOf(millis), { d -> millis = Dates.millis(d, Dates.minuteOfDay(millis)); dialog = "time" }, { if (dialog == "date") dialog = null })
        "time" -> MinutePickerDialog(Dates.minuteOfDay(millis), { m -> millis = Dates.millis(Dates.dayOf(millis), m) }, { dialog = null })
        "repeat" -> ChoiceDialog("Repeat", repeatLabels, repeat, { repeat = it }, { dialog = null })
        "goal" -> ChoiceDialog("Life goal", listOf("None") + activeGoals.map { it.title }, activeGoals.indexOfFirst { it.id == goalId } + 1,
            { i -> goalId = if (i == 0) null else activeGoals[i - 1].id }, { dialog = null })
        null -> partPicker?.let { i ->
            ChoiceDialog("Category", cats.map { it.name }, cats.indexOfFirst { it.id == parts[i].categoryId },
                { k -> parts = parts.toMutableList().also { it[i] = it[i].copy(categoryId = cats[k].id) } }, { partPicker = null })
        }
        "delete" -> ConfirmDialog("Delete record?", "The wallet balance will update.", "Delete", {
            existing?.let { t -> app.applicationScope.launch { app.money.deleteTxns(listOf(t.id)) } }
            onBack()
        }, { dialog = null })
    }
}

/** One extra part of a split: a category, or (when [person] is set) a friend's share recorded as money they owe. */
private data class SplitPart(val categoryId: Long? = null, val amount: String = "", val person: String? = null)

@Composable
private fun SplitSection(
    parts: List<SplitPart>, cats: List<Category>, mainMinor: Long, mainName: String, settings: AppSettings, canShare: Boolean,
    onAdd: () -> Unit, onAddFriend: () -> Unit, onAmount: (Int, String) -> Unit, onPerson: (Int, String) -> Unit,
    onPick: (Int) -> Unit, onRemove: (Int) -> Unit,
) {
    val c = HosTheme.colors
    if (parts.isEmpty()) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            HosChip("Split across categories", false, onAdd, icon = "transfer")
            if (canShare) HosChip("Split with a friend", false, onAddFriend, icon = "family")
        }
        return
    }
    Text("Split", fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
    parts.forEachIndexed { i, p ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (p.person != null) HosTextField(p.person, { onPerson(i, it) }, "Friend's name", Modifier.weight(1f))
            else HosChip(cats.firstOrNull { it.id == p.categoryId }?.name ?: "Choose…", p.categoryId != null, { onPick(i) }, icon = cats.firstOrNull { it.id == p.categoryId }?.emoji)
            HosTextField(p.amount, { onAmount(i, it) }, if (p.person != null) "Their share" else "Amount", Modifier.weight(1f), keyboardType = KeyboardType.Decimal)
            IconAction(HosIcons.Close, "Remove part", { onRemove(i) }, tint = c.dim)
        }
    }
    Text(
        if (mainMinor > 0) "$mainName keeps ${settings.money(mainMinor)}" else "Parts add up to more than the total",
        fontSize = 13.sp, color = if (mainMinor > 0) c.dim else c.terra, modifier = Modifier.padding(top = 4.dp),
    )
    if (parts.any { it.person != null }) Text("Friends' shares go to Debts as money they owe you.", fontSize = 12.sp, color = c.faint)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        HosChip("Add category", false, onAdd, icon = "transfer")
        if (canShare) HosChip("Add friend", false, onAddFriend, icon = "family")
    }
}

@Composable
private fun ReceiptRow(photo: String?, onTake: () -> Unit, onPick: () -> Unit, onRemove: () -> Unit) {
    val c = HosTheme.colors
    val context = LocalContext.current
    var full by remember { mutableStateOf(false) }
    Text("Receipt", fontSize = 12.sp, color = c.dim, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
    if (photo == null) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HosChip("Take photo", false, onTake, icon = "receipt")
            HosChip("Choose image", false, onPick)
        }
        return
    }
    val thumb by produceState<ImageBitmap?>(null, photo) { value = Receipts.load(context, photo, 256) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)).background(c.card).clickable(onClickLabel = "View receipt") { full = true }) {
            thumb?.let { Image(it, "Receipt photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Spacer(Modifier.width(12.dp))
        HosChip("Remove", false, onRemove)
    }
    if (full) {
        val big by produceState<ImageBitmap?>(null, photo) { value = Receipts.load(context, photo, 2048) }
        Dialog(onDismissRequest = { full = false }) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card).clickable { full = false }) {
                big?.let { Image(it, "Receipt photo", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) }
            }
        }
    }
}

@Composable
private fun CategoryGrid(cats: List<Category>, selected: Long?, onPick: (Long) -> Unit) {
    val c = HosTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        cats.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { cat ->
                    val sel = cat.id == selected
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                            .background(if (sel) paletteColor(cat.color).copy(alpha = 0.25f) else c.card)
                            .clickable(role = Role.RadioButton) { onPick(cat.id) }.padding(vertical = 8.dp),
                    ) {
                        Icon(appIcon(cat.emoji), null, tint = paletteColor(cat.color), modifier = Modifier.size(22.dp))
                        Text(cat.name, fontSize = 11.sp, color = if (sel) c.text else c.dim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

