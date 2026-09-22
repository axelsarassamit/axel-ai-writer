package com.axel.aiwriter

import org.json.JSONObject
import org.json.JSONArray
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL

object Api {
    fun rewrite(
        apiKey: String,
        model: String,
        text: String,
        action: String,
        customInstruction: String,
        styleProfile: String,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ): String {
        require(apiKey.isNotBlank()) { "Add your Gemini API key in Settings first." }

        val connection = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 20_000
        connection.readTimeout = 90_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setRequestProperty("X-goog-api-key", apiKey)

        val actionInstruction = when (action) {
            "answer" -> "Treat the selected text as an incoming message, comment or question. Write the direct answer Axel should send. Do not explain the task, quote the selected text or describe the answer. Return only the reply. Keep Axel's natural tone, be polite when appropriate, and remain firm when needed."
            "shorter" -> "Make the text shorter and more direct while preserving its meaning."
            "professional" -> "Rewrite it professionally without sounding corporate or artificial."
            "polite_firm" -> "Make it polite, calm, clear and firm."
            "fix_english" -> "Fix grammar, spelling and awkward English while preserving the user's wording and personality."
            "translate" -> "Translate the text according to the additional instruction."
            "custom" -> "Follow the additional instruction exactly."
            else -> "Rewrite the text in the user's natural voice while preserving meaning, personality and firmness."
        }
        val instructions = listOf(
            styleProfile,
            "Requested action: $actionInstruction",
            if (customInstruction.isNotBlank()) "Additional instruction: $customInstruction" else ""
        ).filter { it.isNotBlank() }.joinToString("\n\n")
        val contentParts = JSONArray().put(JSONObject().put("text", text))
        if (imageBytes != null) {
            contentParts.put(JSONObject().put("inlineData", JSONObject()
                .put("mimeType", imageMimeType)
                .put("data", Base64.encodeToString(imageBytes, Base64.NO_WRAP))))
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", instructions))))
            .put("contents", org.json.JSONArray().put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", contentParts)
            ))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 1200))
            .toString()

        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
        val raw = stream.bufferedReader().use { it.readText() }
        val json = JSONObject(raw)

        if (connection.responseCode !in 200..299) {
            val error = json.optJSONObject("error")?.optString("message")
            throw IllegalStateException(error ?: "Gemini request failed (${connection.responseCode})")
        }
        val candidates = json.optJSONArray("candidates") ?: throw IllegalStateException("Gemini returned no candidates")
        val parts = mutableListOf<String>()
        for (i in 0 until candidates.length()) {
            val content = candidates.optJSONObject(i)?.optJSONObject("content") ?: continue
            val contentParts = content.optJSONArray("parts") ?: continue
            for (j in 0 until contentParts.length()) {
                val value = contentParts.optJSONObject(j)?.optString("text", "")?.trim().orEmpty()
                if (value.isNotBlank()) parts += value
            }
        }
        return parts.joinToString("\n").trim().ifBlank { throw IllegalStateException("Gemini returned no text") }
    }
}
