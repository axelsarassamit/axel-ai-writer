package com.axel.aiwriter

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Prefs {
    private const val FILE = "axel_ai_writer"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_MODEL = "model"
    private const val KEY_STYLE = "style_v4_full_voice_rules"
    private const val KEY_USAGE_DAY = "usage_day"
    private const val KEY_USAGE_REQUESTS = "usage_requests"
    private const val KEY_USAGE_INPUT = "usage_input_chars"
    private const val KEY_USAGE_OUTPUT = "usage_output_chars"

    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    const val AUTO_MODEL = "auto"
    data class ModelOption(val id: String, val label: String)
    val MODEL_OPTIONS = listOf(
        ModelOption(AUTO_MODEL, "Automatic  •  optimize each request"),
        ModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite  •  lowest cost"),
        ModelOption("gemini-2.5-flash", "Gemini 2.5 Flash  •  balanced"),
        ModelOption("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite  •  newer"),
        ModelOption("gemini-3.8-flash", "Gemini 3.8 Flash  •  strongest"),
        ModelOption("gemini-2.5-pro", "Gemini 2.5 Pro  •  complex writing")
    )
    const val DEFAULT_STYLE = "Write like a confident person talking, not like a consultant presenting. Use short sentences. One idea per bullet. Plain language. State facts and stop. Never dress up a simple fact or add drama. Use deliberate fragments for impact. Use direct cause and effect: state the problem, then say what I did. Use before and after framing. Use numbers instead of vague scale. Take direct ownership. Do not hedge. Be honest, practical and evidence-based. Use my natural personality. Avoid generic AI wording, corporate fluff, fake enthusiasm, unnecessary headings, overexplaining, buzzwords and consultant language. Use the plainest accurate verbs: built, ran, set up, wrote, led, cut, rolled out. Never use architected, leveraged, spearheaded, utilised, delivered or ensured when a plainer verb works. Keep CV bullets under 25 to 30 words. Do not use em dashes in CVs, summaries or cover letters. Preserve meaning, firmness and nuance."

    fun apiKey(context: Context): String = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getString(KEY_API_KEY, "")!!.trim()

    fun model(context: Context): String {
        val saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_MODEL, DEFAULT_MODEL)!!.trim()
        return MODEL_OPTIONS.firstOrNull { it.id == saved }?.id ?: AUTO_MODEL
    }

    fun resolveModel(context: Context, action: String, hasImage: Boolean): String {
        val selected = model(context)
        if (selected != AUTO_MODEL) return selected
        return if (action == "custom" && !hasImage) "gemini-3.8-flash" else DEFAULT_MODEL
    }

    fun style(context: Context): String = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getString(KEY_STYLE, null) ?: defaultStyle(context)

    private fun defaultStyle(context: Context): String = runCatching {
        context.assets.open("VOICE_RULES.md").bufferedReader().use { it.readText() }
    }.getOrDefault(DEFAULT_STYLE)

    fun save(context: Context, apiKey: String, model: String, style: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_API_KEY, apiKey.trim())
            .putString(KEY_MODEL, model.trim().ifBlank { DEFAULT_MODEL })
            .putString(KEY_STYLE, style.trim())
            .apply()
    }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun usagePrefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun normalizeDay(context: Context) {
        val prefs = usagePrefs(context)
        if (prefs.getString(KEY_USAGE_DAY, "") != today()) {
            prefs.edit().putString(KEY_USAGE_DAY, today()).putInt(KEY_USAGE_REQUESTS, 0)
                .putLong(KEY_USAGE_INPUT, 0).putLong(KEY_USAGE_OUTPUT, 0).apply()
        }
    }

    fun recordUsage(context: Context, inputChars: Int, outputChars: Int) {
        normalizeDay(context)
        val prefs = usagePrefs(context)
        prefs.edit()
            .putInt(KEY_USAGE_REQUESTS, prefs.getInt(KEY_USAGE_REQUESTS, 0) + 1)
            .putLong(KEY_USAGE_INPUT, prefs.getLong(KEY_USAGE_INPUT, 0) + inputChars)
            .putLong(KEY_USAGE_OUTPUT, prefs.getLong(KEY_USAGE_OUTPUT, 0) + outputChars)
            .apply()
    }

    fun usage(context: Context): Usage {
        normalizeDay(context)
        val prefs = usagePrefs(context)
        return Usage(
            requests = prefs.getInt(KEY_USAGE_REQUESTS, 0),
            inputChars = prefs.getLong(KEY_USAGE_INPUT, 0),
            outputChars = prefs.getLong(KEY_USAGE_OUTPUT, 0)
        )
    }

    data class Usage(val requests: Int, val inputChars: Long, val outputChars: Long)
}
