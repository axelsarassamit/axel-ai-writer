package com.axel.aiwriter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Locale

data class VoiceTraits(
    val directness: Int = 4,
    val brevity: Int = 4,
    val warmth: Int = 3,
    val formality: Int = 2
) {
    fun clamped(): VoiceTraits = VoiceTraits(
        directness = directness.coerceIn(1, 5),
        brevity = brevity.coerceIn(1, 5),
        warmth = warmth.coerceIn(1, 5),
        formality = formality.coerceIn(1, 5)
    )

    fun toJson(): JSONObject = JSONObject()
        .put("directness", directness.coerceIn(1, 5))
        .put("brevity", brevity.coerceIn(1, 5))
        .put("warmth", warmth.coerceIn(1, 5))
        .put("formality", formality.coerceIn(1, 5))

    fun summaryLine(): String =
        "Directness ${directness.coerceIn(1, 5)}/5 · Brevity ${brevity.coerceIn(1, 5)}/5 · Warmth ${warmth.coerceIn(1, 5)}/5 · Formality ${formality.coerceIn(1, 5)}/5"

    companion object {
        fun fromJson(json: JSONObject?): VoiceTraits {
            if (json == null) return VoiceTraits()
            return VoiceTraits(
                directness = json.optInt("directness", 4),
                brevity = json.optInt("brevity", 4),
                warmth = json.optInt("warmth", 3),
                formality = json.optInt("formality", 2)
            ).clamped()
        }
    }
}

