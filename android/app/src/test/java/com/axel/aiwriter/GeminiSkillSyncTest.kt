package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class GeminiSkillSyncTest {

    @Test
    fun losslessStructuredRoundTripAndZipLayout() {
        val founderPack = VoicePack(
            id = "founder_memo",
            name = "Founder Memo",
            roleTag = "Product & Exec",
            version = 2,
            updatedAt = "2026-12-16T09:30:00Z",
            summary = "Crisp executive updates with zero consulting buzzwords.",
            traits = VoiceTraits(directness = 5, brevity = 5, warmth = 3, formality = 3),
            dos = listOf("Lead with the shipped result"),
            donts = listOf("Never write synergy or leverage"),
            bannedTerms = listOf("leverage", "synergy"),
            rulesMarkdown = "Keep weekly notes under five tight sentences.",
            fewShotSamples = listOf("Shipped Windows + Android Drive sync today. Zero cloud lock-in.")
        )

        val axelStyle = "Keep sentences direct, concrete, and conversational. Avoid fluff, em dashes, and passive filler."
        val learnedSamples = mapOf(
            VoiceStore.AXEL_ID to listOf("Sending the APK shortly. Let me know if the shortcut launches smoothly."),
            "founder_memo" to listOf("Shipping v2.2.0 across Windows and Android with bidirectional skill sync.")
        )

        val files = GeminiSkillSync.buildMatchMyWritingStyleSkill(
            axelStyle = axelStyle,
            defaultVoice = "founder_memo",
            defaultProfile = "polite_firm",
            customVoices = listOf(founderPack),
            learnedSamples = learnedSamples,
            updatedAt = "2026-12-16T10:00:00Z"
        )

        val parsed = GeminiSkillSync.parseMatchMyWritingStyleSkill(files.skillMarkdown)
        assertEquals("structured", parsed.mode)
        assertEquals(axelStyle, parsed.axelStyle)
        assertEquals("founder_memo", parsed.defaultVoice)
        assertEquals("polite_firm", parsed.defaultProfile)
        assertNotNull(parsed.customVoices)
        assertEquals(1, parsed.customVoices!!.size)
        assertEquals("founder_memo", parsed.customVoices!!.first().id)
        assertEquals(
            learnedSamples[VoiceStore.AXEL_ID],
            parsed.learnedSamples?.get(VoiceStore.AXEL_ID)
        )

        val zipBytes = GeminiSkillSync.buildMatchMyWritingStyleZipBytes(files)
        val entries = linkedMapOf<String, Int>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val size = zis.readBytes().size
                entries[entry.name] = size
                zis.closeEntry()
            }
        }

        val expectedPaths = listOf(
            "match-my-writing-style/SKILL.md",
            "match-my-writing-style/references/VOICE_RULES.md",
            "match-my-writing-style/references/voice-packs.json",
            "match-my-writing-style/install-windows-skill.ps1",
            "match-my-writing-style/install-unix-skill.sh"
        )
        for (path in expectedPaths) {
            assertTrue("Missing ZIP entry: $path", entries.containsKey(path))
            assertTrue("Empty ZIP entry: $path", (entries[path] ?: 0) > 10)
        }
    }

    @Test
    fun visibleMarkdownMasterRulesEditOverridesEmbeddedJson() {
        val originalRules = "Initial Axel voice rules for concise human writing across work and personal chats."
        val files = GeminiSkillSync.buildMatchMyWritingStyleSkill(
            axelStyle = originalRules,
            defaultVoice = VoiceStore.AXEL_ID,
            defaultProfile = "natural",
            customVoices = emptyList(),
            learnedSamples = emptyMap(),
            updatedAt = "2026-12-16T10:00:00Z"
        )

        val editedRules = "Updated markdown voice rules edited directly by hand: short plain statements, concrete numbers first, never sound robotic."
        val editedMarkdown = files.skillMarkdown.replace(originalRules, editedRules)

        val parsed = GeminiSkillSync.parseMatchMyWritingStyleSkill(editedMarkdown)
        assertEquals("structured", parsed.mode)
        assertEquals(editedRules, parsed.axelStyle)
    }
}
