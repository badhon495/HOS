package com.hos.app.core.quick

import com.hos.app.core.database.Category
import com.hos.app.core.database.Debt
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Favorite
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.QuickAdd
import com.hos.app.core.database.TaskRepository
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.Wallet
import com.hos.app.core.database.WalletKind
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** What a line typed into the quick-add box means. Days are epoch days; amounts minor units. */
sealed interface QuickEntry {
    /** A record. [walletId] null = the default wallet; transfers carry [toWalletId]. */
    data class Record(
        val type: Int, val amountMinor: Long, val categoryId: Long? = null, val title: String = "",
        val walletId: Long? = null, val toWalletId: Long? = null, val day: Long, val minute: Int? = null,
        val tags: String = "", val goalId: Long? = null,
    ) : QuickEntry

    /** Several records typed at once ("spent 200 food, 50 bus"). */
    data class Records(val items: List<Record>) : QuickEntry

    /** [value]: [EntryValue] for yes/no habits (done, skip, missed) or amount × 1000 for measurable ones. */
    data class HabitLog(val habitId: Long, val name: String, val day: Long, val value: Int, val label: String) : QuickEntry

    data class NewTask(val q: QuickAdd) : QuickEntry

    /** New debt: [iOwe] = borrowed. [walletId] null = the default wallet. */
    data class Lend(val person: String, val amountMinor: Long, val iOwe: Boolean, val walletId: Long?, val day: Long) : QuickEntry

    /** Part or full repayment of an open debt. */
    data class Repay(val debtId: Long, val person: String, val amountMinor: Long, val walletId: Long?) : QuickEntry

    data class Mood(val day: Long, val mood: Int, val note: String) : QuickEntry

    data class UseFavorite(val favoriteId: Long, val title: String) : QuickEntry
}

/** What the box knows about: names it can match words against. */
data class QuickContext(
    val categories: List<Category> = emptyList(),
    val habits: List<Habit> = emptyList(),
    val wallets: List<Wallet> = emptyList(),
    val goals: List<LifeGoal> = emptyList(),
    val debts: List<Debt> = emptyList(),
    val favorites: List<Favorite> = emptyList(),
)

/** The best reading of the line, plus other plausible readings the person can switch to. */
data class QuickResult(val entry: QuickEntry, val alternatives: List<QuickEntry> = emptyList())

/** Largest amount accepted (minor units): ৳1,000,000,000,000. Anything bigger is a typo, not money. */
const val MAX_AMOUNT_MINOR = 100_000_000_000_000L

/**
 * Understands, among others:
 * - money: "spent 200 food", "lunch 120", "-80 rickshaw", "+5000 salary", "got 2k freelance", "1.5 lakh bonus", "rent 15000/-",
 *   "৳450 groceries from bkash yesterday #family", "coffee 150 at 4pm", "spent 200 food, 50 bus and 30 tea"
 * - transfers: "transfer 500 from cash to bkash", "moved 2000 to savings", "cash out 1000 from bkash"
 * - debts: "lent 500 to Rafi", "borrowed 1000 from Mitu via bkash", "Rafi owes me 500", "I owe Mitu 300",
 *   "Rafi paid back 200", "Rafi paid back" (all of it), "paid Mitu 300" when you owe Mitu
 * - habits: "walked today", "did read 20", "read 30 pages", "skip gym", "missed meditation yesterday", "meditated", "didn't walk"
 * - mood: "feeling great", "mood 4 long day", "mood: 5", "today was awful", "feeling 4/5 tired"
 * - favourites: the favourite's name ("bus")
 * - tasks: everything else, with dates, times, repeats, !priority and #tags; "task: …" / "remind me to …" force a task.
 */
object QuickEntryParser {

    fun parse(text: String, today: Long, ctx: QuickContext): QuickResult? {
        val raw = normalize(text)
        // Nothing to go on: blank, or only punctuation and symbols.
        if (raw.none { it.isLetterOrDigit() }) return null

        forcedTask(raw, today)?.let { return it }
        val lower = raw.lowercase()
        ctx.favorites.firstOrNull { f -> f.title.isNotBlank() && (lower == f.title.lowercase() || lower == "fav ${f.title.lowercase()}") }
            ?.let { return QuickResult(QuickEntry.UseFavorite(it.id, it.title), listOfNotNull(taskOrNull(raw, today))) }

        val t = Tokens.of(raw)
        parseMood(raw, t, today)?.let { return QuickResult(it, listOfNotNull(taskOrNull(raw, today))) }
        parseDebt(t, today, ctx)?.let { return QuickResult(it, listOfNotNull(taskOrNull(raw, today))) }
        parseTransfer(t, today, ctx)?.let { return QuickResult(it, listOfNotNull(taskOrNull(raw, today))) }
        parseRecords(raw, today, ctx)?.let { (entry, sure) ->
            return QuickResult(entry, listOfNotNull(flipped(entry)) + if (sure) emptyList() else listOfNotNull(taskOrNull(raw, today)))
        }
        val habit = parseHabit(t, today, ctx)
        if (habit?.second == true) return QuickResult(habit.first, listOfNotNull(taskOrNull(raw, today)))

        // Just a number ("200"): most likely money spent, nothing else to go on.
        val asTask = taskOrNull(raw, today) ?: return t.amount()?.let {
            val r = QuickEntry.Record(TxnType.EXPENSE, it.minor, title = t.titleWithout(it.indices + t.priorityMarks(), filler), day = today)
            QuickResult(r, listOfNotNull(flipped(r)))
        }
        // Other readings worth one tap: a check-in for a habit it mentions, or money for a number in it.
        val alts = ArrayList<QuickEntry>()
        habit?.first?.let { alts += it }
        t.amount()?.let { a ->
            val r = QuickEntry.Record(TxnType.EXPENSE, a.minor, title = t.titleWithout(a.indices + t.priorityMarks(), filler), day = today)
            alts += r; flipped(r)?.let { alts += it }
        }
        return QuickResult(asTask, alts)
    }

