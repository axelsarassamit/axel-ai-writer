package com.axel.aiwriter

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

object CorpusImporter {
    enum class ChannelTag(val wire: String, val label: String) {
        CHAT("chat", "Chat"),
        EMAIL("email", "Email"),
        DOCUMENT("document", "Document"),
        WORK("work", "Work"),
        CASUAL("casual", "Casual");

        companion object {
            fun fromWire(value: String): ChannelTag =
                entries.firstOrNull { it.wire.equals(value.trim(), ignoreCase = true) } ?: DOCUMENT
        }
    }

    data class CorpusExcerpt(
        val id: String,
        val sourceType: String, // "whatsapp", "messenger", "email", "gmail", "document", "chat-paste", "screenshot"
        val sourceLabel: String,
        val author: String,
        val channelTag: ChannelTag,
        val text: String,
        val wordCount: Int,
        var selected: Boolean = true,
        val timestamp: String? = null
    )

    data class ParticipantCount(
        val name: String,
        val count: Int
    )

    data class ParsedCorpusResult(
        val excerpts: List<CorpusExcerpt>,
        val participants: List<ParticipantCount>,
        val warnings: List<String>,
        val sourceSummary: String
    )

    data class BalancedCorpusSelection(
        val samples: List<String>,
        val channelSummary: String
    )

    private const val MAX_FILE_BYTES = 25 * 1024 * 1024
    private const val MAX_ZIP_ENTRY_BYTES = 6 * 1024 * 1024
    private val idCounter = AtomicLong(0L)

    private fun nextExcerptId(prefix: String): String =
        "${prefix}_${System.currentTimeMillis()}_${idCounter.incrementAndGet()}"

