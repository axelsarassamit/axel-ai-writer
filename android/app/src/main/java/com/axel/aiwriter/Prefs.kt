package com.axel.aiwriter

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Prefs {
    private const val FILE = "axel_ai_writer"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_LEGACY_MODEL = "model"
    private const val KEY_TEXT_MODEL = "text_model_v2"
    private const val KEY_SCREENSHOT_MODEL = "image_model_v2"
    private const val KEY_STYLE = "style_v4_full_voice_rules"
    private const val KEY_USAGE_DAY = "usage_day"
    private const val KEY_USAGE_REQUESTS = "usage_requests"
    private const val KEY_USAGE_INPUT = "usage_input_chars"
    private const val KEY_USAGE_OUTPUT = "usage_output_chars"

    const val AUTO_MODEL = "auto"
    private const val DEFAULT_TEXT_MODEL = "gemini-3.5-flash-lite"
    private const val DEFAULT_SCREENSHOT_MODEL = "gemini-3.1-flash-lite"
    private const val CUSTOM_TEXT_MODEL = "gemini-3.5-flash"

    data class ModelOption(val id: String, val label: String)

    val TEXT_MODEL_OPTIONS = listOf(
        ModelOption(AUTO_MODEL, "Automatic  •  best available text model"),
        ModelOption("gemini-3.8-flash", "Gemini 3.8 Flash  •  latest text and vision"),
        ModelOption("gemini-3.7-flash", "Gemini 3.7 Flash  •  advanced text and vision"),
        ModelOption("gemini-3.6-flash", "Gemini 3.6 Flash  •  multimodal"),
        ModelOption("gemini-3.5-flash", "Gemini 3.5 Flash  •  stronger writing"),
        ModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite  •  fast text"),
        ModelOption("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite  •  efficient"),
        ModelOption("gemini-3.1-pro-preview", "Gemini 3.1 Pro Preview  •  deepest reasoning"),
        ModelOption("gemini-3-flash-preview", "Gemini 3 Flash Preview  •  multimodal"),
        ModelOption("gemini-2.5-flash", "Gemini 2.5 Flash  •  balanced"),
        ModelOption("gemini-2.5-flash-lite", "Gemini 2.5 Flash-Lite  •  lowest cost"),
        ModelOption("gemini-2.5-pro", "Gemini 2.5 Pro  •  complex writing")
    )
    val IMAGE_MODEL_OPTIONS = listOf(
        ModelOption(AUTO_MODEL, "Automatic  •  best available screenshot model"),
        ModelOption("gemini-3.8-flash", "Gemini 3.8 Flash  •  latest vision"),
        ModelOption("gemini-3.7-flash", "Gemini 3.7 Flash  •  advanced vision"),
        ModelOption("gemini-3.6-flash", "Gemini 3.6 Flash  •  multimodal"),
        ModelOption("gemini-3.5-flash", "Gemini 3.5 Flash  •  stronger vision"),
        ModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite  •  efficient"),
        ModelOption("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite  •  efficient vision"),
        ModelOption("gemini-3.1-pro-preview", "Gemini 3.1 Pro Preview  •  complex screenshots"),
        ModelOption("gemini-3-flash-preview", "Gemini 3 Flash Preview  •  multimodal"),
        ModelOption("gemini-2.5-flash", "Gemini 2.5 Flash  •  balanced vision"),
        ModelOption("gemini-2.5-flash-lite", "Gemini 2.5 Flash-Lite  •  low cost vision"),
        ModelOption("gemini-2.5-pro", "Gemini 2.5 Pro  •  complex screenshots")
    )

    const val DEFAULT_STYLE = "Write like a confident person talking, not like a consultant presenting. Use short sentences. One idea at a time. Use plain language. State facts and stop. Preserve the original meaning, facts, language, personality, firmness and intent. Do not hedge, overexplain, add drama, invent facts or use generic AI wording."

    fun apiKey(context: Context): String = preferences(context)
        .getString(KEY_API_KEY, "")!!.trim()

    fun textModel(context: Context): String {
        val prefs = preferences(context)
        val saved = prefs.getString(KEY_TEXT_MODEL, null)
            ?: prefs.getString(KEY_LEGACY_MODEL, AUTO_MODEL)
            ?: AUTO_MODEL
        return validModel(saved, TEXT_MODEL_OPTIONS)
    }

    fun screenshotModel(context: Context): String = validModel(
        preferences(context).getString(KEY_SCREENSHOT_MODEL, AUTO_MODEL) ?: AUTO_MODEL,
        IMAGE_MODEL_OPTIONS
    )

    fun modelsForRequest(context: Context, action: String, hasImage: Boolean): List<String> {
        val selected = if (hasImage) screenshotModel(context) else textModel(context)
        if (selected != AUTO_MODEL) return listOf(selected)

        return if (hasImage) {
            listOf(
                "gemini-3.8-flash",
                "gemini-3.7-flash",
                "gemini-3.6-flash",
                "gemini-3.5-flash",
                "gemini-3.5-flash-lite",
                "gemini-3.1-flash-lite",
                "gemini-3.1-pro-preview",
                "gemini-3-flash-preview",
                "gemini-2.5-flash",
                "gemini-2.5-flash-lite",
                "gemini-2.5-pro"
            )
        } else if (action == "custom") {
            listOf(
                "gemini-3.8-flash",
                "gemini-3.7-flash",
                "gemini-3.6-flash",
                "gemini-3.1-pro-preview",
                "gemini-3.5-flash",
                "gemini-3-flash-preview",
                "gemini-3.5-flash-lite",
                "gemini-3.1-flash-lite",
                "gemini-2.5-pro",
                "gemini-2.5-flash",
                "gemini-2.5-flash-lite"
            )
        } else {
            listOf(
                "gemini-3.8-flash",
                "gemini-3.7-flash",
                "gemini-3.6-flash",
                "gemini-3.5-flash",
                "gemini-3.1-pro-preview",
                "gemini-3-flash-preview",
                "gemini-3.5-flash-lite",
                "gemini-3.1-flash-lite",
                "gemini-2.5-pro",
                "gemini-2.5-flash",
                "gemini-2.5-flash-lite"
            )
        }
    }

    fun resolveModel(context: Context, action: String, hasImage: Boolean): String =
        modelsForRequest(context, action, hasImage).first()

    fun style(context: Context): String = preferences(context)
        .getString(KEY_STYLE, null) ?: defaultStyle(context)

    private fun defaultStyle(context: Context): String = runCatching {
        context.assets.open("VOICE_RULES.md").bufferedReader().use { it.readText() }
    }.getOrDefault(DEFAULT_STYLE)

    fun save(
        context: Context,
        apiKey: String,
        textModel: String,
        screenshotModel: String,
        style: String
    ) {
        preferences(context).edit()
            .putString(KEY_API_KEY, apiKey.trim())
            .putString(KEY_TEXT_MODEL, validModel(textModel, TEXT_MODEL_OPTIONS))
            .putString(KEY_SCREENSHOT_MODEL, validModel(screenshotModel, IMAGE_MODEL_OPTIONS))
            .putString(KEY_LEGACY_MODEL, validModel(textModel, TEXT_MODEL_OPTIONS))
            .putString(KEY_STYLE, style.trim().ifBlank { defaultStyle(context) })
            .apply()
    }

    private fun validModel(value: String, options: List<ModelOption>): String =
        options.firstOrNull { it.id == value.trim() }?.id ?: AUTO_MODEL

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    private fun preferences(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun normalizeDay(context: Context) {
        val prefs = preferences(context)
        if (prefs.getString(KEY_USAGE_DAY, "") != today()) {
            prefs.edit()
                .putString(KEY_USAGE_DAY, today())
                .putInt(KEY_USAGE_REQUESTS, 0)
                .putLong(KEY_USAGE_INPUT, 0)
                .putLong(KEY_USAGE_OUTPUT, 0)
                .apply()
        }
    }

    fun recordUsage(context: Context, inputChars: Int, outputChars: Int) {
        normalizeDay(context)
        val prefs = preferences(context)
        prefs.edit()
            .putInt(KEY_USAGE_REQUESTS, prefs.getInt(KEY_USAGE_REQUESTS, 0) + 1)
            .putLong(KEY_USAGE_INPUT, prefs.getLong(KEY_USAGE_INPUT, 0) + inputChars)
            .putLong(KEY_USAGE_OUTPUT, prefs.getLong(KEY_USAGE_OUTPUT, 0) + outputChars)
            .apply()
    }

    fun usage(context: Context): Usage {
        normalizeDay(context)
        val prefs = preferences(context)
        return Usage(
            requests = prefs.getInt(KEY_USAGE_REQUESTS, 0),
            inputChars = prefs.getLong(KEY_USAGE_INPUT, 0),
            outputChars = prefs.getLong(KEY_USAGE_OUTPUT, 0)
        )
    }

    data class Usage(val requests: Int, val inputChars: Long, val outputChars: Long)
}