    /** The same amount as the other money direction, so "Not right?" always offers income and expense. Category is dropped: it belongs to one type. */
    private fun flipped(e: QuickEntry): QuickEntry.Record? = (e as? QuickEntry.Record)?.takeIf { it.type != TxnType.TRANSFER }
        ?.let { it.copy(type = if (it.type == TxnType.INCOME) TxnType.EXPENSE else TxnType.INCOME, categoryId = null) }

    /** Curly quotes, dashes and odd spaces to plain ones so the rules below see one spelling. */
    private fun normalize(text: String): String = SpokenNumbers.toDigits(text.replace(Regex("\\s+"), " ").trim())
        .replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
        .replace('–', '-').replace('—', '-').replace('−', '-')
        .replace(' ', ' ').replace(Regex("\\s+"), " ").trim()

    // ---------- tasks ----------

    private val taskPrefix = Regex("""^(task|todo|to do|to-do)\s*[:\-]?\s+|^remind me to\s+|^remember to\s+""", RegexOption.IGNORE_CASE)

    private fun forcedTask(raw: String, today: Long): QuickResult? {
        val m = taskPrefix.find(raw) ?: return null
        return taskOrNull(raw.substring(m.range.last + 1), today)?.let { QuickResult(it) }
    }

    /** A task needs words: "200" or "!!" alone isn't one. */
    private fun taskOrNull(raw: String, today: Long): QuickEntry.NewTask? =
        TaskRepository.parseQuickAdd(raw, today).takeIf { q -> q.title.any { it.isLetter() } }?.let { QuickEntry.NewTask(it) }

    // ---------- mood ----------

    private val moodWords = mapOf(
        "awful" to 1, "terrible" to 1, "horrible" to 1, "worst" to 1, "miserable" to 1, "depressed" to 1,
        "bad" to 2, "sad" to 2, "low" to 2, "tired" to 2, "down" to 2, "stressed" to 2, "rough" to 2, "sick" to 2, "anxious" to 2, "upset" to 2,
        "okay" to 3, "ok" to 3, "fine" to 3, "meh" to 3, "alright" to 3, "average" to 3, "normal" to 3, "so-so" to 3,
        "good" to 4, "nice" to 4, "happy" to 4, "productive" to 4, "calm" to 4, "better" to 4, "relaxed" to 4,
        "great" to 5, "amazing" to 5, "awesome" to 5, "excellent" to 5, "fantastic" to 5, "wonderful" to 5, "best" to 5, "blessed" to 5,
    )
    // Only phrases that clearly talk about the day or one's feelings; "had a good lunch 200" is money, not mood.
    private val moodLead = Regex("""^(mood|feeling|feel|felt|i feel|i'm feeling|im feeling|today was|today felt|today's been|day was|the day was)\b\s*(?:a\s+|very\s+|so\s+|really\s+|pretty\s+|quite\s+|super\s+)?""", RegexOption.IGNORE_CASE)

    private fun parseMood(raw: String, t: Tokens, today: Long): QuickEntry.Mood? {
        val lead = moodLead.find(raw) ?: return null
        var rest = raw.substring(lead.range.last + 1).trim().trimStart(':', '-', ',', '=').trim()
        var day = today
        Regex("""^yesterday\b[,:]?\s*""", RegexOption.IGNORE_CASE).find(rest)?.let { day = today - 1; rest = rest.substring(it.range.last + 1) }
        val first = rest.split(Regex("[\\s,.!:;]+")).firstOrNull()?.lowercase().orEmpty()
        val mood = first.removeSuffix("/5").toIntOrNull()?.takeIf { it in 1..5 } ?: moodWords[first] ?: return null
        var note = rest.substring(minOf(rest.length, first.length)).trim().trimStart(',', '.', '-', ':', '!', ';').trim()
        Regex("""\byesterday\b""", RegexOption.IGNORE_CASE).find(note)?.let { day = today - 1; note = note.removeRange(it.range).replace(Regex("\\s+"), " ").trim() }
        // A money amount in the rest ("feeling good, spent 200 food") means this line is about money.
        if (t.amounts().any { it.hadCurrency || it.sign != 0 } || t.lower.any { it in expenseVerbs || it in incomeVerbs }) return null
        return QuickEntry.Mood(day, mood, note.replaceFirstChar { it.uppercase() })
    }

    // ---------- money ----------

    private val expenseVerbs = setOf("spent", "sent", "spending", "paid", "bought", "purchased", "cost", "costs", "expense", "gave", "donated", "tipped")
    /** "pay rent", "buy milk": a to-do unless a currency or sign says it's money already spent. */
    private val imperativeVerbs = setOf("pay", "buy", "spend", "purchase", "get", "send")
    private val incomeVerbs = setOf("got", "received", "receive", "earned", "earn", "refunded", "sold", "won")
    /** Say "income" but stay in the title ("bonus", "refund"). */
    private val incomeNouns = setOf("income", "salary", "bonus", "refund", "cashback", "profit", "dividend", "interest")
    private val filler = setOf("on", "for", "in", "at", "a", "an", "the", "of", "to", "my", "some", "from", "via", "with", "using", "by", "and")