    fun countWords(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

    private val EMAIL_REGEX = Regex("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b")
    private val HTTP_REGEX = Regex("https?://[^\\s<>()]+", RegexOption.IGNORE_CASE)
    private val WWW_REGEX = Regex("\\bwww\\.[^\\s<>()]+", RegexOption.IGNORE_CASE)
    private val PHONE_REGEX = Regex("(?:\\+?\\d{1,3}[\\s.-]?)?(?:\\(?\\d{2,4}\\)?[\\s.-]?){2,4}\\d{3,4}")
    private val LONG_ID_REGEX = Regex("\\b\\d{10,19}\\b")

    fun scrubPii(text: String): String {
        var out = EMAIL_REGEX.replace(text, "[email]")
        out = HTTP_REGEX.replace(out, "[link]")
        out = WWW_REGEX.replace(out, "[link]")
        out = LONG_ID_REGEX.replace(out, "[id]")
        out = PHONE_REGEX.replace(out) { m ->
            if (m.value.count { it.isDigit() } >= 7) "[phone]" else m.value
        }
        return out
    }

    /**
     * Repairs Meta Messenger JSON strings where UTF-8 bytes were encoded as Latin-1 (\u00c3\u00a4 -> ä).
     */
    fun fixMetaMojibake(input: String): String {
        if (input.isEmpty()) return ""
        val bytes = ByteArray(input.length)
        var hasHighLatin1 = false
        for (i in input.indices) {
            val code = input[i].code
            if (code > 255) return input
            if (code >= 128) hasHighLatin1 = true
            bytes[i] = code.toByte()
        }
        if (!hasHighLatin1) return input
        val decoded = String(bytes, Charsets.UTF_8)
        return if ('\uFFFD' in decoded) input else decoded
    }

    private val ON_WROTE_RX = Regex("^On .+ wrote:$", RegexOption.IGNORE_CASE)
    private val ORIG_MSG_RX = Regex("^-{3,}\\s*Original Message\\s*-{3,}$", RegexOption.IGNORE_CASE)
    private val FWD_MSG_RX = Regex("^-{3,}\\s*Forwarded message\\s*-{3,}$", RegexOption.IGNORE_CASE)
    private val BEGIN_FWD_RX = Regex("^Begin forwarded message:?$", RegexOption.IGNORE_CASE)
    private val FROM_HEADER_RX = Regex("^From:\\s.+$", RegexOption.IGNORE_CASE)
    private val SENT_DATE_RX = Regex("^(Sent|Date):\\s", RegexOption.IGNORE_CASE)
    private val SENT_FROM_MOBILE_RX = Regex("^Sent from my (iPhone|iPad|Android|Galaxy|Pixel|Mobile)", RegexOption.IGNORE_CASE)
    private val GET_OUTLOOK_RX = Regex("^Get Outlook for (iOS|Android|Windows|Mac)", RegexOption.IGNORE_CASE)

    fun cleanEmailBody(rawBody: String): String {
        val lines = rawBody.replace("\r\n", "\n").replace('\r', '\n').split("\n")
        val kept = mutableListOf<String>()
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val nextTrimmed = lines.getOrNull(i + 1)?.trim().orEmpty()

            if (
                ON_WROTE_RX.matches(trimmed) ||
                ORIG_MSG_RX.matches(trimmed) ||
                FWD_MSG_RX.matches(trimmed) ||
                BEGIN_FWD_RX.matches(trimmed) ||
                (FROM_HEADER_RX.matches(trimmed) && i > 0 && SENT_DATE_RX.containsMatchIn(nextTrimmed)) ||
                trimmed == "--" ||
                line == "-- " ||
                SENT_FROM_MOBILE_RX.containsMatchIn(trimmed) ||
                GET_OUTLOOK_RX.containsMatchIn(trimmed)
            ) {
                break
            }
            if (trimmed.startsWith(">")) continue
            kept.add(line)
        }
        return kept.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    fun stripHtmlToText(html: String): String {
        var clean = html
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("(?is)<blockquote[^>]*>.*?</blockquote>"), " ")
            .replace(Regex("(?is)<br\\s*/?>"), "\n")
            .replace(Regex("(?is)</(?:p|div|li|tr|h[1-6])>"), "\n")
            .replace(Regex("<[^>]+>"), " ")

        clean = decodeHtmlEntities(clean)
        return clean
            .replace('\u00A0', ' ')
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        var out = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        out = Regex("&#(\\d+);").replace(out) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp != null && cp in 9..0x10FFFF) String(Character.toChars(cp)) else m.value
        }
        out = Regex("&#x([0-9A-Fa-f]+);").replace(out) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && cp in 9..0x10FFFF) String(Character.toChars(cp)) else m.value
        }
        return out
    }

    private val WHATSAPP_NOISE_PATTERNS = listOf(
        Regex("^<media omitted>$", RegexOption.IGNORE_CASE),
        Regex("^media omitted$", RegexOption.IGNORE_CASE),
        Regex("^image omitted$", RegexOption.IGNORE_CASE),
        Regex("^video omitted$", RegexOption.IGNORE_CASE),
        Regex("^audio omitted$", RegexOption.IGNORE_CASE),
        Regex("^sticker omitted$", RegexOption.IGNORE_CASE),
        Regex("^document omitted$", RegexOption.IGNORE_CASE),
        Regex("^gif omitted$", RegexOption.IGNORE_CASE),
        Regex("^this message was deleted$", RegexOption.IGNORE_CASE),
        Regex("^you deleted this message$", RegexOption.IGNORE_CASE),
        Regex("^messages and calls are end-to-end encrypted", RegexOption.IGNORE_CASE),
        Regex("^null$", RegexOption.IGNORE_CASE),
        Regex("^missed voice call$", RegexOption.IGNORE_CASE),
        Regex("^missed video call$", RegexOption.IGNORE_CASE)
    )

    private fun isNoiseMessage(text: String): Boolean {
        val clean = text.trim()
        if (clean.length < 4) return true
        if (WHATSAPP_NOISE_PATTERNS.any { it.containsMatchIn(clean) }) return true
        if (Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(clean)) return true
        return false
    }

    fun buildParticipantList(excerpts: List<CorpusExcerpt>): List<ParticipantCount> {
        val counts = linkedMapOf<String, Int>()
        for (ex in excerpts) {
            if (ex.author.isBlank()) continue
            counts[ex.author] = (counts[ex.author] ?: 0) + 1
        }
        return counts.entries
            .map { ParticipantCount(it.key, it.value) }
            .sortedByDescending { it.count }
    }

    fun filterByParticipants(excerpts: List<CorpusExcerpt>, allowedAuthors: Set<String>): List<CorpusExcerpt> {
        if (allowedAuthors.isEmpty()) return excerpts
        return excerpts.filter { it.author in allowedAuthors }
    }

    private val WA_LINE_RX = Regex(
        "^(?:\\[(\\d{1,4}[./-]\\d{1,2}[./-]\\d{1,4},?\\s+\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s?[APMapm]{2})?)\\]|(\\d{1,4}[./-]\\d{1,2}[./-]\\d{1,4},?\\s+\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s?[APMapm]{2})?)\\s*[-–])\\s+([^:]{1,64}):\\s*(.*)$"
    )

    private data class RawTurn(val author: String, var text: String, val timestamp: String? = null)

    fun parseWhatsAppText(
        rawText: String,
        sourceLabel: String = "WhatsApp Export"
    ): ParsedCorpusResult {
        val cleanText = rawText
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\u200E", "")
            .replace("\u200F", "")
        val lines = cleanText.split("\n")

        val rawEntries = mutableListOf<RawTurn>()
        var current: RawTurn? = null

        for (line in lines) {
            val match = WA_LINE_RX.matchEntire(line)
            if (match != null) {
                current?.let(rawEntries::add)
                val ts = (match.groupValues[1].ifBlank { match.groupValues[2] }).trim().ifBlank { null }
                val author = match.groupValues[3].trim()
                val body = match.groupValues[4].trim()
                current = RawTurn(author, body, ts)
            } else if (current != null && line.isNotBlank()) {
                current.text = "${current.text}\n${line.trim()}"
            }
        }
        current?.let(rawEntries::add)

        val merged = mutableListOf<RawTurn>()
        for (entry in rawEntries) {
            if (isNoiseMessage(entry.text)) continue
            val prev = merged.lastOrNull()
            if (prev != null && prev.author == entry.author && prev.text.length < 280) {
                prev.text = "${prev.text}\n${entry.text}"
            } else {
                merged.add(RawTurn(entry.author, entry.text, entry.timestamp))
            }
        }

        val excerpts = merged
            .filter { countWords(it.text) >= 3 }
            .map { m ->
                CorpusExcerpt(
                    id = nextExcerptId("wa"),
                    sourceType = "whatsapp",
                    sourceLabel = sourceLabel,
                    author = m.author,
                    channelTag = ChannelTag.CHAT,
                    text = m.text.trim(),
                    wordCount = countWords(m.text),
                    selected = true,
                    timestamp = m.timestamp
                )
            }

        val warnings = if (excerpts.isEmpty()) {
            listOf("No WhatsApp messages were detected in \"$sourceLabel\". Export without media as .txt or .zip directly from WhatsApp.")
        } else emptyList()

        return ParsedCorpusResult(
            excerpts = excerpts,
            participants = buildParticipantList(excerpts),
            warnings = warnings,
            sourceSummary = "${excerpts.size} WhatsApp turns from $sourceLabel"
        )
    }

    fun parseMessengerJson(
        rawJson: String,
        sourceLabel: String = "Messenger JSON"
    ): ParsedCorpusResult {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return ParsedCorpusResult(
                excerpts = emptyList(),
                participants = emptyList(),
                warnings = listOf("\"$sourceLabel\" is not a valid Messenger JSON export."),
                sourceSummary = sourceLabel
            )

        val arr = root.optJSONArray("messages")
        val rawMsgs = mutableListOf<JSONObject>()
        if (arr != null) {
            for (i in arr.length() - 1 downTo 0) {
                arr.optJSONObject(i)?.let(rawMsgs::add)
            }
        }

        val merged = mutableListOf<RawTurn>()
        for (msg in rawMsgs) {
            val contentRaw = msg.optString("content", "")
            if (contentRaw.isBlank()) continue
            val author = fixMetaMojibake(msg.optString("sender_name", "Unknown")).trim().ifBlank { "Unknown" }
            val content = fixMetaMojibake(contentRaw).trim()

            if (
                isNoiseMessage(content) ||
                Regex("^Reacted .+ to your message", RegexOption.IGNORE_CASE).containsMatchIn(content) ||
                Regex("^You (sent an attachment|missed a call|started a call)", RegexOption.IGNORE_CASE).containsMatchIn(content) ||
                Regex("sent an attachment\\.?$", RegexOption.IGNORE_CASE).containsMatchIn(content)
            ) {
                continue
            }

            val tsMs = msg.optLong("timestamp_ms", 0L)
            val timestamp = if (tsMs > 0L) Instant.ofEpochMilli(tsMs).toString().take(10) else null

            val prev = merged.lastOrNull()
            if (prev != null && prev.author == author && prev.text.length < 280) {
                prev.text = "${prev.text}\n$content"
            } else {
                merged.add(RawTurn(author, content, timestamp))
            }
        }

        val excerpts = merged
            .filter { countWords(it.text) >= 3 }
            .map { m ->
                CorpusExcerpt(
                    id = nextExcerptId("fb"),
                    sourceType = "messenger",
                    sourceLabel = sourceLabel,
                    author = m.author,
                    channelTag = ChannelTag.CHAT,
                    text = m.text,
                    wordCount = countWords(m.text),
                    selected = true,
                    timestamp = m.timestamp
                )
            }

        val warnings = if (excerpts.isEmpty()) listOf("No text messages found in \"$sourceLabel\".") else emptyList()
        return ParsedCorpusResult(
            excerpts = excerpts,
            participants = buildParticipantList(excerpts),
            warnings = warnings,
            sourceSummary = "${excerpts.size} Messenger turns from $sourceLabel"
        )
    }

    fun parseMessengerHtml(
        rawHtml: String,
        sourceLabel: String = "Messenger HTML"
    ): ParsedCorpusResult {
        val blockRx = Regex("(?is)<div[^>]*class=\"[^\"]*\\b(?:pam|_a6-g)\\b[^\"]*\"[^>]*>(.*?)</div>\\s*(?=<div[^>]*class=\"[^\"]*\\b(?:pam|_a6-g)\\b|$)")
        val authorRx = Regex("(?is)<(?:h2|div)[^>]*class=\"[^\"]*\\b(?:_2lel|_a6-h)\\b[^\"]*\"[^>]*>(.*?)</(?:h2|div)>")
        val bodyRx = Regex("(?is)<(?:div|p)[^>]*class=\"[^\"]*\\b(?:_2let|_a6-p)\\b[^\"]*\"[^>]*>(.*?)</(?:div|p)>")

        val excerpts = mutableListOf<CorpusExcerpt>()
        for (match in blockRx.findAll(rawHtml)) {
            val block = match.groupValues[1]
            val author = authorRx.find(block)?.groupValues?.get(1)?.let(::stripHtmlToText)?.trim().orEmpty()
            val body = bodyRx.find(block)?.groupValues?.get(1)?.let(::stripHtmlToText)?.trim().orEmpty()
            if (author.isBlank() || isNoiseMessage(body) || countWords(body) < 3) continue
            excerpts.add(
                CorpusExcerpt(
                    id = nextExcerptId("fbh"),
                    sourceType = "messenger",
                    sourceLabel = sourceLabel,
                    author = author,
                    channelTag = ChannelTag.CHAT,
                    text = body,
                    wordCount = countWords(body),
                    selected = true
                )
            )
        }

        val warnings = if (excerpts.isEmpty()) {
            listOf("Could not detect Messenger bubbles in \"$sourceLabel\". JSON exports from Meta Download Your Information give the cleanest results.")
        } else emptyList()

        return ParsedCorpusResult(
            excerpts = excerpts,
            participants = buildParticipantList(excerpts),
            warnings = warnings,
            sourceSummary = "${excerpts.size} Messenger messages from $sourceLabel"
        )
    }

    private fun decodeQuotedPrintable(input: String): String {
        val softRemoved = input.replace(Regex("=\\r?\\n"), "")
        val baos = ByteArrayOutputStream()
        var i = 0
        while (i < softRemoved.length) {
            if (softRemoved[i] == '=' && i + 2 < softRemoved.length) {
                val hex = softRemoved.substring(i + 1, i + 3)
                val byteVal = hex.toIntOrNull(16)
                if (byteVal != null) {
                    baos.write(byteVal)
                    i += 3
                    continue
                }
            }
            baos.write(softRemoved[i].code and 0xFF)
            i++
        }
        return String(baos.toByteArray(), Charsets.UTF_8)
    }

    private fun decodeBase64Utf8(input: String): String = runCatching {
        val clean = input.replace(Regex("\\s+"), "")
        String(Base64.getDecoder().decode(clean), Charsets.UTF_8)
    }.getOrDefault(input)

    private data class ParsedEmailMessage(
        val author: String,
        val subject: String,
        val date: String,
        val body: String
    )

    private fun parseSingleEml(raw: String): ParsedEmailMessage? {
        val normalized = raw.replace("\r\n", "\n")
        val splitIdx = normalized.indexOf("\n\n")
        if (splitIdx < 0) return null

        val headerBlock = normalized.substring(0, splitIdx).replace(Regex("\\n[ \\t]+"), " ")
        var bodyBlock = normalized.substring(splitIdx + 2)

        fun getHeader(name: String): String {
            val rx = Regex("^$name:\\s*(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
            return rx.find(headerBlock)?.groupValues?.get(1)?.trim().orEmpty()
        }

        val fromRaw = getHeader("From")
        val subject = getHeader("Subject")
        val date = getHeader("Date")
        val contentType = getHeader("Content-Type")
        val encoding = getHeader("Content-Transfer-Encoding").lowercase()

        val boundaryMatch = Regex("boundary=\"?([^\"\\s;]+)\"?", RegexOption.IGNORE_CASE).find(contentType)
        if (boundaryMatch != null) {
            val boundary = boundaryMatch.groupValues[1]
            val parts = bodyBlock.split("--$boundary")
            var plainPart = ""
            var htmlPart = ""
            for (part in parts) {
                val t = part.trim()
                if (t.isEmpty() || t == "--") continue
                val pSplit = part.indexOf("\n\n")
                if (pSplit < 0) continue
                val pHeaders = part.substring(0, pSplit)
                var pBody = part.substring(pSplit + 2).trim()
                val encRx = Regex("^Content-Transfer-Encoding:\\s*(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
                val pEnc = encRx.find(pHeaders)?.groupValues?.get(1)?.trim()?.lowercase().orEmpty()
                if ("quoted-printable" in pEnc) pBody = decodeQuotedPrintable(pBody)
                else if ("base64" in pEnc) pBody = decodeBase64Utf8(pBody)

                if (Regex("text/plain", RegexOption.IGNORE_CASE).containsMatchIn(pHeaders) && plainPart.isBlank()) {
                    plainPart = pBody
                } else if (Regex("text/html", RegexOption.IGNORE_CASE).containsMatchIn(pHeaders) && htmlPart.isBlank()) {
                    htmlPart = pBody
                }
            }
            bodyBlock = plainPart.ifBlank { if (htmlPart.isNotBlank()) stripHtmlToText(htmlPart) else "" }
        } else {
            if ("quoted-printable" in encoding) bodyBlock = decodeQuotedPrintable(bodyBlock)
            else if ("base64" in encoding) bodyBlock = decodeBase64Utf8(bodyBlock)
            if (Regex("text/html", RegexOption.IGNORE_CASE).containsMatchIn(contentType)) {
                bodyBlock = stripHtmlToText(bodyBlock)
            }
        }

        val cleaned = cleanEmailBody(bodyBlock)
        if (countWords(cleaned) < 6) return null

        val authorClean = fromRaw.replace(Regex("<[^>]+>"), "").replace("\"", "").trim()
            .ifBlank { fromRaw.trim().ifBlank { "Email Author" } }

        return ParsedEmailMessage(authorClean, subject, date, cleaned)
    }

    fun parseEmailArchive(
        rawText: String,
        sourceLabel: String = "Email Archive"
    ): ParsedCorpusResult {
        val normalized = rawText.replace("\r\n", "\n")
        val isMbox = Regex("^From \\S+", RegexOption.MULTILINE).containsMatchIn(normalized)
        val rawMessages = if (isMbox) {
            normalized.split(Regex("\\n(?=From \\S+.*\\d{4})"))
        } else {
            listOf(normalized)
        }

        val excerpts = mutableListOf<CorpusExcerpt>()
        for (msg in rawMessages.take(250)) {
            val parsed = parseSingleEml(msg) ?: continue
            excerpts.add(
                CorpusExcerpt(
                    id = nextExcerptId("eml"),
                    sourceType = "email",
                    sourceLabel = if (parsed.subject.isNotBlank()) "$sourceLabel · ${parsed.subject.take(48)}" else sourceLabel,
                    author = parsed.author,
                    channelTag = ChannelTag.EMAIL,
                    text = parsed.body.take(2000),
                    wordCount = countWords(parsed.body),
                    selected = true,
                    timestamp = parsed.date.ifBlank { null }
                )
            )
        }

        return ParsedCorpusResult(
            excerpts = excerpts,
            participants = buildParticipantList(excerpts),
            warnings = if (excerpts.isEmpty()) listOf("No readable email prose found in \"$sourceLabel\".") else emptyList(),
            sourceSummary = "${excerpts.size} email(s) from $sourceLabel"
        )
    }

    fun splitProseIntoExcerpts(
        rawText: String,
        sourceLabel: String,
        sourceType: String = "document",
        author: String = "Document Author",
        channelTag: ChannelTag = ChannelTag.DOCUMENT
    ): List<CorpusExcerpt> {
        val clean = rawText
            .replace("\r\n", "\n")
            .replace('\u00A0', ' ')
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        if (clean.isEmpty()) return emptyList()

        val paragraphs = clean
            .split(Regex("\\n\\s*\\n"))
            .map { it.replace(Regex("[ \\t]+"), " ").trim() }
            .filter { countWords(it) >= 6 }

        val chunks = mutableListOf<String>()
        var buffer = ""
        for (para in paragraphs) {
            val combined = if (buffer.isNotEmpty()) "$buffer\n\n$para" else para
            if (countWords(combined) > 220 && buffer.isNotEmpty()) {
                chunks.add(buffer)
                buffer = para
            } else {
                buffer = combined
                if (countWords(buffer) >= 120) {
                    chunks.add(buffer)
                    buffer = ""
                }
            }
        }
        if (buffer.isNotEmpty()) chunks.add(buffer)

        return chunks.take(80).map { text ->
            CorpusExcerpt(
                id = nextExcerptId("doc"),
                sourceType = sourceType,
                sourceLabel = sourceLabel,
                author = author,
                channelTag = channelTag,
                text = text.take(2200),
                wordCount = countWords(text),
                selected = true
            )
        }
    }

    fun stripRtf(rtf: String): String = rtf
        .replace(Regex("\\\\par[d]?"), "\n\n")
        .replace("\\tab", " ")
        .replace(Regex("\\{\\\\[^{}]*\\}"), "")
        .replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), "")
        .replace("{", "")
        .replace("}", "")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    fun extractDocxText(docxBytes: ByteArray): String {
        var docXmlBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory && entry.name.equals("word/document.xml", ignoreCase = true)) {
                    docXmlBytes = readCappedBytes(zis, MAX_ZIP_ENTRY_BYTES)
                    zis.closeEntry()
                    break
                }
                zis.closeEntry()
            }
        }
        val xmlBytes = docXmlBytes
            ?: throw IllegalArgumentException("Could not locate word/document.xml inside this .docx file.")

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val paragraphs = doc.getElementsByTagName("w:p")
        val lines = mutableListOf<String>()
        for (i in 0 until paragraphs.length) {
            val pEl = paragraphs.item(i) as? Element ?: continue
            val tNodes = pEl.getElementsByTagName("w:t")
            val sb = StringBuilder()
            for (j in 0 until tNodes.length) {
                sb.append(tNodes.item(j).textContent.orEmpty())
            }
            val line = sb.toString().trim()
            if (line.isNotEmpty()) lines.add(line)
        }
        return lines.joinToString("\n\n")
    }

    fun parseZipArchive(zipBytes: ByteArray, archiveName: String): ParsedCorpusResult {
        val allExcerpts = mutableListOf<CorpusExcerpt>()
        val warnings = mutableListOf<String>()
        var matchedFiles = 0

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entryCount = 0
            while (entryCount < 200) {
                val entry = zis.nextEntry ?: break
                entryCount++
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val name = entry.name
                val lower = name.lowercase()
                if ("__macosx/" in lower) {
                    zis.closeEntry()
                    continue
                }

                when {
                    lower.endsWith(".json") && Regex("message(_\\d+)?\\.json$", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                        val content = String(readCappedBytes(zis, MAX_ZIP_ENTRY_BYTES), Charsets.UTF_8)
                        val res = parseMessengerJson(content, name)
                        allExcerpts.addAll(res.excerpts)
                        matchedFiles++
                    }
                    lower.endsWith(".txt") -> {
                        val content = String(readCappedBytes(zis, MAX_ZIP_ENTRY_BYTES), Charsets.UTF_8)
                        val wa = parseWhatsAppText(content, name)
                        if (wa.excerpts.isNotEmpty()) {
                            allExcerpts.addAll(wa.excerpts)
                        } else {
                            allExcerpts.addAll(splitProseIntoExcerpts(content, name))
                        }
                        matchedFiles++
                    }
                    lower.endsWith(".html") || lower.endsWith(".htm") -> {
                        val content = String(readCappedBytes(zis, MAX_ZIP_ENTRY_BYTES), Charsets.UTF_8)
                        val res = parseMessengerHtml(content, name)
                        if (res.excerpts.isNotEmpty()) {
                            allExcerpts.addAll(res.excerpts)
                            matchedFiles++
                        }
                    }
                    lower.endsWith(".eml") || lower.endsWith(".mbox") -> {
                        val content = String(readCappedBytes(zis, MAX_ZIP_ENTRY_BYTES), Charsets.UTF_8)
                        val res = parseEmailArchive(content, name)
                        allExcerpts.addAll(res.excerpts)
                        matchedFiles++
                    }
                    lower.endsWith(".docx") -> {
                        val entryBytes = readCappedBytes(zis, MAX_ZIP_ENTRY_BYTES)
                        runCatching { extractDocxText(entryBytes) }.getOrNull()?.let { docText ->
                            allExcerpts.addAll(splitProseIntoExcerpts(docText, name))
                            matchedFiles++
                        }
                    }
                    lower.endsWith(".md") -> {
                        val content = String(readCappedBytes(zis, MAX_ZIP_ENTRY_BYTES), Charsets.UTF_8)
                        allExcerpts.addAll(splitProseIntoExcerpts(content, name))
                        matchedFiles++
                    }
                }
                zis.closeEntry()
            }
        }

        if (matchedFiles == 0 || allExcerpts.isEmpty()) {
            warnings.add("No supported WhatsApp, Messenger, email, DOCX, or text files were found inside \"$archiveName\".")
        }

        return ParsedCorpusResult(
            excerpts = allExcerpts,
            participants = buildParticipantList(allExcerpts),
            warnings = warnings,
            sourceSummary = "${allExcerpts.size} excerpts extracted from $archiveName"
        )
    }

    fun parsePastedUniversalText(
        rawText: String,
        hint: String = "auto"
    ): ParsedCorpusResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return ParsedCorpusResult(
                excerpts = emptyList(),
                participants = emptyList(),
                warnings = listOf("Paste chat logs, emails, or documents first."),
                sourceSummary = "Empty paste"
            )
        }

        if (hint == "whatsapp" || hint == "auto") {
            val wa = parseWhatsAppText(trimmed, "Pasted WhatsApp")
            if (wa.excerpts.size >= 2 || hint == "whatsapp") return wa
        }

        if (hint == "email") {
            val cleaned = cleanEmailBody(trimmed)
            val excerpts = splitProseIntoExcerpts(
                cleaned,
                sourceLabel = "Pasted Email",
                sourceType = "email",
                author = "You (Email)",
                channelTag = ChannelTag.EMAIL
            )
            return ParsedCorpusResult(
                excerpts = excerpts,
                participants = buildParticipantList(excerpts),
                warnings = emptyList(),
                sourceSummary = "${excerpts.size} pasted email excerpt(s)"
            )
        }

        if (hint == "chat" || hint == "auto") {
            val lines = trimmed.replace("\r\n", "\n").split("\n")
            val genericChatRx = Regex("^([A-Za-z0-9 ._-]{2,40})(?:\\s*[\\[(][^\\]\\)]{2,24}[\\])])?:\\s+(.+)$")
            val hits = mutableListOf<Pair<String, String>>()
            for (line in lines) {
                val m = genericChatRx.matchEntire(line)
                if (m != null && !m.groupValues[1].equals("http", ignoreCase = true) && !m.groupValues[1].equals("https", ignoreCase = true)) {
                    hits.add(m.groupValues[1].trim() to m.groupValues[2].trim())
                }
            }
            if (hits.size >= 2) {
                val excerpts = hits
                    .filter { (_, msg) -> !isNoiseMessage(msg) && countWords(msg) >= 3 }
                    .map { (author, msg) ->
                        CorpusExcerpt(
                            id = nextExcerptId("chat"),
                            sourceType = "chat-paste",
                            sourceLabel = "Pasted Chat Thread",
                            author = author,
                            channelTag = ChannelTag.CHAT,
                            text = msg,
                            wordCount = countWords(msg),
                            selected = true
                        )
                    }
                return ParsedCorpusResult(
                    excerpts = excerpts,
                    participants = buildParticipantList(excerpts),
                    warnings = emptyList(),
                    sourceSummary = "${excerpts.size} pasted chat messages"
                )
            }
        }

        val excerpts = splitProseIntoExcerpts(
            trimmed,
            sourceLabel = "Pasted Writing",
            sourceType = "document",
            author = "You (Pasted)",
            channelTag = ChannelTag.DOCUMENT
        )
        return ParsedCorpusResult(
            excerpts = excerpts,
            participants = buildParticipantList(excerpts),
            warnings = emptyList(),
            sourceSummary = "${excerpts.size} pasted prose excerpt(s)"
        )
    }

    fun parseImportedBytes(
        fileName: String,
        bytes: ByteArray,
        preferredSource: String = "auto"
    ): ParsedCorpusResult {
        val lower = fileName.lowercase()
        return runCatching {
            when {
                lower.endsWith(".zip") -> parseZipArchive(bytes, fileName)
                lower.endsWith(".docx") -> {
                    val docText = extractDocxText(bytes)
                    val excerpts = splitProseIntoExcerpts(docText, fileName, "document", "Document Author", ChannelTag.DOCUMENT)
                    ParsedCorpusResult(
                        excerpts = excerpts,
                        participants = buildParticipantList(excerpts),
                        warnings = if (excerpts.isEmpty()) listOf("No readable text found in \"$fileName\".") else emptyList(),
                        sourceSummary = "${excerpts.size} excerpts from $fileName"
                    )
                }
                else -> {
                    val text = String(bytes, Charsets.UTF_8)
                    when {
                        lower.endsWith(".json") || (preferredSource == "messenger" && !lower.endsWith(".html") && !lower.endsWith(".htm")) -> {
                            val fb = parseMessengerJson(text, fileName)
                            if (fb.excerpts.isNotEmpty() || lower.endsWith(".json")) return@runCatching fb
                            parseWhatsAppText(text, fileName)
                        }
                        lower.endsWith(".eml") || lower.endsWith(".mbox") || preferredSource == "email" -> {
                            parseEmailArchive(text, fileName)
                        }
                        lower.endsWith(".rtf") -> {
                            val plain = stripRtf(text)
                            val excerpts = splitProseIntoExcerpts(plain, fileName, "document", "Document Author", ChannelTag.DOCUMENT)
                            ParsedCorpusResult(
                                excerpts = excerpts,
                                participants = buildParticipantList(excerpts),
                                warnings = emptyList(),
                                sourceSummary = "${excerpts.size} excerpts from $fileName"
                            )
                        }
                        lower.endsWith(".html") || lower.endsWith(".htm") -> {
                            val fb = parseMessengerHtml(text, fileName)
                            if (fb.excerpts.isNotEmpty()) return@runCatching fb
                            val plain = stripHtmlToText(text)
                            val excerpts = splitProseIntoExcerpts(plain, fileName, "document", "Document Author", ChannelTag.DOCUMENT)
                            ParsedCorpusResult(
                                excerpts = excerpts,
                                participants = buildParticipantList(excerpts),
                                warnings = emptyList(),
                                sourceSummary = "${excerpts.size} excerpts from $fileName"
                            )
                        }
                        lower.endsWith(".txt") || preferredSource == "whatsapp" -> {
                            val wa = parseWhatsAppText(text, fileName)
                            if (wa.excerpts.size >= 2 || preferredSource == "whatsapp") return@runCatching wa
                            val excerpts = splitProseIntoExcerpts(text, fileName, "document", "Document Author", ChannelTag.DOCUMENT)
                            ParsedCorpusResult(
                                excerpts = excerpts,
                                participants = buildParticipantList(excerpts),
                                warnings = if (excerpts.isEmpty()) listOf("\"$fileName\" did not contain enough text to extract.") else emptyList(),
                                sourceSummary = "${excerpts.size} excerpts from $fileName"
                            )
                        }
                        else -> {
                            val excerpts = splitProseIntoExcerpts(text, fileName, "document", "Document Author", ChannelTag.DOCUMENT)
                            ParsedCorpusResult(
                                excerpts = excerpts,
                                participants = buildParticipantList(excerpts),
                                warnings = if (excerpts.isEmpty()) listOf("\"$fileName\" did not contain enough text to extract.") else emptyList(),
                                sourceSummary = "${excerpts.size} excerpts from $fileName"
                            )
                        }
                    }
                }
            }
        }.getOrElse { err ->
            ParsedCorpusResult(
                excerpts = emptyList(),
                participants = emptyList(),
                warnings = listOf("Could not parse \"$fileName\": ${err.message ?: "Unsupported or corrupted file."}"),
                sourceSummary = fileName
            )
        }
    }

    fun parseImportedUri(context: Context, uri: Uri, preferredSource: String = "auto"): ParsedCorpusResult {
        val fileName = resolveDisplayName(context, uri)
        val bytes = readUriBytesCapped(context, uri, MAX_FILE_BYTES)
        return parseImportedBytes(fileName, bytes, preferredSource)
    }

    fun selectBalancedTrainingSamples(
        excerpts: List<CorpusExcerpt>,
        scrubPiiEnabled: Boolean = true,
        maxSamples: Int = 24,
        maxTotalChars: Int = 24_000
    ): BalancedCorpusSelection {
        val selected = excerpts.filter { it.selected && it.text.trim().isNotEmpty() }
        if (selected.isEmpty()) return BalancedCorpusSelection(emptyList(), "")

        val groups = linkedMapOf<ChannelTag, MutableList<CorpusExcerpt>>()
        for (item in selected) {
            groups.getOrPut(item.channelTag) { mutableListOf() }.add(item)
        }
        for (arr in groups.values) {
            arr.sortByDescending { item ->
                item.wordCount.coerceAtMost(120) - (item.wordCount - 260).coerceAtLeast(0) * 0.25
            }
        }

        val picked = mutableListOf<CorpusExcerpt>()
        val channels = groups.keys.toList()
        var totalChars = 0
        var round = 0

        while (picked.size < maxSamples && totalChars < maxTotalChars) {
            var addedInRound = false
            for (ch in channels) {
                if (picked.size >= maxSamples || totalChars >= maxTotalChars) break
                val arr = groups[ch] ?: continue
                if (round < arr.size) {
                    val candidate = arr[round]
                    val clean = (if (scrubPiiEnabled) scrubPii(candidate.text) else candidate.text).take(1800)
                    if (totalChars + clean.length <= maxTotalChars || picked.isEmpty()) {
                        picked.add(candidate.copy(text = clean))
                        totalChars += clean.length
                        addedInRound = true
                    }
                }
            }
            if (!addedInRound) break
            round++
        }

        val counts = linkedMapOf<ChannelTag, Int>()
        picked.forEach { counts[it.channelTag] = (counts[it.channelTag] ?: 0) + 1 }
        val channelSummary = counts.entries.joinToString(", ") { "${it.value} ${it.key.wire}" }
        val samples = picked.map { "[${it.channelTag.wire.uppercase()} · ${it.sourceType}]\n${it.text}" }
        return BalancedCorpusSelection(samples, channelSummary)
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "import.txt" } ?: "import.txt"
    }

    private fun readUriBytesCapped(context: Context, uri: Uri, cap: Int): ByteArray {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Could not open selected file.")
        return stream.use { readCappedBytes(it, cap) }
    }

    private fun readCappedBytes(input: java.io.InputStream, cap: Int): ByteArray {
        val buf = ByteArray(8192)
        val baos = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read == -1) break
            total += read
            if (total > cap) {
                throw IllegalArgumentException("File exceeds ${cap / (1024 * 1024)} MB safety limit.")
            }
            baos.write(buf, 0, read)
        }
        return baos.toByteArray()
    }
}
