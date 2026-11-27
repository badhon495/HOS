package com.hos.app.core.money

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Money is stored as Long minor units (1/100). Floating point only at the edges. */
object Money {
    private val symbols = DecimalFormatSymbols(Locale.US)
    private val withCents = DecimalFormat("#,##0.00", symbols)
    private val noCents = DecimalFormat("#,##0", symbols)

    fun format(
        minor: Long,
        symbol: String = "৳",
        symbolAfter: Boolean = false,
        hide: Boolean = false,
        signed: Boolean = false,
    ): String {
        val sign = when {
            minor < 0 -> "−"
            signed && minor > 0 -> "+"
            else -> ""
        }
        val absMinor = abs(minor)
        val number = if (hide) "••••" else if (absMinor % 100 == 0L) noCents.format(absMinor / 100) else withCents.format(absMinor / 100.0)
        return if (symbolAfter) "$sign$number $symbol" else "$sign$symbol$number"
    }

    fun toMinor(amount: Double): Long = (amount * 100).roundToLong()

    /** Plain editable text for an amount, e.g. 1250 -> "12.5". */
    fun toInput(minor: Long): String {
        val s = (minor / 100.0).toBigDecimal().stripTrailingZeros().toPlainString()
        return if (s == "0") "" else s
    }
}

/**
 * Keypad calculator: + − × ÷ with normal precedence, decimals. Returns null
 * for incomplete or invalid input (e.g. trailing operator, divide by zero).
 */
object Expression {
    fun evaluate(input: String): Double? {
        val s = input.replace('×', '*').replace('÷', '/').replace('−', '-').replace(" ", "")
        if (s.isEmpty()) return null
        val nums = ArrayList<Double>()
        val ops = ArrayList<Char>()
        var i = 0
        var expectNumber = true
        while (i < s.length) {
            val c = s[i]
            if (expectNumber) {
                val start = i
                if (c == '-') i++
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                val token = s.substring(start, i)
                nums += token.toDoubleOrNull() ?: return null
                expectNumber = false
            } else {
                if (c !in "+-*/") return null
                ops += c
                i++
                expectNumber = true
            }
        }
        if (expectNumber) return null
        // First pass: * and /
        val n2 = arrayListOf(nums[0])
        val o2 = ArrayList<Char>()
        for (k in ops.indices) {
            val rhs = nums[k + 1]
            when (ops[k]) {
                '*' -> n2[n2.lastIndex] = n2.last() * rhs
                '/' -> { if (rhs == 0.0) return null; n2[n2.lastIndex] = n2.last() / rhs }
                else -> { o2 += ops[k]; n2 += rhs }
            }
        }
        var result = n2[0]
        for (k in o2.indices) result = if (o2[k] == '+') result + n2[k + 1] else result - n2[k + 1]
        return result
    }
}
