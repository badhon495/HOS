package com.hos.app.core.sms

import com.hos.app.core.database.TxnType

/** A record suggested from a bank / mobile-money SMS. [type] is a [TxnType]; transfers have no destination yet. */
data class SmsSuggestion(val type: Int, val amountMinor: Long, val title: String, val sender: String)

/**
 * Reads bKash / Nagad / Rocket / bank style messages, e.g. "You have received Tk 500.00 from …",
 * "Payment Tk 350.00 to …", "A/C …1234 debited by BDT 2,500.00". Anything else (OTPs, offers, unknown wording) gives null.
 * shortcut: keyword rules tuned for Bangladeshi providers in English; add patterns as new message formats show up.
 */
object SmsParser {
    private val amount = Regex("""(?i)(?:tk\.?|bdt|৳)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    // Amounts right after these words are balances or charges, not the money that moved.
    private val notTheAmount = Regex("""(?i)(balance|bal\.?|fee|charge|vat|avail\w*|limit)[^0-9]{0,12}$""")
    private val ignore = Regex("""(?i)\b(otp|verification|code|pin|offer|discount|win|cashback offer|promo)\b""")

    private val transfer = listOf("cash out", "cashout", "withdraw", "atm")
    private val income = listOf("received", "cash in", "cashin", "credited", "deposit", "refund", "add money", "money received")
    private val expense = listOf("send money", "sent", "payment", "paid", "debited", "purchase", "recharge", "bill pay", "spent", "transferred")

    fun parse(sender: String, body: String): SmsSuggestion? {
        if (ignore.containsMatchIn(body)) return null
        val text = body.lowercase()
        val type = when {
            transfer.any { it in text } -> TxnType.TRANSFER
            income.any { it in text } -> TxnType.INCOME
            expense.any { it in text } -> TxnType.EXPENSE
            else -> return null
        }
        val minor = amount.findAll(body)
            .firstOrNull { !notTheAmount.containsMatchIn(body.substring(maxOf(0, it.range.first - 20), it.range.first)) }
            ?.groupValues?.get(1)?.replace(",", "")?.toBigDecimalOrNull()
            ?.movePointRight(2)?.toLong()
            ?.takeIf { it > 0 } ?: return null
        val name = providerName(sender)
        val what = when (type) {
            TxnType.TRANSFER -> "cash out"
            TxnType.INCOME -> "received"
            else -> if ("payment" in text || "purchase" in text) "payment" else if ("recharge" in text) "recharge" else "sent"
        }
        return SmsSuggestion(type, minor, "$name $what", name)
    }

    /** "bKash", "NAGAD" -> "Nagad", short codes stay as they are. */
    fun providerName(sender: String): String = when {
        sender.contains("bkash", true) -> "bKash"
        sender.contains("nagad", true) -> "Nagad"
        sender.contains("rocket", true) || sender == "16216" -> "Rocket"
        else -> sender.trim().lowercase().replaceFirstChar { it.uppercase() }
    }

    /** Wallet whose name matches the provider ("bkash" ~ "bKash personal"), else null. */
    fun <W> matchWallet(provider: String, wallets: List<W>, name: (W) -> String): W? {
        val p = provider.lowercase().filter { it.isLetterOrDigit() }
        if (p.isEmpty()) return null
        return wallets.firstOrNull { name(it).lowercase().filter { c -> c.isLetterOrDigit() }.let { n -> n.contains(p) || (n.isNotEmpty() && p.contains(n)) } }
    }
}