data class VoicePack(
    val id: String,
    val name: String,
    val roleTag: String = "",
    val version: Int = 1,
    val updatedAt: String = "",
    val summary: String = "",
    val traits: VoiceTraits = VoiceTraits(),
    val dos: List<String> = emptyList(),
    val donts: List<String> = emptyList(),
    val bannedTerms: List<String> = emptyList(),
    val rulesMarkdown: String,
    val fewShotSamples: List<String> = emptyList()
) {
    fun toJson(): JSONObject {
        val t = traits.clamped()
        return JSONObject()
            .put("schema", SCHEMA_V1)
            .put("id", id)
            .put("name", name)
            .put("roleTag", roleTag)
            .put("version", version)
            .put("updatedAt", updatedAt.ifBlank { Instant.now().toString() })
            .put("summary", summary)
            .put("traits", t.toJson())
            .put("dos", JSONArray(dos))
            .put("donts", JSONArray(donts))
            .put("bannedTerms", JSONArray(bannedTerms))
            .put("rulesMarkdown", rulesMarkdown)
            .put("fewShotSamples", JSONArray(fewShotSamples))
    }

    fun toJsonString(indent: Int = 2): String = toJson().toString(indent)

    fun toRulesMarkdown(): String = buildString {
        appendLine("# $name Voice Rules")
        if (roleTag.isNotBlank()) appendLine("\n**Context:** $roleTag")
        if (summary.isNotBlank()) appendLine("\n$summary")
        appendLine("\n## Trait Profile\n")
        appendLine("- ${traits.clamped().summaryLine()}")
        if (dos.isNotEmpty()) {
            appendLine("\n## Do\n")
            dos.forEach { appendLine("- $it") }
        }
        if (donts.isNotEmpty()) {
            appendLine("\n## Don't\n")
            donts.forEach { appendLine("- $it") }
        }
        if (bannedTerms.isNotEmpty()) {
            appendLine("\n## Banned Terms & Punctuation\n")
            appendLine(bannedTerms.joinToString(", "))
        }
        if (rulesMarkdown.isNotBlank()) {
            appendLine("\n## Detailed Voice Rules\n")
            appendLine(rulesMarkdown.trim())
        }
        if (fewShotSamples.isNotEmpty()) {
            appendLine("\n## Reference Writing Samples (Style Only)\n")
            fewShotSamples.take(5).forEachIndexed { idx, sample ->
                appendLine("### Sample ${idx + 1}\n")
                appendLine(sample.trim())
                appendLine()
            }
        }
    }.trim()

    fun toPluginSkillMarkdown(): String {
        val slug = slugify(name)
        val descSummary = summary.ifBlank { roleTag.ifBlank { "personal writing style" } }
            .replace("\"", "'")
            .replace("\n", " ")
            .take(180)
        return buildString {
            appendLine("---")
            appendLine("name: voice-$slug")
            appendLine("description: Write, rewrite, and reply in $name's personal writing voice ($descSummary).")
            appendLine("---")
            appendLine()
            appendLine("# $name Writing Voice Plugin Skill")
            appendLine()
            appendLine("Apply these rules whenever drafting, rewriting, or replying in **$name**'s voice.")
            appendLine()
            appendLine(toRulesMarkdown())
            appendLine()
            appendLine("## Strict Guardrails")
            appendLine("- Never copy facts, entities, or numbers from the reference samples; match only cadence, phrasing, and structure.")
            appendLine("- Preserve the user's source facts, language, and intent.")
        }.trim()
    }

    fun toSystemInstruction(): String = buildString {
        appendLine("Write in $name's personal voice${if (roleTag.isNotBlank()) " ($roleTag)" else ""}.")
        if (summary.isNotBlank()) appendLine("Voice summary: $summary")
        appendLine("Tone dials: ${traits.clamped().summaryLine()}.")
        if (dos.isNotEmpty()) appendLine("Do: ${dos.joinToString("; ")}.")
        if (donts.isNotEmpty()) appendLine("Don't: ${donts.joinToString("; ")}.")
        if (bannedTerms.isNotEmpty()) {
            appendLine("Never use these banned terms or punctuation: ${bannedTerms.joinToString(", ")}.")
        }
        if (rulesMarkdown.isNotBlank()) {
            appendLine("Detailed rules:")
            appendLine(rulesMarkdown.trim())
        }
        if (fewShotSamples.isNotEmpty()) {
            appendLine("Style-only writing samples (imitate rhythm, vocabulary, and structure ONLY; never copy facts from these samples):")
            fewShotSamples.take(4).forEachIndexed { idx, sample ->
                appendLine("[Sample ${idx + 1}] ${sample.trim().take(600)}")
            }
        }
    }.trim()

    companion object {
        const val SCHEMA_V1 = "axel.voice-pack.v1"

        fun slugify(input: String): String {
            val cleaned = input.lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
            return cleaned.ifBlank { "custom-voice" }
        }

        fun newVoiceId(name: String): String =
            "voice_${slugify(name)}_${System.currentTimeMillis() % 100000}"

        fun stripCodeFence(raw: String): String {
            val trimmed = raw.trim().removePrefix("\uFEFF")
            if (!trimmed.startsWith("```")) return trimmed
            val firstNewline = trimmed.indexOf('\n')
            val withoutOpening = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
            val closingIdx = withoutOpening.lastIndexOf("```")
            return (if (closingIdx >= 0) withoutOpening.substring(0, closingIdx) else withoutOpening).trim()
        }

        fun fromJson(json: JSONObject): VoicePack {
            val name = json.optString("name", "").trim()
            val rules = json.optString("rulesMarkdown", json.optString("rules_markdown", "")).trim()
            require(name.isNotBlank() || rules.isNotBlank()) {
                "Voice pack must define a name or rulesMarkdown."
            }
            val resolvedName = name.ifBlank { "Imported Voice" }
            val resolvedId = json.optString("id", "").trim().ifBlank { newVoiceId(resolvedName) }
            return VoicePack(
                id = resolvedId,
                name = resolvedName,
                roleTag = json.optString("roleTag", json.optString("role_tag", "")).trim(),
                version = json.optInt("version", 1).coerceAtLeast(1),
                updatedAt = json.optString("updatedAt", "").trim(),
                summary = json.optString("summary", "").trim(),
                traits = VoiceTraits.fromJson(json.optJSONObject("traits")),
                dos = jsonArrayToList(json.optJSONArray("dos")),
                donts = jsonArrayToList(json.optJSONArray("donts")),
                bannedTerms = jsonArrayToList(json.optJSONArray("bannedTerms") ?: json.optJSONArray("banned_terms")),
                rulesMarkdown = rules,
                fewShotSamples = jsonArrayToList(json.optJSONArray("fewShotSamples") ?: json.optJSONArray("few_shot_samples"))
            )
        }

        fun parseImport(raw: String, fallbackName: String = "Imported Voice"): VoicePack {
            val stripped = stripCodeFence(raw)
            require(stripped.isNotBlank()) { "Nothing to import." }

            if (stripped.startsWith("{")) {
                val parsed = runCatching { fromJson(JSONObject(stripped)) }.getOrNull()
                if (parsed != null) return parsed
            }

            val heading = stripped.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith("# ") }
                ?.removePrefix("# ")
                ?.removeSuffix("Voice Rules")
                ?.trim()
                ?.ifBlank { fallbackName }
                ?: fallbackName

            return VoicePack(
                id = newVoiceId(heading),
                name = heading,
                updatedAt = Instant.now().toString(),
                rulesMarkdown = stripped
            )
        }

        fun parseTrainingResponse(
            rawModelOutput: String,
            id: String,
            name: String,
            roleTag: String,
            traits: VoiceTraits,
            bannedTerms: List<String>,
            samples: List<String>,
            version: Int = 1
        ): VoicePack {
            val cleaned = stripCodeFence(rawModelOutput)
            val startIdx = cleaned.indexOf('{')
            val endIdx = cleaned.lastIndexOf('}')
            val jsonCandidate = if (startIdx >= 0 && endIdx > startIdx) {
                cleaned.substring(startIdx, endIdx + 1)
            } else {
                cleaned
            }

            val parsedObj = runCatching { JSONObject(jsonCandidate) }.getOrNull()
            if (parsedObj != null) {
                val modelBanned = jsonArrayToList(
                    parsedObj.optJSONArray("bannedTerms") ?: parsedObj.optJSONArray("banned_terms")
                )
                val mergedBanned = (bannedTerms + modelBanned)
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase(Locale.US) }

                val rules = parsedObj.optString("rulesMarkdown", parsedObj.optString("rules_markdown", "")).trim()
                val dos = jsonArrayToList(parsedObj.optJSONArray("dos"))
                val donts = jsonArrayToList(parsedObj.optJSONArray("donts"))
                val summary = parsedObj.optString("summary", "").trim()

                val resolvedRules = rules.ifBlank {
                    buildString {
                        if (summary.isNotBlank()) appendLine(summary)
                        if (dos.isNotEmpty()) {
                            appendLine("\nDo:")
                            dos.forEach { appendLine("- $it") }
                        }
                        if (donts.isNotEmpty()) {
                            appendLine("\nDon't:")
                            donts.forEach { appendLine("- $it") }
                        }
                    }.trim()
                }

                return VoicePack(
                    id = id,
                    name = name.trim(),
                    roleTag = roleTag.trim(),
                    version = version,
                    updatedAt = Instant.now().toString(),
                    summary = summary,
                    traits = traits.clamped(),
                    dos = dos,
                    donts = donts,
                    bannedTerms = mergedBanned,
                    rulesMarkdown = resolvedRules,
                    fewShotSamples = samples.map { it.trim() }.filter { it.isNotBlank() }.take(5)
                )
            }

            return VoicePack(
                id = id,
                name = name.trim(),
                roleTag = roleTag.trim(),
                version = version,
                updatedAt = Instant.now().toString(),
                traits = traits.clamped(),
                bannedTerms = bannedTerms,
                rulesMarkdown = cleaned,
                fewShotSamples = samples.map { it.trim() }.filter { it.isNotBlank() }.take(5)
            )
        }

        private fun jsonArrayToList(array: JSONArray?): List<String> {
            if (array == null) return emptyList()
            val items = mutableListOf<String>()
            for (i in 0 until array.length()) {
                val value = array.optString(i, "").trim()
                if (value.isNotBlank()) items.add(value)
            }
            return items
        }
    }
}

