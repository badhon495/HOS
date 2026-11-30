package com.hos.app.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.database.Debt
import com.hos.app.core.database.DayNote
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Task
import com.hos.app.core.database.Txn
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.Wallet
import com.hos.app.core.database.WalletKind
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.datastore.Feature
import com.hos.app.core.quick.QuickContext
import com.hos.app.core.quick.QuickEntry
import com.hos.app.core.quick.QuickEntryParser
import com.hos.app.core.time.Dates
import com.hos.app.feature.checkin.MOOD_FACES
import com.hos.app.feature.checkin.MOOD_NAMES
import com.hos.app.ui.HosChip
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.money
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.PillShape
import kotlinx.coroutines.launch

private val EXAMPLES = listOf(
    "spent 200 food", "lunch 120 from bkash", "got 5000 salary", "+2k freelance yesterday",
    "transfer 500 cash to bkash", "lent 500 to Rafi", "Rafi paid back 200",
    "walked today", "read 30 pages", "skip gym", "feeling great", "call mum fri 6pm !1",
)

/** One box for records, transfers, debts, habit check-ins, mood, favourites and tasks — with a preview before adding. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickAddBox(app: HosApplication, nav: NavController, modifier: Modifier = Modifier) {
    val c = HosTheme.colors
    val snackbar = LocalSnackbar.current
    val money = app.database.moneyDao()
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val categories by remember { money.observeCategories() }.collectAsStateWithLifecycle(emptyList())
    val habits by remember { app.database.habitDao().observeHabits() }.collectAsStateWithLifecycle(emptyList())
    val walletRows by remember { money.observeWalletBalances() }.collectAsStateWithLifecycle(emptyList())
    val goals by remember { app.database.habitDao().observeGoals() }.collectAsStateWithLifecycle(emptyList())
    val debts by remember { money.observeDebts() }.collectAsStateWithLifecycle(emptyList())
    val favorites by remember { money.observeFavorites() }.collectAsStateWithLifecycle(emptyList())
    var text by rememberSaveable { mutableStateOf("") }
    var pick by remember(text) { mutableIntStateOf(0) } // 0 = best reading, n = alternative n-1
    var showExamples by remember { mutableStateOf(false) }
    // Gemini rewrite: what the person typed before it, so they can go back; busy while waiting.
    var original by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val speechIntent = remember { voiceIntent() }
    val canSpeak = remember { context.packageManager.queryIntentActivities(speechIntent, 0).isNotEmpty() }

    val today = Dates.today()
    val wallets = walletRows.map { it.wallet }.filter { !it.isArchived }
    val ctx = QuickContext(
        categories, habits, wallets, goals,
        if (settings.on(Feature.DEBTS)) debts else emptyList(),
        if (settings.on(Feature.FAVORITES)) favorites else emptyList(),
    )
    val result = remember(text, ctx, settings.disabledFeatures) { QuickEntryParser.parse(text, today, ctx) }?.let { r ->
        // Features that are switched off fall back to a task.
        val off = (r.entry is QuickEntry.Lend || r.entry is QuickEntry.Repay) && !settings.on(Feature.DEBTS) ||
            r.entry is QuickEntry.Mood && !settings.on(Feature.CHECKIN)
        if (off) r.alternatives.firstOrNull()?.let { com.hos.app.core.quick.QuickResult(it) } else r
    }
    val options = result?.let { listOf(it.entry) + it.alternatives }.orEmpty()
    val entry = options.getOrNull(pick)
    val defaultWallet = wallets.firstOrNull { it.kind == WalletKind.LIQUID } ?: wallets.firstOrNull()
    fun walletName(id: Long?) = wallets.firstOrNull { it.id == id }?.name ?: defaultWallet?.name
    val problem = problemOf(entry, defaultWallet, settings.skipEnabled)

    // Voice: of the recogniser's guesses, prefer one that reads as something other than a plain task.
    val listen = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val guesses = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS).orEmpty().filter { it.isNotBlank() }
        if (guesses.isEmpty()) return@rememberLauncherForActivityResult
        text = guesses.firstOrNull { g -> QuickEntryParser.parse(g, today, ctx)?.entry.let { it != null && it !is QuickEntry.NewTask } } ?: guesses.first()
    }

    val geminiReady = settings.geminiOn && settings.geminiKeySealed.isNotEmpty()

    fun askGemini() {
        if (asking || text.isBlank()) return
        val line = text
        asking = true
        scope.launch {
            val key = com.hos.app.core.backup.KeystoreBox.open(settings.geminiKeySealed)
            if (key == null) {
                snackbar?.show("Gemini key couldn't be read — enter it again in Settings")
            } else {
                runCatching { com.hos.app.core.ai.Gemini.format(key, settings.geminiModel, line, ctx, today) }
                    .onSuccess { formatted ->
                        // Only replace if the person hasn't kept typing meanwhile.
                        if (text == line) { original = line; text = formatted }
                    }
                    .onFailure { snackbar?.show(it.message ?: "Gemini didn't answer") }
                key.fill(' ')
            }
            asking = false
        }
    }

    fun millisOf(day: Long, minute: Int?): Long =
        if (day == today && minute == null) System.currentTimeMillis() else Dates.millis(day, minute ?: 12 * 60)

    fun add() {
        val e = entry ?: return
        if (problem != null) { snackbar?.show(problem); return }
        app.applicationScope.launch {
            when (e) {
                is QuickEntry.Record -> {
                    val id = app.money.saveTxn(e.toTxn(defaultWallet!!, millisOf(e.day, e.minute)))
                    snackbar?.show("Record added", "Undo") { app.applicationScope.launch { app.money.deleteTxns(listOf(id)) } }
                }
                is QuickEntry.Records -> {
                    val ids = e.items.map { app.money.saveTxn(it.toTxn(defaultWallet!!, millisOf(it.day, it.minute))) }
                    snackbar?.show("${ids.size} records added", "Undo") { app.applicationScope.launch { app.money.deleteTxns(ids) } }
                }
                is QuickEntry.HabitLog -> {
                    val prev = app.database.habitDao().entry(e.habitId, e.day)
                    app.habits.setEntry(e.habitId, e.day, e.value, prev?.notes.orEmpty())
                    snackbar?.show("${e.name}: ${e.label.lowercase()}", "Undo") {
                        app.applicationScope.launch { app.habits.setEntry(e.habitId, e.day, prev?.value ?: EntryValue.UNKNOWN, prev?.notes.orEmpty()) }
                    }
                }
                is QuickEntry.NewTask -> {
                    val q = e.q
                    app.tasks.save(Task(title = q.title, priority = q.priority, dueEpochDay = q.dueEpochDay, dueMinute = q.dueMinute, tags = q.tags,
                        repeatUnit = q.repeatUnit, repeatEvery = q.repeatEvery, startEpochDay = q.startEpochDay))
                    snackbar?.show("Task added")
                }
                is QuickEntry.Lend -> {
                    val at = millisOf(e.day, null)
                    app.money.addDebt(Debt(person = e.person, amountMinor = e.amountMinor, iOwe = e.iOwe, createdAt = at), e.walletId ?: defaultWallet?.id, at)
                    snackbar?.show(if (e.iOwe) "Debt to ${e.person} added" else "${e.person} owes you — added to Debts")
                }
                is QuickEntry.Repay -> {
                    val d = money.debt(e.debtId) ?: return@launch
                    app.money.repayDebt(d, e.amountMinor, e.walletId ?: defaultWallet?.id)
                    snackbar?.show("Repayment recorded")
                }
                is QuickEntry.Mood -> {
                    val dao = app.database.habitDao()
                    val prev = dao.dayNote(e.day)
                    val note = listOfNotNull(prev?.note?.takeIf { it.isNotBlank() }, e.note.takeIf { it.isNotBlank() }).joinToString(" · ")
                    dao.upsertDayNote((prev ?: DayNote(e.day)).copy(mood = e.mood, note = note))
                    snackbar?.show("Mood saved", "Undo") { app.applicationScope.launch { dao.upsertDayNote(prev ?: DayNote(e.day)) } }
                }
                is QuickEntry.UseFavorite -> {
                    val f = favorites.firstOrNull { it.id == e.favoriteId } ?: return@launch
                    val id = app.money.addFavorite(f)
                    snackbar?.show("Added ${f.title}", "Undo") { app.applicationScope.launch { app.money.deleteTxns(listOf(id)) } }
                }
            }
        }
        text = ""
        original = null
    }

    Column(modifier.fillMaxWidth()) {
        // The home screen's primary input: taller than other fields, sage-edged, with a "+" badge so it reads as the place to start.
        OutlinedTextField(
            value = text, onValueChange = { text = it }, singleLine = true, shape = PillShape,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 17.sp),
            placeholder = { Text("Add money, a task, habit or mood…", color = c.dim, fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.sage, unfocusedBorderColor = c.sage.copy(alpha = 0.45f), focusedTextColor = c.text,
                unfocusedTextColor = c.text, focusedContainerColor = c.card, unfocusedContainerColor = c.card, cursorColor = c.sage),
            leadingIcon = {
                androidx.compose.foundation.layout.Box(
                    Modifier.padding(start = 10.dp).size(40.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.sageSoft),
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.material3.Icon(com.hos.app.ui.HosIcons.Plus, null, tint = c.sage, modifier = Modifier.size(22.dp)) }
            },
            trailingIcon = if (canSpeak) { {
                androidx.compose.foundation.layout.Box(Modifier.padding(end = 6.dp)) {
                    com.hos.app.ui.IconAction(com.hos.app.ui.HosIcons.Mic, "Speak instead of typing", {
                        runCatching { listen.launch(speechIntent) }.onFailure { snackbar?.show("Voice input isn't available on this phone") }
                    }, tint = c.sage)
                }
            } } else null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        )
        if (geminiReady && (text.isNotBlank() || original != null)) Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 8.dp, top = 6.dp),
        ) {
            if (text.isNotBlank()) HosChip(if (asking) "Asking Gemini…" else "✨ Ask Gemini", false, { askGemini() })
            original?.let { o -> HosChip("Use what I typed", false, { text = o; original = null }) }
        }
        if (entry == null) {
            Text(if (showExamples) "Hide examples" else "Examples", fontSize = 12.sp, color = c.sage,
                modifier = Modifier.padding(start = 20.dp, top = 4.dp).clickable { showExamples = !showExamples }.padding(vertical = 4.dp)) // Compose still extends the touch area to 48dp
            if (showExamples) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                EXAMPLES.forEach { ex -> HosChip(ex, false, { text = ex }) }
            }
            return@Column
        }
        Column(Modifier.padding(start = 12.dp, top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(kindOf(entry), fontSize = 11.sp, color = c.faint, fontWeight = FontWeight.SemiBold)
                    describe(entry, settings, categories.associate { it.id to it.name }, ::walletName, goals.associate { it.id to it.title }, today).forEach {
                        Text(it, fontSize = 13.sp, color = c.text)
                    }
                    if (problem != null) Text(problem, fontSize = 12.sp, color = c.terra)
                }
                if (entry is QuickEntry.Record && entry.type != TxnType.TRANSFER) {
                    Text("Edit", fontSize = 13.sp, color = c.sage, modifier = Modifier.clickable {
                        nav.navigate(Routes.txn(type = entry.type, amount = entry.amountMinor, title = entry.title, wallet = entry.walletId ?: 0))
                        text = ""
                    }.padding(8.dp))
                }
                PillButton("Add", { add() }, style = PillStyle.TONAL, enabled = problem == null)
            }
            if (options.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                Text("Not right?", fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(vertical = 8.dp))
                options.forEachIndexed { i, o -> if (i != pick) HosChip("As ${kindOf(o).lowercase()}", false, { pick = i }) }
            }
        }
    }
}

/** System speech recogniser, English (the quick-add parser reads English), offline when the phone can. */
private fun voiceIntent() = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    val locale = java.util.Locale.getDefault()
    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, if (locale.language == "en") locale.toLanguageTag() else "en-IN")
    putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a record, task, habit or mood")
    putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 5)
    putExtra(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
}

