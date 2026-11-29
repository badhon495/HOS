package com.hos.app.feature.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hos.app.HosApplication
import com.hos.app.core.database.TxnType
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.Forecast
import com.hos.app.core.money.Forecasts
import com.hos.app.core.money.MoneyPeriod
import com.hos.app.core.time.Dates
import com.hos.app.ui.HosCard
import com.hos.app.ui.money
import com.hos.app.ui.theme.HosTheme
import kotlin.math.roundToLong

/** "Safe to spend today" and where the money stands by payday. Recomputed when the balance changes. */
@Composable
fun ForecastCard(app: HosApplication, settings: AppSettings, available: Long, today: Long, modifier: Modifier = Modifier) {
    val c = HosTheme.colors
    val sd = settings.monthStartDay
    val payday = MoneyPeriod.end(MoneyPeriod.monthOf(today, sd), sd)
    val f by produceState<Forecast?>(null, available, sd) {
        val dao = app.database.moneyDao()
        // Usual spending: last 30 days of everyday expenses (bills, debts and rewards are counted separately).
        val recent = dao.between(Dates.startOfDay(today - 30), Dates.startOfDay(today))
            .filter { it.txn.type == TxnType.EXPENSE && it.txn.recurringId == null && "debt" !in it.txn.tags.split(',') }
        val usual = recent.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() } / 30
        value = Forecasts.compute(available, today, payday, dao.allRecurring(), usual)
    }
    val fc = f ?: return
    if (settings.hideBalance) return // Home's eye toggle hides money figures
    HosCard(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("Safe to spend today", fontSize = 12.sp, color = c.dim)
                Text(settings.money(fc.safePerDay), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = if (fc.safePerDay == 0L) c.terra else c.sage)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${fc.daysLeft} day${if (fc.daysLeft == 1L) "" else "s"} to ${Dates.shortDate(payday)}", fontSize = 12.sp, color = c.faint)
                if (fc.billsDue > 0) Text("${settings.money(fc.billsDue)} bills due", fontSize = 12.sp, color = c.terra)
            }
        }
        val line = when {
            fc.shortOn != null -> "At your usual spending you may run ${settings.money(-fc.lowest)} short around ${Dates.relativeDay(fc.shortOn)}."
            else -> "At your usual spending you'll have about ${settings.money(fc.endBalance)} left by ${Dates.shortDate(payday - 1)}."
        }
        Text(line, fontSize = 12.sp, color = if (fc.shortOn != null) c.terra else c.faint, modifier = Modifier.padding(top = 8.dp))
    }
}
