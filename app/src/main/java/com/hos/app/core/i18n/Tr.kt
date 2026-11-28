package com.hos.app.core.i18n

import android.content.Context
import java.util.Locale

/**
 * Minimal in-app translation: English text is the key, so any phrase without a translation
 * falls back to English instead of breaking. [lang] is set at startup and when the user
 * changes language (the activity is recreated so every screen re-reads it).
 */
object I18n {
    const val SYSTEM = ""
    const val ENGLISH = "en"
    const val BANGLA = "bn"

    @Volatile var lang: String = ENGLISH
        private set

    private fun store(context: Context) = context.getSharedPreferences("i18n", Context.MODE_PRIVATE)

    /** Saved choice: "" follows the phone. SharedPreferences, not DataStore: read synchronously before the first frame. */
    fun saved(context: Context): String = store(context).getString("lang", SYSTEM) ?: SYSTEM

    fun save(context: Context, choice: String) {
        store(context).edit().putString("lang", choice).apply()
        apply(choice)
    }

    fun apply(choice: String) {
        lang = if (choice == SYSTEM) (if (Locale.getDefault().language == BANGLA) BANGLA else ENGLISH) else choice
    }

    /** Bangla month/day names with Latin digits, matching how amounts are shown. */
    val locale: Locale get() = if (lang == BANGLA) Locale.forLanguageTag("bn-BD-u-nu-latn") else Locale.getDefault()
}

/** Translated [s]; `{0}`, `{1}`… are replaced by [args]. */
fun tr(s: String, vararg args: Any?): String {
    var out = if (I18n.lang == I18n.BANGLA) Bn[s] ?: s else s
    args.forEachIndexed { i, a -> out = out.replace("{$i}", a.toString()) }
    return out
}