    /** Words that point at a seeded category even when its name isn't typed. Keys are category names, lowercase. */
    private val categoryHints = mapOf(
        "food" to listOf("lunch", "dinner", "breakfast", "snack", "snacks", "tea", "coffee", "cha", "restaurant", "meal", "groceries", "grocery",
            "biryani", "pizza", "burger", "fruit", "fruits", "rice", "bazar", "bazaar", "market", "food",
            "bread", "butter", "milk", "egg", "eggs", "fish", "meat", "chicken", "vegetables", "veg", "sweets", "juice", "water bottle"),
        "transport" to listOf("bus", "rickshaw", "cng", "uber", "pathao", "taxi", "cab", "fuel", "petrol", "diesel", "octane", "train", "metro", "fare", "ride", "parking", "toll", "launch"),
        "shopping" to listOf("clothes", "shirt", "shoes", "dress", "bag", "shopping", "gadget", "phone", "watch", "amazon", "daraz"),
        "bills" to listOf("electricity", "electric", "gas", "water", "internet", "wifi", "wi-fi", "mobile", "recharge", "topup", "top-up", "bill", "bills", "subscription", "netflix", "spotify"),
        "rent" to listOf("rent", "house", "flat", "landlord"),
        "health" to listOf("medicine", "medicines", "doctor", "pharmacy", "hospital", "clinic", "test", "gym", "dentist", "health"),
        "education" to listOf("book", "books", "course", "tuition", "school", "college", "university", "exam", "fees", "class", "education"),
        "fun" to listOf("movie", "movies", "cinema", "game", "games", "concert", "trip", "outing", "fun", "party"),
        "family" to listOf("family", "mom", "mum", "mother", "dad", "father", "wife", "husband", "kids", "child", "parents", "sister", "brother"),
        "salary" to listOf("salary", "payroll", "wage", "wages"),
        "freelance" to listOf("freelance", "client", "project", "upwork", "fiverr", "gig"),
        "gift" to listOf("gift", "eidi", "salami", "present"),
    )

    /** "spent 200 food, 50 bus and 30 tea": the money word carries over to the later parts. */
    private fun parseRecords(raw: String, today: Long, ctx: QuickContext): Pair<QuickEntry, Boolean>? {
        val parts = Tokens.normalizeNumbers(raw).split(Regex("""\s*(?:,|;|\band\b|&)\s*""", RegexOption.IGNORE_CASE)).filter { it.isNotBlank() }
        if (parts.size >= 2) {
            val first = parseRecord(Tokens.of(parts[0]), today, ctx, inheritedType = null)
            if (first != null) {
                val rest = parts.drop(1).map { parseRecord(Tokens.of(it), today, ctx, inheritedType = first.first.type) }
                if (rest.all { it != null }) {
                    // A wallet or date typed once (at either end) applies to all items that don't name their own.
                    val all = listOf(first.first) + rest.map { it!!.first }
                    val wallet = all.firstNotNullOfOrNull { it.walletId }
                    val day = all.map { it.day }.firstOrNull { it != today } ?: today
                    return QuickEntry.Records(all.map { it.copy(walletId = it.walletId ?: wallet, day = if (it.day == today) day else it.day) }) to true
                }
            }
        }
        return parseRecord(Tokens.of(raw), today, ctx, inheritedType = null)
    }

    /** Returns the record and whether the line clearly meant money (a money word, currency or sign). */
    private fun parseRecord(t: Tokens, today: Long, ctx: QuickContext, inheritedType: Int?): Pair<QuickEntry.Record, Boolean>? {
        val amount = t.amount() ?: return null
        val words = t.lower
        // "add 500": Home's income button is called Add, so a leading "add" before the amount means income.
        val addIncome = words.firstOrNull() == "add" && 1 in amount.indices
        val incomeVerb = addIncome || words.any { it in incomeVerbs || it in incomeNouns }
        val expenseVerb = words.any { it in expenseVerbs }
        val hasMoneyWord = incomeVerb || expenseVerb || amount.hadCurrency || amount.sign != 0 || inheritedType != null
        if (!amount.hadCurrency && amount.sign == 0 && !incomeVerb && !expenseVerb && inheritedType == null && words.any { it in imperativeVerbs }) return null
        val type = when {
            amount.sign > 0 -> TxnType.INCOME
            amount.sign < 0 -> TxnType.EXPENSE
            incomeVerb && !expenseVerb -> TxnType.INCOME
            expenseVerb -> TxnType.EXPENSE
            inheritedType != null -> inheritedType
            else -> TxnType.EXPENSE
        }
        val used = amount.indices.toMutableSet()
        if (addIncome) used += 0
        val category = matchCategory(t, type, ctx, used)
        val wallet = matchWallet(t, ctx, used)
        // Without a money word, only take it as money when a category or wallet word backs it up.
        if (!hasMoneyWord && category == null && wallet == null) return null
        // A task-looking line ("bus pass 500 next week") stays a task unless money is explicit.
        if (!hasMoneyWord && words.any { it in futureWords }) return null
        val (day, minute) = recordDate(t, today, used)
        val tags = t.tags(used)
        val goal = matchGoal(t, ctx, used)
        used += t.priorityMarks()
        words.forEachIndexed { i, w -> if (w in incomeVerbs || w in expenseVerbs || w in imperativeVerbs || w in currencyWords) used += i }
        val title = t.titleWithout(used, filler)
        return QuickEntry.Record(type, amount.minor, category?.id, title, wallet?.id, null, day, minute, tags, goal?.id) to hasMoneyWord
    }