private fun QuickEntry.Record.toTxn(defaultWallet: Wallet, millis: Long) = Txn(
    type = type, amountMinor = amountMinor, walletId = walletId ?: defaultWallet.id, toWalletId = toWalletId,
    categoryId = categoryId, title = title, tags = tags, epochMillis = millis, goalId = goalId,
)

private fun problemOf(e: QuickEntry?, defaultWallet: Wallet?, skipAllowed: Boolean): String? = when (e) {
    is QuickEntry.Record -> when {
        defaultWallet == null && e.walletId == null -> "Add a wallet first"
        e.type == TxnType.TRANSFER && e.walletId == null && defaultWallet?.id == e.toWalletId -> "Say where it comes from, e.g. \"… from bkash\""
        e.type == TxnType.TRANSFER && e.walletId == e.toWalletId -> "From and to are the same wallet"
        else -> null
    }
    is QuickEntry.Records -> if (defaultWallet == null) "Add a wallet first" else null
    is QuickEntry.NewTask -> if (e.q.title.isBlank()) "Add a few words for the task" else null
    is QuickEntry.HabitLog -> if (e.value == EntryValue.SKIP && !skipAllowed) "Skip days are off in Settings" else null
    else -> null
}

private fun kindOf(e: QuickEntry): String = when (e) {
    is QuickEntry.Record -> when (e.type) { TxnType.INCOME -> "Income"; TxnType.TRANSFER -> "Transfer"; else -> "Expense" }
    is QuickEntry.Records -> "${e.items.size} records"
    is QuickEntry.HabitLog -> "Habit check-in"
    is QuickEntry.NewTask -> "Task"
    is QuickEntry.Lend -> if (e.iOwe) "Borrowed" else "Lent"
    is QuickEntry.Repay -> "Repayment"
    is QuickEntry.Mood -> "Mood"
    is QuickEntry.UseFavorite -> "Favourite"
}

