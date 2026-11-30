package com.hos.app.core.ai

import com.hos.app.core.quick.QuickContext
import com.hos.app.core.time.Dates
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Optional, user-keyed Gemini helper for the quick-add box. It never adds anything itself: it rewrites a free-form line
 * (any wording, Bangla too) into the plain command line the on-device parser understands, and the person reviews the
 * preview as usual. Only the typed line plus the names needed to match it (categories, wallets, habits, goals, people
 * with open debts) are sent — never balances, records or notes.
 */
object Gemini {
    const val DEFAULT_MODEL = "gemini-flash-latest"
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/"
    private const val TIMEOUT_MS = 20_000

    class GeminiException(message: String) : Exception(message)

    /** The line rewritten for the quick-add parser. Throws [GeminiException] with a message fit to show. */
    suspend fun format(key: CharArray, model: String, line: String, ctx: QuickContext, today: Long): String {
        val reply = call(key, model, systemPrompt(ctx, today), line.take(500))
        // One line only; strip quotes or code fences a model may add anyway.
        return reply.lines().map { it.trim().trim('`', '"', '\'') }.firstOrNull { it.isNotBlank() && !it.startsWith("```") }
            ?.take(300) ?: throw GeminiException("Gemini sent back nothing to use")
    }

    /** 3–8 concrete subtasks for a bigger task (never saved without the person choosing them). */
    suspend fun subtasks(key: CharArray, model: String, title: String, notes: String): List<String> {
        val system = """
Break the user's task into 3 to 8 small, concrete next steps, in the order they'd be done.
Each step is a short imperative phrase (under 60 characters) in the task's language. One step per line.
No numbering, no bullets, no extra text.
""".trim()
        val reply = call(key, model, system, ("Task: " + title.take(200) + if (notes.isNotBlank()) "\nNotes: " + notes.take(500) else ""))
        return reply.lines().map { it.trim().replace(Regex("^([-*•]|\\d+[.)])\\s*"), "").trim('`', '"') }
            .filter { it.isNotBlank() }.map { it.take(80) }.distinct().take(8)
            .ifEmpty { throw GeminiException("Gemini sent back no steps") }
    }

    /** A short, kind weekly note from a summary of habit and task counts (no money, no notes). */
    suspend fun coach(key: CharArray, model: String, summary: String): String {
        val system = """
You are a warm, practical coach inside a personal habits and tasks app. From the week's summary, write 3 to 5 short sentences:
one thing that went well, one pattern worth noticing, and one specific, small suggestion for next week.
Plain text, no lists, no markdown, no greetings. Be encouraging but honest; never shame.
""".trim()
        return call(key, model, system, summary.take(3000)).trim().take(1200)
    }

    /** Suggested order for today's tasks: indexes into [titles]. Only the titles are sent. */
    suspend fun order(key: CharArray, model: String, titles: List<String>): List<Int> {
        val system = """
Order the user's tasks for today: urgent and important first, quick wins early when they unblock others, heavy work while energy is high.
Reply with the task numbers only, comma separated, best first. No other text.
""".trim()
        val list = titles.take(40).mapIndexed { i, t -> "${i + 1}. ${t.take(120)}" }.joinToString("\n")
        return parseOrder(call(key, model, system, list), titles.size.coerceAtMost(40))
    }

    /** Numbers in the reply (1-based) to distinct 0-based indexes; anything left out keeps its place at the end. */
    internal fun parseOrder(reply: String, count: Int): List<Int> {
        val picked = Regex("\\d+").findAll(reply).map { it.value.toInt() - 1 }.filter { it in 0 until count }.distinct().toList()
        if (picked.isEmpty()) throw GeminiException("Gemini sent back no order")
        return picked + (0 until count).filterNot { it in picked }
    }

    /** A tiny request to check the key and model work. */
    suspend fun test(key: CharArray, model: String) {
        call(key, model, "Reply with the single word OK.", "ping")
    }

