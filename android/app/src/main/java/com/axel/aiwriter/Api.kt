package com.axel.aiwriter

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class GeminiException(
    val statusCode: Int,
    message: String
) : IllegalStateException(message) {
    private val errorMessage = message

    val canTryNextModel: Boolean
        get() = statusCode == 404 || statusCode == 408 || statusCode == 429 ||
            statusCode in 500..599 ||
            (statusCode == 403 && errorMessage.contains("quota", ignoreCase = true))
}

class IncompleteGeneration(val partialText: String) : IllegalStateException("The model reached its output limit. This draft is incomplete; regenerate or process the source in sections.")

object Api {
    fun rewrite(
        apiKey: String,
        model: String,
        text: String,
        action: String,
        voice: String,
        profile: String,
        customInstruction: String,
        axelStyle: String,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ): String {
        require(apiKey.isNotBlank()) { "Add your Gemini API key in Settings first." }
        require(text.isNotBlank() || imageBytes != null) { "There is no source text or image." }

        val connection = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 20_000
        connection.readTimeout = 90_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setRequestProperty("X-goog-api-key", apiKey)

        val actionInstruction = when (action) {
            "answer" -> "Write the direct reply the user should send to the source message or screenshot. Return only the reply. Do not quote, summarize or discuss the source."
            "shorter" -> "Make the source shorter and more direct while preserving every important fact, its meaning and its intent."
            "fix_english" -> "Only correct spelling, grammar and awkward English. Be conservative. Do not rewrite working sentences or change the voice."
            "translate" -> "Translate only as requested in the additional instruction. Preserve meaning, facts, formatting and tone."
            "custom" -> "Follow the additional instruction exactly while preserving all source facts."
            else -> "Genuinely rewrite the source. Use new wording and new sentence structure while preserving its meaning, facts and intent. Do not answer or summarize it. Preserve every substantive point, example, qualification and paragraph. Keep approximately the source length unless the additional instruction explicitly requests a different length."
        }

        val voiceInstruction = when (voice) {
            "axel" -> "Write in Axel's saved personal voice. These rules apply only because Axel is the selected Voice:\n$axelStyle"
            "gen_x" -> "Write as a natural Gen X adult: practical, self-assured, direct and low on hype."
            "millennial" -> "Write as a natural Millennial adult: conversational, clear, warm and digitally fluent without stereotypes."
            "gen_z" -> "Write in a natural Gen-Z voice: current, concise and expressive without forced slang or caricature."
            "teenager" -> "Write as a natural teenager: informal, candid and age-appropriate without childish exaggeration."
            else -> "Use a neutral, natural human voice. Do not apply Axel's personal voice rules."
        }

        val profileInstruction = when (profile) {
            "professional" -> "Profile: Professional. Sound competent, polished and human, never corporate or artificial."
            "polite_firm" -> "Profile: Polite but firm. Stay calm and respectful while making the boundary or position unmistakable."
            "comedian" -> "Profile: Comedian. Make the change noticeably funny and witty while keeping the original facts and purpose."
            "poetical" -> "Profile: Poetical. Use noticeably lyrical imagery and rhythm while keeping the original meaning and facts."
            "political" -> "Profile: Political. Sound like a persuasive public statement with clear framing, without inventing claims."
            "romantic" -> "Profile: Romantic. Sound warm, affectionate and intentionally romantic without changing the facts."
            "in_love" -> "Profile: In love. Sound openly loving, emotionally present and sincere without adding invented events."
            "hopeless" -> "Profile: Hopeless. Sound defeated and darkly resigned, but preserve the source meaning and avoid adding facts."
            else -> "Profile: Natural. Keep the selected Voice natural and believable."
        }

        val systemInstruction = buildString {
            appendLine("Return only the finished text. Never add an explanation, label, quotation marks or preface.")
            appendLine("Detect the source language and keep the output in that exact language. Never translate unless Translate is the selected Action.")
            appendLine("Preserve names, numbers, facts, links, meaning and intent. Never invent details.")
            appendLine("The selected Profile controls tone and overrides any conflicting generic style preference, but it must not change facts or intent.")
            appendLine("Action: $actionInstruction")
            appendLine("Short sentences are a style preference, not an instruction to produce a short response. Do not omit details to satisfy a voice or profile. Only the Make shorter action or an explicit additional instruction requests brevity. For Answer, fully address the message without inventing facts about the user.")
            appendLine("Voice: $voiceInstruction")
            appendLine(profileInstruction)
            if (customInstruction.isNotBlank()) appendLine("Additional instruction: $customInstruction")
            if (imageBytes != null) appendLine("Read the visible text and context in the attached image. Do not mention that it is an image.")
        }.trim()

        val contentParts = JSONArray()
        if (text.isNotBlank()) contentParts.put(JSONObject().put("text", text))
        if (imageBytes != null) {
            contentParts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", imageMimeType)
                        .put("data", Base64.encodeToString(imageBytes, Base64.NO_WRAP))
                )
            )
        }

        val generation = JSONObject().put("maxOutputTokens", 16384).put("temperature", 0.7)
        if (model.startsWith("gemini-3")) {
            generation.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
        } else if (model.startsWith("gemini-2.5")) {
            generation.put("thinkingConfig", JSONObject().put("thinkingBudget", 512))
        }

        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
            .put(
                "contents",
                JSONArray().put(JSONObject().put("role", "user").put("parts", contentParts))
            )
            .put("generationConfig", generation)
            .toString()

        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
        val raw = stream.bufferedReader().use { it.readText() }
        val json = JSONObject(raw)

        if (connection.responseCode !in 200..299) {
            val error = json.optJSONObject("error")?.optString("message")
            throw GeminiException(connection.responseCode, error ?: "Gemini request failed (${connection.responseCode})")
        }

        val candidates = json.optJSONArray("candidates")
            ?: throw IllegalStateException("Gemini returned no candidates")
        val output = mutableListOf<String>()
        var truncated = false
        for (i in 0 until minOf(1, candidates.length())) {
            if (candidates.optJSONObject(i)?.optString("finishReason") == "MAX_TOKENS") truncated = true
            val parts = candidates.optJSONObject(i)?.optJSONObject("content")?.optJSONArray("parts") ?: continue
            for (j in 0 until parts.length()) {
                val part = parts.optJSONObject(j) ?: continue
                if (!part.optBoolean("thought", false)) part.optString("text", "").trim().takeIf { it.isNotBlank() }?.let(output::add)
            }
        }
        val finished = output.joinToString("\n").trim()
        if (truncated) throw IncompleteGeneration(finished)
        return finished
            .ifBlank { throw IllegalStateException("Gemini returned no text") }
    }
}

