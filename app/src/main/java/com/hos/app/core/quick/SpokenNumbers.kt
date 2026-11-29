package com.hos.app.core.quick

/**
 * Voice input often spells numbers out: "spent two hundred and fifty taka on lunch", "got five thousand salary",
 * "one point five lakh". This turns runs of number words into digits so the quick-add parser can read them.
 * Single words like "one coffee" become "1 coffee" — harmless for the parser.
 */
object SpokenNumbers {
    private val units = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
        "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
    )
    private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
    private val scales = mapOf("hundred" to 100L, "thousand" to 1_000L, "lakh" to 100_000L, "lac" to 100_000L, "million" to 1_000_000L, "crore" to 10_000_000L)

    fun toDigits(text: String): String {
        val words = text.split(" ")
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val run = readNumber(words, i)
            if (run == null) { out += words[i]; i++; continue }
            out += run.first
            i = run.second
        }
        return out.joinToString(" ")
    }

    /** A number starting at [start]: its digits and the index after it, or null. */
    private fun readNumber(words: List<String>, start: Int): Pair<String, Int>? {
        fun clean(i: Int) = words.getOrNull(i)?.lowercase()?.trim(',', '.', '!', '?')?.replace("-", "")
        // Hyphenated tens ("twenty-five") arrive as one word.
        fun small(w: String?): Int? {
            if (w == null) return null
            units[w]?.let { return it }
            tens[w]?.let { return it }
            tens.entries.firstOrNull { w.startsWith(it.key) && units[w.removePrefix(it.key)]?.let { u -> u in 1..9 } == true }
                ?.let { return it.value + units[w.removePrefix(it.key)]!! }
            return null
        }
        if (small(clean(start)) == null && !(clean(start) == "a" && clean(start + 1) in scales)) return null
        var total = 0L
        var current = 0L
        var i = start
        var any = false
        while (i < words.size) {
            val w = clean(i)
            val n = small(w)
            when {
                w == "a" && clean(i + 1) in scales && !any -> { current = 1; i++; any = true }
                n != null -> {
                    // "two five" isn't a number; tens followed by a unit ("twenty five") is.
                    if (any && current % 10 != 0L && current < 100) break
                    current += n; i++; any = true
                }
                w == "hundred" && any -> { current = (if (current == 0L) 1 else current) * 100; i++ }
                w != null && w in scales && w != "hundred" && any -> { total += (if (current == 0L) 1 else current) * scales[w]!!; current = 0; i++ }
                // "two hundred and fifty": "and" only joins when a number follows.
                w == "and" && any && small(clean(i + 1)) != null -> i++
                w == "point" && any && small(clean(i + 1)) != null && small(clean(i + 1))!! < 10 -> {
                    val frac = StringBuilder()
                    var j = i + 1
                    while (small(clean(j))?.let { it < 10 } == true) { frac.append(small(clean(j))); j++ }
                    val whole = total + current
                    // A scale after the decimal ("one point five lakh") applies to the whole number.
                    val scale = clean(j)?.let { scales[it] }
                    return if (scale != null) java.math.BigDecimal("$whole.$frac").multiply(java.math.BigDecimal(scale)).stripTrailingZeros().toPlainString() to j + 1
                    else "$whole.$frac" to j
                }
                else -> break
            }
        }
        if (!any) return null
        return (total + current).toString() to i
    }
}