object VoiceStore {
    const val AXEL_ID = "axel"
    const val ACTION_TRAIN_VOICE = "com.axel.aiwriter.action.TRAIN_VOICE"
    const val ACTION_PICK_VOICE = "com.axel.aiwriter.action.PICK_VOICE"
    const val EXTRA_VOICE_PACK_JSON = "com.axel.aiwriter.extra.VOICE_PACK_JSON"
    const val EXTRA_VOICE_SYSTEM_PROMPT = "com.axel.aiwriter.extra.VOICE_SYSTEM_PROMPT"
    const val EXTRA_VOICE_RULES_MARKDOWN = "com.axel.aiwriter.extra.VOICE_RULES_MARKDOWN"
    const val EXTRA_VOICE_ID = "com.axel.aiwriter.extra.VOICE_ID"
    const val EXTRA_VOICE_NAME = "com.axel.aiwriter.extra.VOICE_NAME"

    private const val PREFS_FILE = "axel_ai_writer"
    private const val KEY_CUSTOM_VOICES = "custom_voices_v1"
    private const val KEY_LEARNED_SAMPLES = "learned_samples_v1"
    private const val MAX_SAMPLES_PER_VOICE = 8

    fun customVoices(context: Context): List<VoicePack> {
        val raw = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_VOICES, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                runCatching { VoicePack.fromJson(array.getJSONObject(i)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomVoice(context: Context, pack: VoicePack) {
        val existing = customVoices(context).toMutableList()
        val idx = existing.indexOfFirst { it.id == pack.id }
        val updated = pack.copy(updatedAt = Instant.now().toString())
        if (idx >= 0) existing[idx] = updated else existing.add(0, updated)
        persistVoices(context, existing)
    }

    fun deleteCustomVoice(context: Context, id: String) {
        val remaining = customVoices(context).filterNot { it.id == id }
        persistVoices(context, remaining)
    }

    fun findCustomVoice(context: Context, id: String): VoicePack? =
        customVoices(context).firstOrNull { it.id == id }

    fun buildAxelPack(context: Context): VoicePack = VoicePack(
        id = AXEL_ID,
        name = "Axel",
        roleTag = "Master Personal Voice",
        version = 1,
        summary = "Direct, confident, concise human voice built for plain-language clarity without AI or consultant filler.",
        traits = VoiceTraits(directness = 5, brevity = 4, warmth = 3, formality = 2),
        dos = listOf(
            "Use short sentences and one idea at a time",
            "Use plain accurate verbs (built, fixed, ran, led)",
            "State facts directly and stop",
            "Preserve original meaning, firmness, and intent"
        ),
        donts = listOf(
            "Avoid consultant verbs (leveraged, spearheaded, orchestrated)",
            "Never add fake enthusiasm, hedging, or long preambles",
            "Do not invent facts, numbers, or outcomes"
        ),
        bannedTerms = listOf("em dashes (—)", "delve", "leverage", "spearhead", "orchestrate"),
        rulesMarkdown = Prefs.style(context),
        fewShotSamples = learnedSamples(context, AXEL_ID)
    )

    fun learnedSamples(context: Context, voiceId: String): List<String> {
        val raw = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .getString(KEY_LEARNED_SAMPLES, "{}") ?: "{}"
        return runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray(voiceId) ?: return emptyList()
            (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx, "").trim().takeIf { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    fun appendLearnedSample(context: Context, voiceId: String, sampleText: String) {
        val clean = sampleText.trim().take(1200)
        if (clean.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        val obj = runCatching { JSONObject(prefs.getString(KEY_LEARNED_SAMPLES, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        val existing = learnedSamples(context, voiceId).toMutableList()
        if (!existing.contains(clean)) {
            existing.add(0, clean)
        }
        val capped = existing.take(MAX_SAMPLES_PER_VOICE)
        obj.put(voiceId, JSONArray(capped))
        prefs.edit().putString(KEY_LEARNED_SAMPLES, obj.toString()).apply()

        findCustomVoice(context, voiceId)?.let { pack ->
            val mergedSamples = (listOf(clean) + pack.fewShotSamples).distinct().take(5)
            saveCustomVoice(context, pack.copy(fewShotSamples = mergedSamples))
        }
    }

    fun clearLearnedSamples(context: Context, voiceId: String) {
        val prefs = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        val obj = runCatching { JSONObject(prefs.getString(KEY_LEARNED_SAMPLES, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        obj.remove(voiceId)
        prefs.edit().putString(KEY_LEARNED_SAMPLES, obj.toString()).apply()
    }

    fun allLearnedSamples(context: Context): Map<String, List<String>> {
        val raw = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .getString(KEY_LEARNED_SAMPLES, "{}") ?: "{}"
        return runCatching {
            val obj = JSONObject(raw)
            val result = linkedMapOf<String, List<String>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val vid = keys.next()
                val arr = obj.optJSONArray(vid) ?: continue
                val items = (0 until arr.length()).mapNotNull { idx ->
                    arr.optString(idx, "").trim().takeIf { it.isNotBlank() }
                }
                if (items.isNotEmpty()) result[vid] = items
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun replaceAllVoices(context: Context, voices: List<VoicePack>) {
        persistVoices(context, voices)
    }

    fun replaceAllLearnedSamples(context: Context, samples: Map<String, List<String>>) {
        val obj = JSONObject()
        samples.forEach { (voiceId, list) ->
            val clean = list.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(MAX_SAMPLES_PER_VOICE)
            if (clean.isNotEmpty()) {
                obj.put(voiceId, JSONArray(clean))
            }
        }
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LEARNED_SAMPLES, obj.toString())
            .apply()
    }

    private fun persistVoices(context: Context, voices: List<VoicePack>) {
        val array = JSONArray()
        voices.forEach { array.put(it.toJson()) }
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_VOICES, array.toString())
            .apply()
    }
}
