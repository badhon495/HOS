package com.hos.app.core.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.money.Money
import com.hos.app.core.notifications.Reminders
import kotlinx.coroutines.launch

/**
 * Turns money SMS into a "record this?" notification. The message is read once here and never stored;
 * nothing is saved until the person opens the suggestion and taps Save.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // Long SMS arrive in parts; join them per sender.
        val bySender = messages.groupBy { it.originatingAddress.orEmpty() }.mapValues { (_, parts) -> parts.joinToString("") { it.messageBody.orEmpty() } }
        val app = context.applicationContext as HosApplication
        val pending = goAsync()
        app.applicationScope.launch {
            try {
                val s = app.prefs.current()
                if (!s.smsSuggest) return@launch
                val wallets = app.database.moneyDao().wallets().filter { !it.isArchived }
                bySender.forEach { (sender, body) ->
                    val sug = SmsParser.parse(sender, body) ?: return@forEach
                    val wallet = SmsParser.matchWallet(sug.sender, wallets) { it.name }
                    val route = Routes.txn(type = sug.type, amount = sug.amountMinor, title = sug.title, wallet = wallet?.id ?: 0)
                    val kind = when (sug.type) { 1 -> "income"; 2 -> "transfer"; else -> "expense" }
                    Reminders.showSimple(
                        context, Reminders.CH_SMS, Reminders.smsCode(body),
                        "Add $kind ${Money.format(sug.amountMinor, s.currencySymbol, s.symbolAfter)}?",
                        "${sug.title}${wallet?.let { " · ${it.name}" } ?: ""} — tap to review and save",
                        route,
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }
}
