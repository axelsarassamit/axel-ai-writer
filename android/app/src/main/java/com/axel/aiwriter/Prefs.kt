package com.axel.aiwriter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Prefs {
    private const val FILE = "axel_ai_writer"
    private const val KEY_LEGACY_MODEL = "model"
    private const val KEY_TEXT_MODEL = "text_model_v2"
    private const val KEY_SCREENSHOT_MODEL = "image_model_v2"
    private const val KEY_STYLE = "style_v4_full_voice_rules"
    private const val KEY_USAGE_DAY = "usage_day"
    private const val KEY_USAGE_REQUESTS = "usage_requests"
    private const val KEY_USAGE_INPUT = "usage_input_chars"
    private const val KEY_USAGE_OUTPUT = "usage_output_chars"
    private const val KEY_USAGE_PROMPT_TOKENS = "usage_prompt_tokens"
    private const val KEY_USAGE_OUTPUT_TOKENS = "usage_output_tokens"
    private const val KEY_USAGE_THINKING_TOKENS = "usage_thinking_tokens"

    private const val KEY_DISCOVERED_MODELS = "discovered_models_v1"
    private const val KEY_UNAVAILABLE_MODELS = "unavailable_models_v1"
    private const val KEY_LAST_TEXT_MODEL = "last_working_text_model"
    private const val KEY_LAST_IMAGE_MODEL = "last_working_image_model"

    private const val KEY_DEFAULT_VOICE = "default_voice_v1"
    private const val KEY_DEFAULT_PROFILE = "default_profile_v1"
    private const val KEY_REMEMBER_STYLE = "remember_last_style_v1"
    private const val KEY_LAST_VOICE = "last_voice_v1"
    private const val KEY_LAST_PROFILE = "last_profile_v1"
    private const val KEY_AUTO_GENERATE = "auto_generate_v1"
    private const val KEY_LAST_DRIVE_SYNC = "last_drive_synced_at_v1"
    private const val KEY_STUDIO_BRIDGE_URL = "studio_bridge_url_v1"

    const val AUTO_MODEL = "auto"
    const val DEFAULT_STUDIO_BRIDGE_URL =
        "https://ais-pre-pxziengrlfrae45w5s4fte-863259943949.asia-northeast1.run.app"
    internal const val MODEL_404_TTL_MS = 24L * 60L * 60L * 1000L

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

    private val IMAGE_AUTO_ORDER = listOf(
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

    private val CUSTOM_AUTO_ORDER = listOf(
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

    private val TEXT_AUTO_ORDER = listOf(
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

    const val DEFAULT_STYLE =
        "Write like a confident person talking, not like a consultant presenting. Use short sentences. One idea at a time. Use plain language. State facts and stop. Preserve the original meaning, facts, language, personality, firmness and intent. Do not hedge, overexplain, add drama, invent facts or use generic AI wording."

    fun apiKey(context: Context): String = SecureKeyStore.readApiKey(context)

    fun saveApiKey(context: Context, key: String) {
        SecureKeyStore.writeApiKey(context, key)
    }

    fun textModel(context: Context): String {
        val prefs = preferences(context)
        val saved = prefs.getString(KEY_TEXT_MODEL, null)
            ?: prefs.getString(KEY_LEGACY_MODEL, AUTO_MODEL)
            ?: AUTO_MODEL
        return validModel(saved, allTextModelOptions(context))
    }

    fun screenshotModel(context: Context): String = validModel(
        preferences(context).getString(KEY_SCREENSHOT_MODEL, AUTO_MODEL) ?: AUTO_MODEL,
        allImageModelOptions(context)
    )

    fun allTextModelOptions(context: Context): List<ModelOption> =
        mergeOptions(TEXT_MODEL_OPTIONS, discoveredModels(context))

    fun allImageModelOptions(context: Context): List<ModelOption> =
        mergeOptions(IMAGE_MODEL_OPTIONS, discoveredModels(context))

    private fun mergeOptions(base: List<ModelOption>, discovered: Set<String>): List<ModelOption> {
        if (discovered.isEmpty()) return base
        val known = base.map { it.id }.toSet()
        val extras = discovered.filterNot { it in known }
            .sortedDescending()
            .map { ModelOption(it, "$it  •  synced from your key") }
        return base + extras
    }

    fun modelsForRequest(context: Context, action: String, hasImage: Boolean): List<String> {
        val selected = if (hasImage) screenshotModel(context) else textModel(context)
        val lastWorking = lastWorkingModel(context, hasImage)
        return computeModelCandidates(
            selectedModel = selected,
            action = action,
            hasImage = hasImage,
            lastWorkingModel = lastWorking,
            discoveredModels = discoveredModels(context),
            unavailableTimestamps = unavailableTimestamps(context)
        )
    }

    internal fun computeModelCandidates(
        selectedModel: String,
        action: String,
        hasImage: Boolean,
        lastWorkingModel: String? = null,
        discoveredModels: Set<String> = emptySet(),
        unavailableTimestamps: Map<String, Long> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val baseOrder = when {
            hasImage -> IMAGE_AUTO_ORDER
            action == "custom" -> CUSTOM_AUTO_ORDER
            else -> TEXT_AUTO_ORDER
        }
        val extraDiscovered = discoveredModels
            .filterNot { it in baseOrder }
            .sortedDescending()
        val fullCatalog = baseOrder + extraDiscovered

        val activeList = fullCatalog.filter { modelId ->
            val failedAt = unavailableTimestamps[modelId]
            failedAt == null || (nowMs - failedAt) >= MODEL_404_TTL_MS
        }.ifEmpty { baseOrder }

        val ordered = if (discoveredModels.isNotEmpty()) {
            val verified = activeList.filter { it in discoveredModels }
            val unverified = activeList.filterNot { it in discoveredModels }
            (verified + unverified).ifEmpty { activeList }
        } else {
            activeList
        }.toMutableList()

        if (selectedModel != AUTO_MODEL) {
            val failedAt = unavailableTimestamps[selectedModel]
            val cooledDown = failedAt != null && (nowMs - failedAt) < MODEL_404_TTL_MS
            if (selectedModel != "gemini-4-hydrogen" && !cooledDown) {
                return listOf(selectedModel)
            }
            // Hosted alias (gemini-4-hydrogen) or cooled-down model falls back through real Gemini models
            if (!cooledDown) {
                ordered.remove(selectedModel)
                ordered.add(0, selectedModel)
            } else {
                ordered.remove(selectedModel)
            }
            return ordered
        }

        if (!lastWorkingModel.isNullOrBlank() && lastWorkingModel in ordered) {
            ordered.remove(lastWorkingModel)
            ordered.add(0, lastWorkingModel)
        }
        return ordered
    }

    fun markModelUnavailable(context: Context, modelId: String) {
        val now = System.currentTimeMillis()
        val map = unavailableTimestamps(context).toMutableMap()
        map[modelId] = now
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        preferences(context).edit().putString(KEY_UNAVAILABLE_MODELS, obj.toString()).apply()

        val key = if (lastWorkingModel(context, false) == modelId) KEY_LAST_TEXT_MODEL else null
        if (key != null) preferences(context).edit().remove(key).apply()
        if (lastWorkingModel(context, true) == modelId) {
            preferences(context).edit().remove(KEY_LAST_IMAGE_MODEL).apply()
        }
    }

    fun markModelSucceeded(context: Context, modelId: String, hasImage: Boolean) {
        val prefs = preferences(context)
        val map = unavailableTimestamps(context).toMutableMap()
        if (map.remove(modelId) != null) {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            prefs.edit().putString(KEY_UNAVAILABLE_MODELS, obj.toString()).apply()
        }
        val lastKey = if (hasImage) KEY_LAST_IMAGE_MODEL else KEY_LAST_TEXT_MODEL
        prefs.edit().putString(lastKey, modelId).apply()
    }

    fun clearModelRoutingCache(context: Context) {
        preferences(context).edit()
            .remove(KEY_UNAVAILABLE_MODELS)
            .remove(KEY_LAST_TEXT_MODEL)
            .remove(KEY_LAST_IMAGE_MODEL)
            .apply()
    }

    fun discoveredModels(context: Context): Set<String> {
        val raw = preferences(context).getString(KEY_DISCOVERED_MODELS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx, "").trim().takeIf { it.isNotBlank() }
            }.toSet()
        }.getOrDefault(emptySet())
    }

    fun saveDiscoveredModels(context: Context, models: List<String>) {
        val arr = JSONArray()
        models.distinct().forEach { arr.put(it) }
        preferences(context).edit()
            .putString(KEY_DISCOVERED_MODELS, arr.toString())
            .remove(KEY_UNAVAILABLE_MODELS)
            .apply()
    }

    private fun lastWorkingModel(context: Context, hasImage: Boolean): String? =
        preferences(context).getString(if (hasImage) KEY_LAST_IMAGE_MODEL else KEY_LAST_TEXT_MODEL, null)

    private fun unavailableTimestamps(context: Context): Map<String, Long> {
        val raw = preferences(context).getString(KEY_UNAVAILABLE_MODELS, "{}") ?: "{}"
        return runCatching {
            val obj = JSONObject(raw)
            val result = mutableMapOf<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                result[key] = obj.optLong(key, 0L)
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun style(context: Context): String = preferences(context)
        .getString(KEY_STYLE, null) ?: defaultStyle(context)

    fun defaultStyle(context: Context): String = runCatching {
        context.assets.open("VOICE_RULES.md").bufferedReader().use { it.readText() }
    }.getOrDefault(DEFAULT_STYLE)

    fun resetStyle(context: Context): String {
        val defaults = defaultStyle(context)
        preferences(context).edit().putString(KEY_STYLE, defaults).apply()
        return defaults
    }

    fun defaultVoice(context: Context): String =
        preferences(context).getString(KEY_DEFAULT_VOICE, "axel") ?: "axel"

    fun defaultProfile(context: Context): String =
        preferences(context).getString(KEY_DEFAULT_PROFILE, "natural") ?: "natural"

    fun rememberLastStyle(context: Context): Boolean =
        preferences(context).getBoolean(KEY_REMEMBER_STYLE, true)

    fun autoGenerateOnSelection(context: Context): Boolean =
        preferences(context).getBoolean(KEY_AUTO_GENERATE, false)

    fun resolvedInitialVoice(context: Context): String {
        val prefs = preferences(context)
        val candidate = if (rememberLastStyle(context)) {
            prefs.getString(KEY_LAST_VOICE, null) ?: defaultVoice(context)
        } else {
            defaultVoice(context)
        }
        val validBuiltIn = setOf("axel", "standard", "gen_x", "millennial", "gen_z", "teenager")
        return if (candidate in validBuiltIn || VoiceStore.findCustomVoice(context, candidate) != null) {
            candidate
        } else {
            "axel"
        }
    }

    fun resolvedInitialProfile(context: Context): String {
        val prefs = preferences(context)
        val candidate = if (rememberLastStyle(context)) {
            prefs.getString(KEY_LAST_PROFILE, null) ?: defaultProfile(context)
        } else {
            defaultProfile(context)
        }
        val validProfiles = setOf(
            "natural", "professional", "polite_firm", "comedian",
            "poetical", "political", "romantic", "in_love", "hopeless"
        )
        return if (candidate in validProfiles) candidate else "natural"
    }

    fun lastVoice(context: Context): String =
        preferences(context).getString(KEY_LAST_VOICE, null) ?: defaultVoice(context)

    fun lastProfile(context: Context): String =
        preferences(context).getString(KEY_LAST_PROFILE, null) ?: defaultProfile(context)

    fun recordLastStyle(context: Context, voiceId: String, profileId: String) {
        preferences(context).edit()
            .putString(KEY_LAST_VOICE, voiceId)
            .putString(KEY_LAST_PROFILE, profileId)
            .apply()
    }

    fun lastDriveSyncedAt(context: Context): String? =
        preferences(context).getString(KEY_LAST_DRIVE_SYNC, null)?.takeIf { it.isNotBlank() }

    fun saveLastDriveSyncedAt(context: Context, iso: String?) {
        val editor = preferences(context).edit()
        if (iso.isNullOrBlank()) {
            editor.remove(KEY_LAST_DRIVE_SYNC)
        } else {
            editor.putString(KEY_LAST_DRIVE_SYNC, iso)
        }
        editor.apply()
    }

    fun studioBridgeUrl(context: Context): String =
        preferences(context).getString(KEY_STUDIO_BRIDGE_URL, null)
            ?.trim()
            ?.takeIf { it.startsWith("https://") }
            ?: DEFAULT_STUDIO_BRIDGE_URL

    fun saveStudioBridgeUrl(context: Context, url: String) {
        val clean = url.trim().trimEnd('/')
        val editor = preferences(context).edit()
        if (clean.startsWith("https://")) {
            editor.putString(KEY_STUDIO_BRIDGE_URL, clean)
        } else {
            editor.remove(KEY_STUDIO_BRIDGE_URL)
        }
        editor.apply()
    }

    fun saveSyncSettings(
        context: Context,
        textModel: String,
        screenshotModel: String,
        style: String,
        defaultVoice: String,
        defaultProfile: String,
        rememberLastStyle: Boolean,
        lastVoice: String,
        lastProfile: String,
        autoGenerateOnSelection: Boolean
    ) {
        val validText = validModel(textModel, allTextModelOptions(context))
        val validImage = validModel(screenshotModel, allImageModelOptions(context))
        preferences(context).edit()
            .putString(KEY_TEXT_MODEL, validText)
            .putString(KEY_SCREENSHOT_MODEL, validImage)
            .putString(KEY_LEGACY_MODEL, validText)
            .putString(KEY_STYLE, style.trim().ifBlank { defaultStyle(context) })
            .putString(KEY_DEFAULT_VOICE, defaultVoice)
            .putString(KEY_DEFAULT_PROFILE, defaultProfile)
            .putBoolean(KEY_REMEMBER_STYLE, rememberLastStyle)
            .putString(KEY_LAST_VOICE, lastVoice)
            .putString(KEY_LAST_PROFILE, lastProfile)
            .putBoolean(KEY_AUTO_GENERATE, autoGenerateOnSelection)
            .apply()
    }

    fun save(
        context: Context,
        apiKey: String,
        textModel: String,
        screenshotModel: String,
        style: String,
        defaultVoice: String = defaultVoice(context),
        defaultProfile: String = defaultProfile(context),
        rememberLastStyle: Boolean = rememberLastStyle(context),
        autoGenerateOnSelection: Boolean = autoGenerateOnSelection(context)
    ) {
        saveApiKey(context, apiKey)
        val validText = validModel(textModel, allTextModelOptions(context))
        val validImage = validModel(screenshotModel, allImageModelOptions(context))
        preferences(context).edit()
            .putString(KEY_TEXT_MODEL, validText)
            .putString(KEY_SCREENSHOT_MODEL, validImage)
            .putString(KEY_LEGACY_MODEL, validText)
            .putString(KEY_STYLE, style.trim().ifBlank { defaultStyle(context) })
            .putString(KEY_DEFAULT_VOICE, defaultVoice)
            .putString(KEY_DEFAULT_PROFILE, defaultProfile)
            .putBoolean(KEY_REMEMBER_STYLE, rememberLastStyle)
            .putBoolean(KEY_AUTO_GENERATE, autoGenerateOnSelection)
            .apply()
    }

    internal fun isValidModelId(value: String): Boolean {
        val clean = value.trim()
        return clean == AUTO_MODEL || MODEL_ID_REGEX.matches(clean)
    }

    private fun validModel(value: String, options: List<ModelOption>): String {
        val clean = value.trim()
        if (options.any { it.id == clean } || isValidModelId(clean)) {
            return clean
        }
        return AUTO_MODEL
    }

    private val MODEL_ID_REGEX = Regex("^gemini-[a-z0-9.-]+$", RegexOption.IGNORE_CASE)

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
                .putLong(KEY_USAGE_PROMPT_TOKENS, 0)
                .putLong(KEY_USAGE_OUTPUT_TOKENS, 0)
                .putLong(KEY_USAGE_THINKING_TOKENS, 0)
                .apply()
        }
    }

    fun recordUsage(
        context: Context,
        inputChars: Int,
        outputChars: Int,
        tokenUsage: Api.TokenUsage = Api.TokenUsage()
    ) {
        normalizeDay(context)
        val prefs = preferences(context)
        val promptDelta = if (tokenUsage.promptTokens > 0) tokenUsage.promptTokens.toLong() else (inputChars / 4).toLong()
        val outputDelta = if (tokenUsage.outputTokens > 0) tokenUsage.outputTokens.toLong() else (outputChars / 4).toLong()
        val thinkingDelta = tokenUsage.thinkingTokens.toLong().coerceAtLeast(0L)

        prefs.edit()
            .putInt(KEY_USAGE_REQUESTS, prefs.getInt(KEY_USAGE_REQUESTS, 0) + 1)
            .putLong(KEY_USAGE_INPUT, prefs.getLong(KEY_USAGE_INPUT, 0) + inputChars)
            .putLong(KEY_USAGE_OUTPUT, prefs.getLong(KEY_USAGE_OUTPUT, 0) + outputChars)
            .putLong(KEY_USAGE_PROMPT_TOKENS, prefs.getLong(KEY_USAGE_PROMPT_TOKENS, 0) + promptDelta)
            .putLong(KEY_USAGE_OUTPUT_TOKENS, prefs.getLong(KEY_USAGE_OUTPUT_TOKENS, 0) + outputDelta)
            .putLong(KEY_USAGE_THINKING_TOKENS, prefs.getLong(KEY_USAGE_THINKING_TOKENS, 0) + thinkingDelta)
            .apply()
    }

    fun usage(context: Context): Usage {
        normalizeDay(context)
        val prefs = preferences(context)
        return Usage(
            requests = prefs.getInt(KEY_USAGE_REQUESTS, 0),
            promptTokens = prefs.getLong(KEY_USAGE_PROMPT_TOKENS, 0),
            outputTokens = prefs.getLong(KEY_USAGE_OUTPUT_TOKENS, 0),
            thinkingTokens = prefs.getLong(KEY_USAGE_THINKING_TOKENS, 0),
            inputChars = prefs.getLong(KEY_USAGE_INPUT, 0),
            outputChars = prefs.getLong(KEY_USAGE_OUTPUT, 0)
        )
    }

    data class Usage(
        val requests: Int,
        val promptTokens: Long,
        val outputTokens: Long,
        val thinkingTokens: Long,
        val inputChars: Long,
        val outputChars: Long
    ) {
        val totalTokens: Long
            get() {
                val realSum = promptTokens + outputTokens + thinkingTokens
                return if (realSum > 0) realSum else ((inputChars + outputChars) / 4).coerceAtLeast(0L)
            }
    }
}
