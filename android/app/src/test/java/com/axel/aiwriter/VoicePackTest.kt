package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePackTest {
    @Test
    fun jsonRoundTripPreservesAllFields() {
        val original = VoicePack(
            id = "voice_ops_101",
            name = "Linux Architect",
            roleTag = "Technical Incident Reports",
            version = 3,
            updatedAt = "2026-12-10T10:00:00Z",
            summary = "Short, factual, zero fluff.",
            traits = VoiceTraits(directness = 5, brevity = 5, warmth = 2, formality = 3),
            dos = listOf("Lead with root cause", "Use exact numbers"),
            donts = listOf("Never hedge"),
            bannedTerms = listOf("delve", "leverage", "em dashes"),
            rulesMarkdown = "State the bug, the fix, and stop.",
            fewShotSamples = listOf("TLS expired on edge-02. Automated renewal checks. Fixed.")
        )

        val rawJson = original.toJsonString()
        val parsed = VoicePack.parseImport(rawJson)

        assertEquals(original.id, parsed.id)
        assertEquals(original.name, parsed.name)
        assertEquals(original.roleTag, parsed.roleTag)
        assertEquals(original.version, parsed.version)
        assertEquals(original.summary, parsed.summary)
        assertEquals(original.traits, parsed.traits)
        assertEquals(original.dos, parsed.dos)
        assertEquals(original.donts, parsed.donts)
        assertEquals(original.bannedTerms, parsed.bannedTerms)
        assertEquals(original.rulesMarkdown, parsed.rulesMarkdown)
        assertEquals(original.fewShotSamples, parsed.fewShotSamples)
    }

    @Test
    fun exportsSkillMarkdownAndRulesMarkdown() {
        val pack = VoicePack(
            id = "voice_custom_1",
            name = "Crisp Builder",
            roleTag = "Engineering Notes",
            summary = "Direct builder voice.",
            bannedTerms = listOf("orchestrate"),
            rulesMarkdown = "Keep sentences under 15 words."
        )

        val skill = pack.toPluginSkillMarkdown()
        assertTrue(skill.startsWith("---\nname: voice-crisp-builder"))
        assertTrue(skill.contains("Keep sentences under 15 words."))
        assertTrue(skill.contains("orchestrate"))

        val rules = pack.toRulesMarkdown()
        assertTrue(rules.contains("# Crisp Builder Voice Rules"))
        assertTrue(rules.contains("Directness 4/5"))
    }

    @Test
    fun importsPlainMarkdownVoiceRules() {
        val markdown = """
            # Nordic Minimalist Voice Rules

            Keep every sentence clean and factual.
            No filler adjectives.
        """.trimIndent()

        val imported = VoicePack.parseImport(markdown)
        assertEquals("Nordic Minimalist", imported.name)
        assertTrue(imported.rulesMarkdown.contains("Keep every sentence clean"))
    }

    @Test
    fun parsesFencedTrainingJsonAndMergesBannedTerms() {
        val rawResponse = """
            ```json
            {
              "summary": "Calm, candid, evidence-first voice.",
              "dos": ["Cite concrete numbers", "Keep openings short"],
              "donts": ["Avoid buzzwords"],
              "bannedTerms": ["game-changer"],
              "rulesMarkdown": "## Core Cadence\nUse short sentences."
            }
            ```
        """.trimIndent()

        val trained = VoicePack.parseTrainingResponse(
            rawModelOutput = rawResponse,
            id = "voice_test_7",
            name = "Founder Notes",
            roleTag = "Product updates",
            traits = VoiceTraits(directness = 5, brevity = 4, warmth = 3, formality = 2),
            bannedTerms = listOf("delve"),
            samples = listOf("Shipped v2. Cut latency by 40%."),
            version = 2
        )

        assertEquals("voice_test_7", trained.id)
        assertEquals("Founder Notes", trained.name)
        assertEquals(2, trained.version)
        assertEquals("Calm, candid, evidence-first voice.", trained.summary)
        assertEquals(listOf("delve", "game-changer"), trained.bannedTerms)
        assertTrue(trained.rulesMarkdown.contains("Use short sentences."))
    }
}