    private val futureWords = setOf("next", "every", "daily", "weekly", "monthly", "yearly", "remind")

    private fun matchCategory(t: Tokens, type: Int, ctx: QuickContext, used: MutableSet<Int>): Category? {
        val cats = ctx.categories.filter { !it.isArchived && it.type == type && it.name.isNotBlank() }
        // 1. The category's own name (multi-word names like "Other income" too), longest first.
        for (c in cats.sortedByDescending { it.name.length }) {
            val nameWords = c.name.lowercase().split(" ")
            val at = t.findPhrase(nameWords, used) ?: if (nameWords.size == 1 && nameWords[0].length >= 3) t.findPhrase(listOf(nameWords[0] + "s"), used) else null
            if (at != null) { used += at; return c }
        }
        // 2. A hint word: it stays in the title ("lunch" is the title, Food the category).
        for ((name, hints) in categoryHints) {
            val c = cats.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: continue
            if (t.lower.indices.any { it !in used && t.lower[it] in hints }) return c
        }
        return null
    }

    private fun matchWallet(t: Tokens, ctx: QuickContext, used: MutableSet<Int>): Wallet? {
        val wallets = ctx.wallets.filter { !it.isArchived && it.name.isNotBlank() }
        for (w in wallets.sortedByDescending { it.name.length }) {
            val at = t.findPhrase(w.name.lowercase().split(" "), used) ?: continue
            used += at
            (at.first - 1).takeIf { it >= 0 && t.lower[it] in setOf("from", "via", "with", "using", "by", "in") }?.let { used += it }
            return w
        }
        return null
    }

    private fun matchGoal(t: Tokens, ctx: QuickContext, used: MutableSet<Int>): LifeGoal? {
        // Only "for <goal>" so ordinary words don't link goals by accident.
        for (i in t.lower.indices) {
            if (t.lower[i] != "for" || i + 1 >= t.lower.size || (i + 1) in used) continue
            val next = t.lower[i + 1]
            if (next.length < 3) continue
            val g = ctx.goals.filter { !it.isArchived }.firstOrNull { g ->
                g.title.lowercase().split(Regex("\\W+")).any { it.length >= 3 && it.startsWith(next) }
            } ?: continue
            used += i; used += i + 1
            return g
        }
        return null
    }

    // ---------- transfers ----------

    private val transferVerbs = setOf("transfer", "transferred", "transfered", "moved", "move", "deposit", "deposited", "withdrew", "withdraw", "withdrawn", "saved", "save", "topped")

    private fun parseTransfer(t: Tokens, today: Long, ctx: QuickContext): QuickEntry.Record? {
        val amount = t.amount() ?: return null
        val wallets = ctx.wallets.filter { !it.isArchived && it.name.isNotBlank() }
        val cashOut = t.hasPhrase("cash", "out") || "cashout" in t.lower
        val verb = cashOut || t.lower.any { it in transferVerbs }
        val toIdx = t.lower.indexOfFirst { it == "to" || it == "into" }
        if (!verb && toIdx < 0) return null
        fun walletIn(from: Int, until: Int): Pair<Wallet, IntRange>? {
            for (w in wallets.sortedByDescending { it.name.length }) {
                val nw = w.name.lowercase().split(" ")
                for (i in from until until) if (i + nw.size <= until && nw.indices.all { k -> t.lower[i + k] == nw[k] }) return w to (i until i + nw.size)
            }
            return null
        }
        val target = if (toIdx >= 0) walletIn(toIdx + 1, t.lower.size) else null
        val fromIdx = t.lower.indexOfFirst { it == "from" }
        var source = if (fromIdx >= 0) walletIn(fromIdx + 1, if (toIdx > fromIdx) toIdx else t.lower.size) else null
        if (source == null && toIdx > 0) source = walletIn(0, toIdx)?.takeIf { (it.second intersect amount.indices).isEmpty() && !(cashOut && it.first.name.equals("cash", true)) }
        val savings = wallets.firstOrNull { it.kind == WalletKind.SAVINGS }
        val cash = wallets.firstOrNull { it.name.equals("cash", ignoreCase = true) }
        val to = target?.first
            ?: (if (cashOut || t.lower.any { it == "withdrew" || it == "withdraw" || it == "withdrawn" }) cash else null)
            ?: (if (t.lower.any { it == "savings" || it == "saved" || it == "save" || it == "deposit" || it == "deposited" }) savings else null)
            ?: return null
        if (source == null && !verb) return null
        val used = amount.indices.toMutableSet()
        target?.second?.let { used += it }
        source?.second?.let { used += it }
        if (cashOut) t.lower.forEachIndexed { i, w -> if (w == "cash" || w == "out" || w == "cashout") used += i }
        val (day, minute) = recordDate(t, today, used)
        t.lower.forEachIndexed { i, w -> if (w in currencyWords || w in transferVerbs || w == "into" || w == "savings") used += i }
        used += t.priorityMarks()
        // Same wallet on both sides is kept so the box can say what's wrong instead of guessing.
        return QuickEntry.Record(TxnType.TRANSFER, amount.minor, title = t.titleWithout(used, filler), walletId = source?.first?.id, toWalletId = to.id, day = day, minute = minute, tags = t.tags(used))
    }

    // ---------- debts ----------

