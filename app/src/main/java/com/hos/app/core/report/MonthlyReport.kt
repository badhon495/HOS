package com.hos.app.core.report

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.hos.app.HosApplication
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.WalletKind
import com.hos.app.core.database.totalOf
import com.hos.app.core.habits.observeStats
import com.hos.app.core.money.Money
import com.hos.app.core.money.MoneyPeriod
import com.hos.app.core.time.Dates
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Everything the one-page monthly report shows. Amounts in main-currency minor units. */
data class ReportData(
    val title: String,
    val income: Long,
    val expense: Long,
    val savings: Long,
    val topCategories: List<Pair<String, Long>>,
    val habits: List<Pair<String, Int>>, // name to % of days done in the period
    val tasksDone: Int,
    val moodAverage: Double?,
    val moodDays: Int,
)

/** Builds a shareable PNG summary of one money period: spending, savings, habits, tasks and mood. */
object MonthlyReport {

    suspend fun gather(app: HosApplication, month: LocalDate, startDay: Int, label: String): ReportData = withContext(Dispatchers.IO) {
        val from = MoneyPeriod.start(month, startDay)
        val to = minOf(MoneyPeriod.end(month, startDay), Dates.today() + 1)
        val money = app.database.moneyDao()
        val rows = money.between(Dates.startOfDay(from), Dates.startOfDay(to))
        fun v(r: com.hos.app.core.database.TxnRow) = (r.txn.amountMinor * r.walletRate).roundToLong()
        val expenses = rows.filter { it.txn.type == TxnType.EXPENSE }
        val top = expenses.groupBy { it.catName ?: "Uncategorised" }.map { (k, list) -> k to list.sumOf(::v) }.sortedByDescending { it.second }.take(5)
        val stats = app.database.habitDao().observeStats(Dates.today()).first()
        val days = (to - from).coerceAtLeast(1)
        val habits = stats.map { st -> st.habit.name to ((from until to).count { st.completedAt(it) } * 100 / days).toInt() }.sortedByDescending { it.second }.take(6)
        val moods = app.database.habitDao().dayNotesBetween(from, to).filter { it.mood > 0 }
        ReportData(
            title = label,
            income = rows.filter { it.txn.type == TxnType.INCOME }.sumOf(::v),
            expense = expenses.sumOf(::v),
            savings = money.observeWalletBalances().first().totalOf(WalletKind.SAVINGS),
            topCategories = top,
            habits = habits,
            tasksDone = app.database.taskDao().doneBetween(Dates.startOfDay(from), Dates.startOfDay(to)),
            moodAverage = moods.takeIf { it.isNotEmpty() }?.map { it.mood }.let { it?.average() },
            moodDays = moods.size,
        )
    }

    fun render(d: ReportData, symbol: String, symbolAfter: Boolean): Bitmap {
        val w = 1080
        val h = 1500 + d.topCategories.size * 70 + d.habits.size * 70
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val bg = 0xFF15130F.toInt(); val card = 0xFF221F1A.toInt(); val text = 0xFFF2EDE4.toInt(); val dim = 0xFFA8A092.toInt()
        val sage = 0xFFAEBF92.toInt(); val terra = 0xFFE39A73.toInt()
        cv.drawColor(bg)
        fun paint(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        fun money(m: Long) = Money.format(m, symbol, symbolAfter)
        val pad = 64f
        var y = 120f
        cv.drawText("HOS · Monthly report", pad, y, paint(34f, dim)); y += 80
        cv.drawText(d.title, pad, y, paint(64f, text, true)); y += 60

        fun section(title: String, rows: Int, body: (top: Float) -> Unit) {
            y += 40
            val height = 90f + rows * 70f
            cv.drawRoundRect(RectF(pad - 24, y, w - pad + 24, y + height), 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = card })
            cv.drawText(title, pad, y + 60, paint(36f, text, true))
            body(y + 120)
            y += height
        }
        section("Money", 3) { top ->
            val cols = listOf(Triple("Income", d.income, sage), Triple("Spent", d.expense, terra), Triple("Net", d.income - d.expense, if (d.income >= d.expense) sage else terra))
            cols.forEachIndexed { i, (label, value, color) ->
                val x = pad + i * (w - 2 * pad) / 3
                cv.drawText(label, x, top, paint(30f, dim))
                cv.drawText(money(value), x, top + 56, paint(44f, color, true))
            }
            cv.drawText("Savings now: ${money(d.savings)}", pad, top + 140, paint(32f, dim))
        }
        if (d.topCategories.isNotEmpty()) section("Where it went", d.topCategories.size) { top ->
            val max = d.topCategories.first().second.coerceAtLeast(1)
            d.topCategories.forEachIndexed { i, (name, value) ->
                val ty = top + i * 70
                cv.drawText(name, pad, ty, paint(32f, text))
                val valueText = money(value)
                cv.drawText(valueText, w - pad - paint(32f, text).measureText(valueText), ty, paint(32f, text))
                val barW = (w - 2 * pad) * value / max
                cv.drawRoundRect(RectF(pad, ty + 14, pad + barW, ty + 26), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = terra })
            }
        }
        if (d.habits.isNotEmpty()) section("Habits · days done", d.habits.size) { top ->
            d.habits.forEachIndexed { i, (name, pct) ->
                val ty = top + i * 70
                cv.drawText(name, pad, ty, paint(32f, text))
                val p = "$pct%"
                cv.drawText(p, w - pad - paint(32f, text).measureText(p), ty, paint(32f, sage, true))
                cv.drawRoundRect(RectF(pad, ty + 14, pad + (w - 2 * pad) * pct / 100f, ty + 26), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sage })
            }
        }
        section("Life", 2) { top ->
            cv.drawText("${d.tasksDone} tasks completed", pad, top, paint(34f, text))
            val mood = d.moodAverage?.let { "Mood %.1f / 5 over %d check-ins".format(it, d.moodDays) } ?: "No mood check-ins"
            cv.drawText(mood, pad, top + 70, paint(34f, text))
        }
        return Bitmap.createBitmap(bmp, 0, 0, w, minOf(h, (y + 80).toInt()))
    }

    /** Writes the PNG to cache and opens the share sheet. */
    fun share(context: Context, bmp: Bitmap, name: String) {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share monthly report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
