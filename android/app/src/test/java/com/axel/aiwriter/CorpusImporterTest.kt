package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CorpusImporterTest {

    @Test
    fun whatsAppParsingMergesTurnsSkipsNoiseAndFiltersParticipants() {
        val raw = """
            [12/10/2026, 09:00] Axel: Messages and calls are end-to-end encrypted
            12/10/2026, 09:01 - Sam: <Media omitted>
            [12/10/2026, 09:02] Axel: Hey Sam, shipping the Android sync update tonight.
            Let me know once you finish testing on Windows.
            12/10/2026, 09:05 - Sam: Sounds great, I will run the checks after lunch.
        """.trimIndent()

        val result = CorpusImporter.parseWhatsAppText(raw, "family.txt")
        assertEquals(2, result.excerpts.size)
        assertEquals(2, result.participants.size)

        val axelOnly = CorpusImporter.filterByParticipants(result.excerpts, setOf("Axel"))
        assertEquals(1, axelOnly.size)
        assertEquals(CorpusImporter.ChannelTag.CHAT, axelOnly.first().channelTag)
        assertTrue(axelOnly.first().text.contains("Android sync update tonight"))
        assertTrue(axelOnly.first().text.contains("testing on Windows"))
    }

    @Test
    fun messengerJsonRepairsMetaMojibakeAndOrdersChronologically() {
        val repaired = CorpusImporter.fixMetaMojibake("Jag \u00c3\u00a4r p\u00c3\u00a5 v\u00c3\u00a4g \u00f0\u009f\u009a\u0080")
        assertEquals("Jag är på väg \uD83D\uDE80", repaired)

        val json = """
            {
              "messages": [
                {
                  "sender_name": "Sam",
                  "timestamp_ms": 1733824000000,
                  "content": "See you at the studio around five pm today."
                },
                {
                  "sender_name": "Sam",
                  "timestamp_ms": 1733823500000,
                  "content": "Reacted \u00e2\u009d\u00a4 to your message"
                },
                {
                  "sender_name": "Axel S\u00c3\u00a4r",
                  "timestamp_ms": 1733823000000,
                  "content": "Jag \u00c3\u00a4r p\u00c3\u00a5 v\u00c3\u00a4g till studion nu."
                }
              ]
            }
        """.trimIndent()

        val result = CorpusImporter.parseMessengerJson(json, "message_1.json")
        assertEquals(2, result.excerpts.size)
        assertEquals("Axel Sär", result.excerpts.first().author)
        assertTrue(result.excerpts.first().text.contains("Jag är på väg"))
        assertEquals("Sam", result.excerpts.last().author)
        assertFalse(result.excerpts.any { it.text.contains("Reacted") })
    }

    @Test
    fun emailArchiveStripsQuotedRepliesAndSignatures() {
        val eml = """
            From: "Axel Sarassamit" <axel@example.com>
            Subject: Release v2.2.0 notes
            Date: Mon, 10 Dec 2026 09:15:00 +0000
            Content-Type: text/plain; charset=UTF-8

            Hi team,

            We finished testing the cross-device Drive sync and Skill ZIP export. Ready to ship today.

            On Mon, Dec 10, 2026 at 8:00 AM Sam wrote:
            > Can we also ship the Windows updater button today?

            -- 
            Sent from my iPhone
        """.trimIndent()

        val result = CorpusImporter.parseEmailArchive(eml, "release.eml")
        assertEquals(1, result.excerpts.size)
        val item = result.excerpts.first()
        assertEquals("Axel Sarassamit", item.author)
        assertEquals(CorpusImporter.ChannelTag.EMAIL, item.channelTag)
        assertTrue(item.text.contains("cross-device Drive sync"))
        assertFalse(item.text.contains("Can we also ship"))
        assertFalse(item.text.contains("Sent from my iPhone"))
    }

    @Test
    fun docxZipXmlExtractionAndImport() {
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Write clearly, keep sentences short, and state conclusions first.</w:t></w:r></w:p>
                <w:p><w:r><w:t>Skip buzzwords and let plain concrete examples do the work.</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(docXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        val result = CorpusImporter.parseImportedBytes("notes.docx", baos.toByteArray())
        assertTrue(result.excerpts.isNotEmpty())
        val first = result.excerpts.first()
        assertEquals(CorpusImporter.ChannelTag.DOCUMENT, first.channelTag)
        assertTrue(first.text.contains("keep sentences short"))
        assertTrue(first.text.contains("plain concrete examples"))
    }

    @Test
    fun piiScrubberAndBalancedStratifiedSelection() {
        val scrubbed = CorpusImporter.scrubPii(
            "Reach me at axel@example.com or https://axel.dev/private/doc or +46 70 123 4567 id 987654321012"
        )
        assertTrue(scrubbed.contains("[email]"))
        assertTrue(scrubbed.contains("[link]"))
        assertTrue(scrubbed.contains("[phone]"))
        assertTrue(scrubbed.contains("[id]"))
        assertFalse(scrubbed.contains("axel@example.com"))
        assertFalse(scrubbed.contains("https://axel.dev"))
        assertFalse(scrubbed.contains("987654321012"))

        val excerpts = mutableListOf<CorpusImporter.CorpusExcerpt>()
        repeat(12) { i ->
            val text = if (i == 0) {
                "Chat sample zero contact axel@example.com for the updated APK build details and release verification notes right now please."
            } else {
                "Chat sample number $i keeping sentences punchy, direct, and grounded in real work."
            }
            excerpts.add(
                CorpusImporter.CorpusExcerpt(
                    id = "c_$i",
                    sourceType = "whatsapp",
                    sourceLabel = "chat.txt",
                    author = "Axel",
                    channelTag = CorpusImporter.ChannelTag.CHAT,
                    text = text,
                    wordCount = CorpusImporter.countWords(text),
                    selected = true
                )
            )
        }
        repeat(10) { i ->
            val text = "Email sample number $i explaining milestones clearly with zero corporate fluff attached."
            excerpts.add(
                CorpusImporter.CorpusExcerpt(
                    id = "e_$i",
                    sourceType = "gmail",
                    sourceLabel = "Sent",
                    author = "Axel",
                    channelTag = CorpusImporter.ChannelTag.EMAIL,
                    text = text,
                    wordCount = CorpusImporter.countWords(text),
                    selected = true
                )
            )
        }
        repeat(10) { i ->
            val text = "Document sample number $i outlining technical design choices cleanly and directly."
            excerpts.add(
                CorpusImporter.CorpusExcerpt(
                    id = "d_$i",
                    sourceType = "document",
                    sourceLabel = "spec.docx",
                    author = "Axel",
                    channelTag = CorpusImporter.ChannelTag.DOCUMENT,
                    text = text,
                    wordCount = CorpusImporter.countWords(text),
                    selected = true
                )
            )
        }

        val balanced = CorpusImporter.selectBalancedTrainingSamples(
            excerpts = excerpts,
            scrubPiiEnabled = true,
            maxSamples = 24,
            maxTotalChars = 24_000
        )
        assertEquals(24, balanced.samples.size)
        assertTrue(balanced.channelSummary.contains("chat"))
        assertTrue(balanced.channelSummary.contains("email"))
        assertTrue(balanced.channelSummary.contains("document"))
        assertTrue(balanced.samples.none { it.contains("axel@example.com") })
        assertTrue(balanced.samples.any { it.contains("[email]") })
    }
}