    private val lendWords = setOf("lent", "lend", "loaned", "loan", "advanced")
    private val borrowWords = setOf("borrowed", "borrow")
    private val repayLead = Regex("""\b(paid back|paid me back|paid me|pay back|returned|repaid|gave back|gave me back|settled|paid off|cleared)\b""", RegexOption.IGNORE_CASE)

    private fun parseDebt(t: Tokens, today: Long, ctx: QuickContext): QuickEntry? {
        val amount = t.amount()
        val walletUsed = mutableSetOf<Int>()
        val wallet = matchWallet(t, ctx, walletUsed)
        val open = ctx.debts.filter { it.settledAt == null }
        fun debtNamed(iOwe: Boolean?): Debt? = open.filter { iOwe == null || it.iOwe == iOwe }.firstOrNull { d ->
            val first = d.person.lowercase().split(" ").first()
            first.length >= 2 && t.lower.any { it == first || it == "$first's" }
        }
        fun personAfter(i: Int): String? = t.words.drop(i + 1)
            .takeWhile { w -> val l = w.lowercase().trimEnd(',', '.'); l !in filler && l !in currencyWords && Tokens.amountOf(l) == null && !l.startsWith("#") && l !in dateWords && l !in setOf("me", "i") }
            .take(2).joinToString(" ").trim(',', '.').takeIf { it.isNotBlank() && it.any(Char::isLetter) }
        fun personBefore(i: Int): String? = t.words.take(i).takeLastWhile { w -> val l = w.lowercase(); l !in filler && Tokens.amountOf(l) == null && l !in setOf("i", "me") }
            .takeLast(2).joinToString(" ").takeIf { it.isNotBlank() && it.any(Char::isLetter) }
        fun cap(d: Debt, a: Long?) = (a ?: d.remainingMinor).coerceAtMost(d.remainingMinor.takeIf { it > 0 } ?: d.amountMinor)
        val (day, _) = recordDate(t, today, mutableSetOf())

        // Repayments of an open debt, matched by the person's name. No amount = all that's left.
        if (repayLead.containsMatchIn(t.text())) {
            debtNamed(null)?.let { return QuickEntry.Repay(it.id, it.person, cap(it, amount?.minor), wallet?.id) }
        }
        // "paid Mitu 300" when you owe Mitu; "got 200 from Rafi" when Rafi owes you.
        if (t.lower.any { it == "paid" || it == "gave" || it == "sent" }) debtNamed(iOwe = true)?.let { return QuickEntry.Repay(it.id, it.person, cap(it, amount?.minor), wallet?.id) }
        if (t.lower.any { it == "got" || it == "received" }) debtNamed(iOwe = false)?.let { return QuickEntry.Repay(it.id, it.person, cap(it, amount?.minor), wallet?.id) }

        val a = amount ?: return null
        fun lend(person: String, iOwe: Boolean): QuickEntry.Lend? {
            val p = person.replaceFirstChar { it.uppercase() }
            val lender = ctx.wallets.firstOrNull { it.name.equals(person, ignoreCase = true) }
            // "borrowed 2000 from bkash": a loan from that service; the money lands there.
            if (lender != null) return if (iOwe) QuickEntry.Lend(lender.name, a.minor, true, wallet?.id ?: lender.id, day) else null
            return QuickEntry.Lend(p, a.minor, iOwe, wallet?.id, day)
        }
        val lendAt = t.lower.indexOfFirst { it in lendWords }
        if (lendAt >= 0) {
            val toAt = t.lower.indexOfFirst { it == "to" }
            val person = (if (toAt >= 0) personAfter(toAt) else null) ?: personAfter(lendAt) ?: return null
            return lend(person, iOwe = false)
        }
        val borrowAt = t.lower.indexOfFirst { it in borrowWords }
        if (borrowAt >= 0) {
            val fromAt = t.lower.indexOfFirst { it == "from" }
            val person = (if (fromAt >= 0) personAfter(fromAt) else null) ?: return null
            return lend(person, iOwe = true)
        }
        // "Rafi owes me 500" / "I owe Mitu 300".
        val owesAt = t.lower.indexOfFirst { it == "owes" }
        if (owesAt > 0 && t.lower.getOrNull(owesAt + 1) == "me") personBefore(owesAt)?.let { return lend(it, iOwe = false) }
        val oweAt = t.lower.indexOfFirst { it == "owe" }
        if (oweAt >= 0 && t.lower.getOrNull(oweAt - 1) == "i") personAfter(oweAt)?.let { return lend(it, iOwe = true) }
        return null
    }

    // ---------- habits ----------

    private val doneWords = setOf("did", "done", "finished", "completed", "complete", "✓", "✔")
    private val skipWords = setOf("skip", "skipped", "skipping", "rest", "off")
    private val missWords = setOf("missed", "miss", "didn't", "didnt", "did not", "not", "no", "forgot", "failed", "couldn't", "couldnt", "never")
    /** Words in habit names too generic to identify the habit ("Walk 30 minutes" is about walking, not minutes). */
    private val genericWords = setOf("minutes", "minute", "mins", "min", "hours", "hour", "hrs", "pages", "page", "times", "time", "daily", "day", "days",
        "glasses", "glass", "steps", "km", "every", "each", "the", "and", "for", "with", "more", "less", "before", "after", "morning", "night", "evening")

