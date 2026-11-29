package com.hos.app.core.money

import com.hos.app.core.database.Debt
import com.hos.app.core.database.Txn
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.Wallet
import com.hos.app.core.database.WalletKind
import kotlin.math.roundToLong

/** Money at one moment, in main-currency minor units. [debts] = owed to me − I owe (unsettled). */
data class NetWorthPoint(val atMillis: Long, val available: Long, val savings: Long, val debts: Long) {
    val total: Long get() = available + savings + debts
}

object NetWorth {
    /**
     * Balances as they stood just before each instant in [moments].
     * Uses the same wallets as the Home total (not hidden, not archived) and today's exchange rates.
     */
    fun history(wallets: List<Wallet>, txns: List<Txn>, debts: List<Debt>, moments: List<Long>): List<NetWorthPoint> {
        val counted = wallets.filter { !it.isHidden && !it.isArchived }.associateBy { it.id }
        return moments.map { at ->
            val bal = HashMap<Long, Long>()
            counted.values.forEach { bal[it.id] = it.initialMinor }
            txns.forEach { t ->
                if (t.epochMillis >= at) return@forEach
                when (t.type) {
                    TxnType.INCOME -> bal.computeIfPresent(t.walletId) { _, v -> v + t.amountMinor }
                    TxnType.EXPENSE -> bal.computeIfPresent(t.walletId) { _, v -> v - t.amountMinor }
                    else -> {
                        bal.computeIfPresent(t.walletId) { _, v -> v - t.amountMinor }
                        t.toWalletId?.let { to -> bal.computeIfPresent(to) { _, v -> v + (t.toAmountMinor ?: t.amountMinor) } }
                    }
                }
            }
            fun sum(kind: Int) = bal.entries.sumOf { (id, v) -> counted[id]!!.let { w -> if (w.kind == kind) (v * w.rateToMain).roundToLong() else 0L } }
            val open = debts.filter { it.createdAt < at && (it.settledAt == null || it.settledAt >= at) }
            NetWorthPoint(at, sum(WalletKind.LIQUID), sum(WalletKind.SAVINGS), open.sumOf { if (it.iOwe) -it.remainingMinor else it.remainingMinor })
        }
    }
}
