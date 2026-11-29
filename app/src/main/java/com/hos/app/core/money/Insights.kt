package com.hos.app.core.money

import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import kotlin.math.abs
import kotlin.math.roundToLong

sealed interface Insight {
    /** Spending in [category] changed by [percent] versus the same days of the last period. */
    data class CategoryChange(val category: String, val percent: Int, val now: Long, val before: Long) : Insight
    data class TotalChange(val percent: Int, val now: Long, val before: Long) : Insight
    /** Today's spending is well above the usual daily amount. */
    data class TodayHigh(val today: Long, val usual: Long) : Insight
    data class Biggest(val title: String, val amount: Long) : Insight
}

object Insights {
    private const val MIN_CHANGE_PERCENT = 25

    private fun expense(rows: List<TxnRow>) = rows.filter { it.txn.type == TxnType.EXPENSE }
    private fun value(r: TxnRow) = (r.txn.amountMinor * r.walletRate).roundToLong()
    private fun pct(now: Long, before: Long) = ((now - before) * 100 / before).toInt()

    /**
     * [current]: this period so far. [previous]: the same number of days at the start of the last period.
     * [todaySpent]/[usualDaily] only for the period containing today (else null). At most 4 insights, most telling first.
     */
    fun compute(current: List<TxnRow>, previous: List<TxnRow>, todaySpent: Long?, usualDaily: Long?): List<Insight> {
        val out = ArrayList<Insight>()
        val cur = expense(current)
        val prev = expense(previous)
        val curTotal = cur.sumOf(::value)
        val prevTotal = prev.sumOf(::value)

        if (todaySpent != null && usualDaily != null && usualDaily > 0 && todaySpent >= usualDaily * 3 / 2) {
            out += Insight.TodayHigh(todaySpent, usualDaily)
        }
        if (prevTotal > 0 && curTotal > 0 && abs(pct(curTotal, prevTotal)) >= MIN_CHANGE_PERCENT) {
            out += Insight.TotalChange(pct(curTotal, prevTotal), curTotal, prevTotal)
        }
        // Ignore tiny categories: the change must matter against the whole period's spending.
        val floor = maxOf(curTotal, prevTotal) / 20
        val byCat = { rows: List<TxnRow> -> rows.groupBy { it.catName ?: "Uncategorised" }.mapValues { (_, v) -> v.sumOf(::value) } }
        val nowCat = byCat(cur)
        val beforeCat = byCat(prev)
        out += nowCat.mapNotNull { (cat, now) ->
            val before = beforeCat[cat] ?: 0L
            if (before <= 0 || abs(now - before) < floor) null
            else pct(now, before).takeIf { abs(it) >= MIN_CHANGE_PERCENT }?.let { Insight.CategoryChange(cat, it, now, before) }
        }.sortedByDescending { abs(it.now - it.before) }.take(2)

        cur.maxByOrNull(::value)?.takeIf { curTotal > 0 && value(it) * 4 >= curTotal }?.let {
            out += Insight.Biggest(it.txn.title.ifBlank { it.catName ?: "Uncategorised" }, value(it))
        }
        return out.take(4)
    }
}