    /** The check-in and whether it's confident enough to be the main reading. */
    private fun parseHabit(t: Tokens, today: Long, ctx: QuickContext): Pair<QuickEntry.HabitLog, Boolean>? {
        val used = mutableSetOf<Int>()
        val (day, _) = recordDate(t, today, used)
        var best: Triple<Habit, Set<Int>, Int>? = null
        for (h in ctx.habits.filter { !it.isArchived }) {
            val nameWords = h.name.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.length >= 3 && it !in genericWords }
            if (nameWords.isEmpty()) continue
            val hits = mutableSetOf<Int>()
            var score = 0
            nameWords.forEachIndexed { k, hw ->
                t.lower.forEachIndexed { i, w ->
                    if (i !in used && w.length >= 3 && stemOf(w) == stemOf(hw)) { hits += i; score += if (k == 0) 3 else 1 }
                }
            }
            if (hits.isNotEmpty() && (best == null || score > best.third)) best = Triple(h, hits, score)
        }
        val (habit, hits) = best ?: return null
        used += hits
        val habitWords = habit.name.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).toSet()
        fun status(set: Set<String>) = t.lower.indices.any { it !in hits && t.lower[it] in set && t.lower[it] !in habitWords } ||
            (set === missWords && t.hasPhrase("did", "not"))
        val skip = status(skipWords)
        val miss = status(missWords)
        val done = status(doneWords)
        val numberIdx = t.lower.indices.firstOrNull { it !in used && Tokens.amountOf(t.lower[it]) != null }
        val number = numberIdx?.let { Tokens.amountOf(t.lower[it]) }
        val unit = habit.unit.lowercase()
        val pastTense = hits.any { t.lower[it].endsWith("ed") || t.lower[it] in irregularPast }
        val leftover = t.lower.indices.count { i ->
            val w = t.lower[i]
            i !in used && i != numberIdx && w !in doneWords && w !in skipWords && w !in missWords && w !in filler && w !in dateWords &&
                w !in genericWords && w !in habitWords && !(unit.length >= 2 && w.startsWith(unit.take(3)))
        }
        val confident = skip || miss || done || leftover == 0 || (pastTense && leftover <= 1)
        val log = when {
            skip -> QuickEntry.HabitLog(habit.id, habit.name, day, EntryValue.SKIP, "Skip")
            miss -> QuickEntry.HabitLog(habit.id, habit.name, day, EntryValue.NO, "Missed")
            habit.kind == HabitKind.NUMERICAL -> {
                // Values are stored × 1000 in an Int: keep them below that limit.
                val v = number?.takeIf { it <= 2_000_000 } ?: return null
                QuickEntry.HabitLog(habit.id, habit.name, day, BigDecimal(v.toString()).movePointRight(3).toInt(), "${trim(v)} ${habit.unit}".trim())
            }
            else -> QuickEntry.HabitLog(habit.id, habit.name, day, EntryValue.YES_MANUAL, "Done")
        }
        return log to confident
    }

    private val irregularPast = setOf("ran", "read", "slept", "ate", "drank", "wrote", "swam", "went", "prayed", "studied", "did", "meditated")
    private val irregularStem = mapOf("ran" to "run", "running" to "run", "slept" to "slee", "ate" to "eat", "drank" to "drin", "wrote" to "writ",
        "swam" to "swim", "went" to "go", "studied" to "stud", "meditation" to "medi", "meditating" to "medi")

    /** Crude stem: "walked"/"walking"/"walks" -> "walk", "meditated" -> "medi". Enough to match a habit's own words. */
    private fun stemOf(w: String): String {
        irregularStem[w]?.let { return it }
        val base = w.removeSuffix("ing").removeSuffix("ed").removeSuffix("es").removeSuffix("s")
        return base.take(4)
    }

    private fun trim(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else v.toString()

    // ---------- dates for records and check-ins ----------

    private val dateWords = setOf("today", "yesterday", "yday", "tomorrow", "ago", "last", "day", "days", "week", "before", "this", "morning", "evening", "night", "tonight", "noon") + weekdayNames.keys

    /**
     * Day (and minute) a record or check-in is for; marks the words used. Mostly the past ("friday" = the last one),
     * but "tomorrow" is honoured for planned spending.
     */
    private fun recordDate(t: Tokens, today: Long, used: MutableSet<Int>): Pair<Long, Int?> {
        val date = LocalDate.ofEpochDay(today)
        var day = today
        var minute: Int? = null
        val w = t.lower
        var i = 0
        while (i < w.size) {
            val a = w[i]; val b = w.getOrNull(i + 1); val c = w.getOrNull(i + 2)
            when {
                a == "day" && b == "before" && c == "yesterday" -> { day = today - 2; used += i..i + 2; i += 3; continue }
                a == "yesterday" || a == "yday" -> { day = today - 1; used += i }
                a == "today" || a == "tonight" -> { used += i }
                a == "tomorrow" || a == "tmr" || a == "tmrw" -> { day = today + 1; used += i }
                a.toIntOrNull() != null && (b == "days" || b == "day") && c == "ago" -> { day = today - a.toInt().coerceAtMost(3650); used += i..i + 2; i += 3; continue }
                Regex("^\\d{1,3}d$").matches(a) && b == "ago" -> { day = today - a.dropLast(1).toInt(); used += i..i + 1; i += 2; continue }
                a == "last" && weekdayNames[b] != null -> { day = date.with(TemporalAdjusters.previous(DayOfWeek.of(weekdayNames[b]!!))).toEpochDay(); used += i..i + 1; i += 2; continue }
                a == "on" && weekdayNames[b] != null -> { day = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.of(weekdayNames[b]!!))).toEpochDay(); used += i..i + 1; i += 2; continue }
                weekdayNames[a] != null -> { day = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.of(weekdayNames[a]!!))).toEpochDay(); used += i }
                slashDate.matches(a) -> {
                    val g = slashDate.find(a)!!.groupValues
                    dayMonth(date, g[1].toInt(), g[2].toInt(), g[3].toIntOrNull())?.let { day = it; used += i }
                }
                monthOf(a) != null && b?.toIntOrNull()?.let { it in 1..31 } == true -> {
                    dayMonth(date, b.toInt(), monthOf(a)!!, c?.toIntOrNull()?.takeIf { it in 1900..2100 })?.let { day = it; used += i..i + 1; if (c?.toIntOrNull() in 1900..2100) used += i + 2 }
                    i += 2; continue
                }
                a.toIntOrNull()?.let { it in 1..31 } == true && monthOf(b) != null -> {
                    dayMonth(date, a.toInt(), monthOf(b)!!, c?.toIntOrNull()?.takeIf { it in 1900..2100 })?.let { day = it; used += i..i + 1; if (c?.toIntOrNull() in 1900..2100) used += i + 2 }
                    i += 2; continue
                }
                a == "at" && b != null && minuteOf(b, bare = true) != null -> { minute = minuteOf(b, bare = true); used += i..i + 1; i += 2; continue }
                minuteOf(a, bare = false) != null -> { minute = minuteOf(a, bare = false); used += i }
            }
            i++
        }
        return day to minute
    }

    private val slashDate = Regex("^(\\d{1,2})[/-](\\d{1,2})(?:[/-](\\d{2,4}))?$")

    /** Without a year, a date ahead of today means last year's (you record what already happened). */
    private fun dayMonth(today: LocalDate, d: Int, m: Int, y: Int?): Long? = runCatching {
        if (y != null) return@runCatching LocalDate.of(if (y < 100) 2000 + y else y, m, d).toEpochDay()
        var x = LocalDate.of(today.year, m, d)
        if (x.isAfter(today.plusDays(1))) x = x.minusYears(1)
        x.toEpochDay()
    }.getOrNull()

    /** "4pm", "7:30", "7.30pm", "19:05"; with [bare] (after "at") also "7" = 7:00. */
    fun minuteOf(s: String, bare: Boolean): Int? {
        val m = Regex("^(\\d{1,2})(?:[:.](\\d{2}))?(am|pm)?$").find(s) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toIntOrNull() ?: 0
        val ap = m.groupValues[3]
        val hasColon = s.contains(':')
        if (ap.isEmpty() && !hasColon && !bare) return null
        if (ap.isEmpty() && !hasColon && s.contains('.')) return null // "7.5" is a number
        if (h > 23 || min > 59 || (ap.isNotEmpty() && (h == 0 || h > 12))) return null
        if (ap == "pm" && h < 12) h += 12
        if (ap == "am" && h == 12) h = 0
        return h * 60 + min
    }

    private fun monthOf(s: String?): Int? = s?.takeIf { it.length >= 3 }?.let { months.indexOfFirst { m -> m.startsWith(it) } + 1 }?.takeIf { it > 0 }
    private val months = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    internal fun isMonth(s: String?) = monthOf(s) != null
}