    internal fun systemPrompt(ctx: QuickContext, today: Long): String {
        fun list(xs: List<String>) = xs.filter { it.isNotBlank() }.distinct().take(60).joinToString(", ").ifEmpty { "(none)" }
        val habits = ctx.habits.filter { !it.isArchived }.map { h -> if (h.unit.isNotBlank()) "${h.name} (counted in ${h.unit})" else h.name }
        return """
You turn one note from a personal budget, habit and task app into ONE line of the app's command language.
Translate any language (for example Bangla) into English. Write amounts as plain digits (no currency signs; 1.5 lakh = 150000).
Today is ${Dates.date(today)} (${java.time.LocalDate.ofEpochDay(today).dayOfWeek.name.lowercase()}).

Use these forms exactly:
- Expense: spent <amount> <category> <short title> [from <wallet>] [yesterday | N days ago | DD/MM] [at 7pm] [#tag] [for <goal>]
- Income: got <amount> <category> <short title> [from <wallet> (the wallet it went into)] [date]
- Several expenses or incomes: join items with ", " e.g. spent 200 food lunch, 50 transport bus
- Transfer between own wallets: transfer <amount> from <wallet> to <wallet>
- Lent money: lent <amount> to <person> [from <wallet>]
- Borrowed money: borrowed <amount> from <person> [via <wallet>]
- Someone repaid me: <person> paid back <amount>     - I repaid someone: paid <person> <amount>
- Habit done: did <habit name> [yesterday]   - Measured habit: <habit name> <number> <unit>
- Habit skipped: skip <habit name>   - Habit missed: missed <habit name>
- Mood (1 awful .. 5 great): mood <1-5> <short note>
- Anything to do later: task: <title> [today | tomorrow | fri | DD/MM] [6pm] [!1 to !4 priority] [#tag] [every day | every week | every month]

Prefer these names when they fit (use them exactly as written):
Expense and income categories: ${list(ctx.categories.filter { !it.isArchived }.map { it.name })}
Wallets: ${list(ctx.wallets.filter { !it.isArchived }.map { it.name })}
Habits: ${list(habits)}
Life goals: ${list(ctx.goals.filter { !it.isArchived }.map { it.title })}
People with open debts: ${list(ctx.debts.filter { it.settledAt == null }.map { it.person })}

Reply with the single command line only. No explanation, no quotes, no markdown.
""".trim()
    }

    private suspend fun call(key: CharArray, model: String, system: String, user: String): String = withContext(Dispatchers.IO) {
        val m = model.trim().removePrefix("models/").ifBlank { DEFAULT_MODEL }
        val body = buildJsonObject {
            put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", system) }) }) })
            put("contents", buildJsonArray {
                add(buildJsonObject { put("role", "user"); put("parts", buildJsonArray { add(buildJsonObject { put("text", user) }) }) })
            })
            put("generationConfig", buildJsonObject { put("temperature", 0); put("maxOutputTokens", 2048) })
        }.toString()
        val conn = (URL(ENDPOINT + URLEncoder.encode(m, "UTF-8") + ":generateContent").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            // Key in a header, never in the URL (URLs end up in logs).
            setRequestProperty("x-goog-api-key", String(key))
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw GeminiException(errorMessage(code, text, m))
            parseReply(text)
        } catch (e: GeminiException) {
            throw e
        } catch (e: UnknownHostException) {
            throw GeminiException("No internet connection")
        } catch (e: SocketTimeoutException) {
            throw GeminiException("Gemini took too long to answer")
        } catch (e: Exception) {
            throw GeminiException("Couldn't reach Gemini: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseReply(json: String): String {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: throw GeminiException("Unexpected reply from Gemini")
        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
        if (candidate == null) {
            val reason = (root["promptFeedback"] as? JsonObject)?.get("blockReason")?.jsonPrimitive?.content
            throw GeminiException(if (reason != null) "Gemini declined this line ($reason)" else "Gemini sent back nothing to use")
        }
        val parts = (candidate["content"] as? JsonObject)?.get("parts")?.jsonArray.orEmpty()
        // Skip "thought" parts some models include; keep the answer text.
        val text = parts.mapNotNull { p -> p.jsonObject.takeIf { (it["thought"] as? JsonPrimitive)?.content != "true" }?.get("text")?.jsonPrimitive?.content }
            .joinToString("").trim()
        if (text.isEmpty()) throw GeminiException("Gemini sent back nothing to use")
        return text
    }

    private fun errorMessage(code: Int, body: String, model: String): String {
        val detail = runCatching {
            Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
        }.getOrNull()?.take(160)
        return when (code) {
            400 -> if (detail?.contains("API key", true) == true) "That Gemini key isn't valid" else "Gemini couldn't read the request${detail?.let { ": $it" } ?: ""}"
            401, 403 -> "That Gemini key isn't allowed to do this — check it in Google AI Studio"
            404 -> "Model \"$model\" wasn't found — change it in Settings"
            429 -> "Gemini limit reached — try again later"
            in 500..599 -> "Gemini is having trouble right now — try again"
            else -> "Gemini error $code${detail?.let { ": $it" } ?: ""}"
        }
    }
}
