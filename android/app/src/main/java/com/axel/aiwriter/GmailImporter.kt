package com.axel.aiwriter

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.Base64

object GmailImporter {
    fun fetchSentExcerpts(
        accessToken: String,
        maxEmails: Int = 25,
        query: String = ""
    ): CorpusImporter.ParsedCorpusResult {
        val clamped = maxEmails.coerceIn(5, 50)
        val q = if (query.isNotBlank()) "in:sent ${query.trim()}" else "in:sent -in:chats -has:nouserlabels"
        val listUrl = "https://gmail.googleapis.com/gmail/v1/users/me/messages?labelIds=SENT&maxResults=$clamped&q=${URLEncoder.encode(q, "UTF-8")}"

        val listJson = JSONObject(gmailRequest(listUrl, accessToken))
        val messages = listJson.optJSONArray("messages")
        if (messages == null || messages.length() == 0) {
            return CorpusImporter.ParsedCorpusResult(
                excerpts = emptyList(),
                participants = emptyList(),
                warnings = listOf("No matching Sent emails were found in your Gmail account."),
                sourceSummary = "0 Gmail Sent messages"
            )
        }

        val excerpts = mutableListOf<CorpusImporter.CorpusExcerpt>()
        for (i in 0 until messages.length().coerceAtMost(clamped)) {
            val id = messages.optJSONObject(i)?.optString("id", "")?.trim().orEmpty()
            if (id.isBlank()) continue
            val msgObj = runCatching {
                val url = "https://gmail.googleapis.com/gmail/v1/users/me/messages/${URLEncoder.encode(id, "UTF-8")}?format=full"
                JSONObject(gmailRequest(url, accessToken))
            }.getOrNull() ?: continue

            val payload = msgObj.optJSONObject("payload") ?: continue
            val headers = payload.optJSONArray("headers")
            fun getHeader(name: String): String {
                if (headers == null) return ""
                for (h in 0 until headers.length()) {
                    val obj = headers.optJSONObject(h) ?: continue
                    if (obj.optString("name", "").equals(name, ignoreCase = true)) {
                        return obj.optString("value", "")
                    }
                }
                return ""
            }

            val subject = getHeader("Subject").ifBlank { "Sent Email" }
            val from = getHeader("From").ifBlank { "You (Gmail Sent)" }
            val author = from.replace(Regex("<[^>]+>"), "").replace("\"", "").trim().ifBlank { "You" }

            val rawBody = extractBodyFromPayload(payload)
            val cleaned = CorpusImporter.cleanEmailBody(rawBody)
            val words = CorpusImporter.countWords(cleaned)
            if (words < 8) continue

            val internalMs = msgObj.optString("internalDate", "").toLongOrNull()
            val timestamp = if (internalMs != null && internalMs > 0L) {
                Instant.ofEpochMilli(internalMs).toString().take(10)
            } else null

            excerpts.add(
                CorpusImporter.CorpusExcerpt(
                    id = "gmail_$id",
                    sourceType = "gmail",
                    sourceLabel = "Gmail Sent · ${subject.take(52)}",
                    author = author,
                    channelTag = CorpusImporter.ChannelTag.EMAIL,
                    text = cleaned.take(2000),
                    wordCount = words,
                    selected = true,
                    timestamp = timestamp
                )
            )
        }

        val participants = if (excerpts.isNotEmpty()) {
            listOf(CorpusImporter.ParticipantCount(excerpts.first().author, excerpts.size))
        } else emptyList()

        val warnings = if (excerpts.isEmpty()) {
            listOf("Sent emails were fetched, but none contained enough non-quoted personal prose.")
        } else emptyList()

        return CorpusImporter.ParsedCorpusResult(
            excerpts = excerpts,
            participants = participants,
            warnings = warnings,
            sourceSummary = "${excerpts.size} Gmail Sent email(s) imported"
        )
    }

    private fun extractBodyFromPayload(payload: JSONObject): String {
        fun walk(part: JSONObject, targetMime: String): String? {
            val mime = part.optString("mimeType", "")
            val data = part.optJSONObject("body")?.optString("data", "").orEmpty()
            if (mime.equals(targetMime, ignoreCase = true) && data.isNotBlank()) {
                return decodeBase64UrlUtf8(data)
            }
            val subParts = part.optJSONArray("parts") ?: return null
            for (i in 0 until subParts.length()) {
                val child = subParts.optJSONObject(i) ?: continue
                walk(child, targetMime)?.let { return it }
            }
            return null
        }

        walk(payload, "text/plain")?.takeIf { it.isNotBlank() }?.let { return it }
        walk(payload, "text/html")?.takeIf { it.isNotBlank() }?.let { return CorpusImporter.stripHtmlToText(it) }
        val directData = payload.optJSONObject("body")?.optString("data", "").orEmpty()
        return if (directData.isNotBlank()) decodeBase64UrlUtf8(directData) else ""
    }

    private fun decodeBase64UrlUtf8(data: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(data), Charsets.UTF_8)
    }.getOrDefault("")

    private fun gmailRequest(url: String, accessToken: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        return try {
            val code = conn.responseCode
            if (code == 401) {
                throw DriveAuthException("Your Google session expired. Sign in again to import Sent emails from Gmail.")
            }
            if (code == 403) {
                throw IllegalStateException("Gmail read permission is not active on this session yet. Sign out and reconnect Google to grant read-only Gmail access.")
            }
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code !in 200..299) {
                throw IllegalStateException("Gmail API request failed ($code)")
            }
            body
        } finally {
            conn.disconnect()
        }
    }
}