private val weekdayNames = mapOf(
    "monday" to 1, "mon" to 1, "tuesday" to 2, "tue" to 2, "tues" to 2, "wednesday" to 3, "wed" to 3,
    "thursday" to 4, "thu" to 4, "thurs" to 4, "friday" to 5, "fri" to 5, "saturday" to 6, "sat" to 6, "sunday" to 7, "sun" to 7,
)

private val currencyWords = setOf("৳", "tk", "tk.", "taka", "bdt", "takas", "/-", "/=")

/** An amount found in a line: [indices] are the words it used; [sign] from a leading +/−. */
internal data class Amount(val minor: Long, val indices: Set<Int>, val hadCurrency: Boolean, val sign: Int)

/** The line split into words, with "৳200" / "200tk" / "1,500" / "15000/-" normalised so amounts are single words. */
internal class Tokens(val words: List<String>) {
    val lower = words.map { it.lowercase().trimEnd(',', '.', '!', '?', ';', ':').trimStart(',', ';', ':') }

    fun text() = words.joinToString(" ")

    fun hasPhrase(vararg p: String) = lower.indices.any { i -> p.indices.all { k -> lower.getOrNull(i + k) == p[k] } }

    fun tags(used: MutableSet<Int>): String = lower.indices.filter { lower[it].startsWith("#") && lower[it].length > 1 }
        .onEach { used += it }.joinToString(",") { words[it].removePrefix("#").trimEnd(',', '.') }

    /** "!1".."!4" priority marks (a task thing) so records don't keep them in the title. */
    fun priorityMarks(): Set<Int> = lower.indices.filter { Regex("^![1-4]$").matches(lower[it]) }.toSet()

    fun findPhrase(phrase: List<String>, used: Set<Int>): IntRange? {
        if (phrase.isEmpty() || phrase.size > lower.size) return null
        for (i in 0..lower.size - phrase.size) {
            if (phrase.indices.all { k -> i + k !in used && lower[i + k] == phrase[k] }) return i until i + phrase.size
        }
        return null
    }