private fun describe(
    e: QuickEntry, s: AppSettings, cats: Map<Long, String>, wallet: (Long?) -> String?, goals: Map<Long, String>, today: Long,
): List<String> {
    fun day(d: Long) = if (d == today) null else Dates.relativeDay(d)
    fun record(r: QuickEntry.Record) = listOfNotNull(
        s.money(r.amountMinor),
        r.categoryId?.let { cats[it] },
        r.title.takeIf { it.isNotBlank() },
        if (r.type == TxnType.TRANSFER) "${wallet(r.walletId)} → ${wallet(r.toWalletId)}" else wallet(r.walletId),
        day(r.day), r.minute?.let { Dates.time(it) },
        r.goalId?.let { "for ${goals[it]}" },
        r.tags.takeIf { it.isNotBlank() }?.split(',')?.joinToString(" ") { "#$it" },
    ).joinToString(" · ")
    return when (e) {
        is QuickEntry.Record -> listOf(record(e))
        is QuickEntry.Records -> e.items.map(::record)
        is QuickEntry.HabitLog -> listOf(listOfNotNull(e.name, e.label, day(e.day) ?: "today").joinToString(" · "))
        is QuickEntry.NewTask -> listOf(listOfNotNull(
            e.q.title,
            e.q.startEpochDay?.let { "starts " + Dates.relativeDay(it) },
            e.q.dueEpochDay?.let { Dates.relativeDay(it) }, e.q.dueMinute?.let { Dates.time(it) },
            e.q.repeatUnit?.let { "repeats" },
            e.q.priority.takeIf { it < 4 }?.let { "P$it" },
            e.q.tags.takeIf { it.isNotBlank() }?.split(',')?.joinToString(" ") { "#$it" },
        ).joinToString(" · "))
        is QuickEntry.Lend -> listOf(listOfNotNull(
            if (e.iOwe) "You owe ${e.person}" else "${e.person} owes you", s.money(e.amountMinor),
            (if (e.iOwe) "into " else "from ") + wallet(e.walletId), day(e.day),
        ).joinToString(" · "))
        is QuickEntry.Repay -> listOf("${e.person} · ${s.money(e.amountMinor)} · ${wallet(e.walletId)}")
        is QuickEntry.Mood -> listOf(listOfNotNull("${MOOD_FACES[e.mood - 1]} ${MOOD_NAMES[e.mood - 1]}", e.note.takeIf { it.isNotBlank() }, day(e.day)).joinToString(" · "))
        is QuickEntry.UseFavorite -> listOf(e.title)
    }
}
