package com.hos.app.core.money

import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import kotlin.math.roundToLong

data class CategoryTotal(val name: String, val icon: String?, val color: Int?, val minor: Long)
data class MoneySummary(val income: Long, val expense: Long, val topCategories: List<CategoryTotal>)

object ReviewMath {
    /** Income/expense in main currency and the biggest expense categories. Transfers are ignored. */
    fun summarize(rows: List<TxnRow>, top: Int = 5): MoneySummary {
        fun main(r: TxnRow) = (r.txn.amountMinor * r.walletRate).roundToLong()
        val expenses = rows.filter { it.txn.type == TxnType.EXPENSE }
        val cats = expenses.groupBy { it.txn.categoryId }.map { (_, rs) ->
            CategoryTotal(rs.first().catName ?: "Uncategorised", rs.first().catEmoji, rs.first().catColor, rs.sumOf(::main))
        }.sortedByDescending { it.minor }.take(top)
        return MoneySummary(rows.filter { it.txn.type == TxnType.INCOME }.sumOf(::main), expenses.sumOf(::main), cats)
    }

    /** Longest run of done days inside [from, to). */
    fun longestRun(done: (Long) -> Boolean, from: Long, to: Long): Int {
        var best = 0; var run = 0
        for (d in from until to) { run = if (done(d)) run + 1 else 0; best = maxOf(best, run) }
        return best
    }
}