    /**
     * What's left as a title. Linking words stay inside it ("lunch with Sami at Star Kabab") but go when they only
     * introduced something taken out ("for ৳200", "at 4pm", "from bkash") or sit at either end.
     */
    fun titleWithout(used: Set<Int>, linking: Set<String>): String {
        val drop = used.toMutableSet()
        lower.indices.forEach { i -> if (lower[i] in linking && (i + 1) in used) drop += i }
        val left = words.indices.filter { it !in drop }
        val first = left.indexOfFirst { lower[it] !in linking }
        val last = left.indexOfLast { lower[it] !in linking }
        if (first < 0) return ""
        return left.subList(first, last + 1).joinToString(" ") { words[it].trimEnd(',', ';') }.take(120)
    }

    /**
     * The amount in the line: "200", "1,500.50", "1,50,000", "2k", "1.5 lakh", "৳ 200", "15000/-", "+500", "-80".
     * One marked with a currency (or sign) wins; otherwise the largest plain number ("2 coffee 300" is 300).
     */
    fun amount(): Amount? {
        val all = amounts()
        return all.firstOrNull { it.hadCurrency || it.sign != 0 } ?: all.maxByOrNull { it.minor }
    }

    fun amounts(): List<Amount> {
        val found = ArrayList<Amount>()
        for (i in lower.indices) {
            var w = lower[i]
            var sign = 0
            if (w.startsWith("+")) { sign = 1; w = w.drop(1) } else if (w.startsWith("-") && w.length > 1 && w[1].isDigit()) { sign = -1; w = w.drop(1) }
            val v = amountOf(w) ?: continue
            if (!looksLikeMoney(i, w)) continue
            val idx = mutableSetOf(i)
            var value = BigDecimal(w.removePrefix("৳").removeSuffix("৳"))
            when (lower.getOrNull(i + 1)) {
                "k", "thousand", "hazar", "hajar" -> { value = value.multiply(BigDecimal(1_000)); idx += i + 1 }
                "lakh", "lac", "lakhs", "lacs" -> { value = value.multiply(BigDecimal(100_000)); idx += i + 1 }
                "crore", "crores" -> { value = value.multiply(BigDecimal(10_000_000)); idx += i + 1 }
            }
            val prev = lower.getOrNull(i - 1)
            val after = lower.getOrNull(idx.max() + 1)
            var currency = words[i].contains('৳')
            if (prev in currencyWords) { currency = true; idx += i - 1 }
            if (after in currencyWords) { currency = true; idx += idx.max() + 1 }
            val minor = value.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP)
            if (minor.signum() <= 0 || minor > BigDecimal(MAX_AMOUNT_MINOR)) continue
            if (v == 0.0) continue
            found += Amount(minor.toLong(), idx, currency, sign)
        }
        return found
    }

    /** Numbers that are times, dates, years, phone numbers or counts of something aren't money. */
    private fun looksLikeMoney(i: Int, w: String): Boolean {
        val prev = lower.getOrNull(i - 1)
        val next = lower.getOrNull(i + 1)
        val digits = w.count { it.isDigit() }
        val currency = prev in currencyWords || next in currencyWords || words[i].contains('৳')
        if (!currency) {
            if (w.length >= 4 && w.startsWith("0") && w.all { it.isDigit() }) return false // phone numbers, codes
            if (digits >= 9) return false
            if (prev == "at" && QuickEntryParser.minuteOf(w, bare = true) != null && digits <= 2) return false // "at 7"
            if (QuickEntryParser.isMonth(prev) && (w.toIntOrNull() ?: 0) in 1..31) return false // "may 5"
            if (QuickEntryParser.isMonth(next) && (w.toIntOrNull() ?: 0) in 1..31) return false // "5 may"
            if ((w.toIntOrNull() ?: 0) in 1900..2100 && (QuickEntryParser.isMonth(prev) || QuickEntryParser.isMonth(lower.getOrNull(i - 2)))) return false // "5 dec 2026"
            if (next in countWords) return false
        }
        return true
    }

    companion object {
        private val countWords = setOf("am", "pm", "days", "day", "ago", "pages", "page", "min", "mins", "minutes", "hours", "hrs", "hour",
            "times", "km", "steps", "reps", "glasses", "glass", "cups", "kg", "litres", "liters", "%", "percent", "people", "persons", "pcs", "pieces")

        /** Grouped numbers to plain digits: "1,500" / "1,000,000" / "1,50,000" (lakh grouping). */
        fun normalizeNumbers(raw: String): String =
            raw.replace(Regex("""(?<![\d,])\d{1,3}(?:,\d{2,3})*,\d{3}(?![\d,])(?:\.\d+)?""")) { it.value.replace(",", "") }

        fun of(raw: String): Tokens {
            val norm = normalizeNumbers(raw)
                .replace(Regex("""(?i)(৳|\btk\.?|\bbdt)\s*(?=\d)"""), "$1 ")
                .replace(Regex("""(?i)(\d)\s*(৳|tk\b|taka\b|bdt\b)"""), "$1 $2")
                .replace(Regex("""(\d)\s*(/-|/=)"""), "$1 $2")
                .replace(Regex("""(?i)(\d(?:\.\d+)?)\s*k\b"""), "$1 k")
                .replace(Regex("""(\d)%"""), "$1 %")
            return Tokens(norm.trim().split(Regex("\\s+")).filter { it.isNotEmpty() })
        }

        /** A plain number word, or null ("200", "1500.5", "2.5"; not "1.505" or "1e5"). */
        fun amountOf(w: String): Double? = w.removePrefix("৳").removeSuffix("৳").takeIf { Regex("^\\d+(\\.\\d{1,2})?$").matches(it) }?.toDoubleOrNull()
    }
}
