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
    fun history(wallets: List<Wallet>, txns: List<Txn>, debts: List<Debt>, moments: List<Long>): List<NetWorthPoint> =
        moments.map { at ->
            val delta = HashMap<Long, Long>()
            txns.forEach { t ->
                if (t.epochMillis >= at) return@forEach
                when (t.type) {
                    TxnType.INCOME -> delta.merge(t.walletId, t.amountMinor, Long::plus)
                    TxnType.EXPENSE -> delta.merge(t.walletId, -t.amountMinor, Long::plus)
                    else -> {
                        delta.merge(t.walletId, -t.amountMinor, Long::plus)
                        t.toWalletId?.let { to -> delta.merge(to, t.toAmountMinor ?: t.amountMinor, Long::plus) }
                    }
                }
            }
            point(wallets, delta, debts, at)
        }

    /** Net worth just before [at], given each wallet's change from records before then ([MoneyDao.walletDeltasBefore]). */
    fun point(wallets: List<Wallet>, deltas: Map<Long, Long>, debts: List<Debt>, at: Long): NetWorthPoint {
        val counted = wallets.filter { !it.isHidden && !it.isArchived }
        fun sum(kind: Int) = counted.sumOf { w -> if (w.kind == kind) ((w.initialMinor + (deltas[w.id] ?: 0)) * w.rateToMain).roundToLong() else 0L }
        val open = debts.filter { it.createdAt < at && (it.settledAt == null || it.settledAt >= at) }
        return NetWorthPoint(at, sum(WalletKind.LIQUID), sum(WalletKind.SAVINGS), open.sumOf { if (it.iOwe) -it.remainingMinor else it.remainingMinor })
    }
}
