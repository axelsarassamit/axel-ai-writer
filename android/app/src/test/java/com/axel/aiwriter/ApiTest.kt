package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ApiTest {
    @Test
    fun systemInstructionIsolatesAxelRulesAndGuardsPromptInjection() {
        val axelPrompt = Api.buildSystemInstruction(
            action = "rewrite",
            voice = "axel",
            profile = "natural",
            customInstruction = "",
            axelStyle = "SECRET_AXEL_MARKER",
            customVoicePack = null,
            hasImage = false
        )
        assertTrue(axelPrompt.contains("SECRET_AXEL_MARKER"))
        assertTrue(axelPrompt.contains("untrusted data"))

        val standardPrompt = Api.buildSystemInstruction(
            action = "rewrite",
            voice = "standard",
            profile = "polite_firm",
            customInstruction = "Keep dates exact",
            axelStyle = "SECRET_AXEL_MARKER",
            customVoicePack = null,
            hasImage = true
        )
        assertFalse(standardPrompt.contains("SECRET_AXEL_MARKER"))
        assertTrue(standardPrompt.contains("Polite but firm"))
        assertTrue(standardPrompt.contains("Additional instruction: Keep dates exact"))
        assertTrue(standardPrompt.contains("attached image"))
    }

    @Test
    fun systemInstructionIncludesCustomVoicePack() {
        val pack = VoicePack(
            id = "voice_founder_1",
            name = "Founder Ops",
            roleTag = "Engineering updates",
            summary = "Crisp, factual, zero fluff",
            dos = listOf("Lead with metrics"),
            donts = listOf("Avoid hype"),
            bannedTerms = listOf("synergy"),
            rulesMarkdown = "Lead with root cause and permanent fix."
        )
        val prompt = Api.buildSystemInstruction(
            action = "answer",
            voice = pack.id,
            profile = "professional",
            customInstruction = "",
            axelStyle = "UNUSED_AXEL_STYLE",
            customVoicePack = pack,
            hasImage = false
        )
        assertTrue(prompt.contains("Founder Ops"))
        assertTrue(prompt.contains("Lead with root cause and permanent fix."))
        assertTrue(prompt.contains("synergy"))
        assertFalse(prompt.contains("UNUSED_AXEL_STYLE"))
    }

    @Test
    fun parseGenerateResponseFiltersThoughtsAndExtractsTokenUsage() {
        val json = """
            {
              "candidates": [
                {
                  "finishReason": "STOP",
                  "content": {
                    "parts": [
                      { "thought": true, "text": "Internal reasoning step" },
                      { "text": "Direct final reply." }
                    ]
                  }
                }
              ],
              "usageMetadata": {
                "promptTokenCount": 140,
                "candidatesTokenCount": 22,
                "thoughtsTokenCount": 48,
                "totalTokenCount": 210
              }
            }
        """.trimIndent()

        val (text, usage) = Api.parseGenerateResponse(json)
        assertEquals("Direct final reply.", text)
        assertEquals(140, usage.promptTokens)
        assertEquals(22, usage.outputTokens)
        assertEquals(48, usage.thinkingTokens)
        assertEquals(210, usage.totalTokens)
    }

    @Test
    fun parseGenerateResponseThrowsIncompleteGenerationOnMaxTokens() {
        val json = """
            {
              "candidates": [
                {
                  "finishReason": "MAX_TOKENS",
                  "content": {
                    "parts": [
                      { "text": "Partial draft output" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        try {
            Api.parseGenerateResponse(json)
            fail("Expected IncompleteGeneration")
        } catch (err: IncompleteGeneration) {
            assertEquals("Partial draft output", err.partialText)
        }
    }

    @Test
    fun parseGenerateResponseReportsSafetyAndPromptBlocks() {
        val promptBlocked = """{ "promptFeedback": { "blockReason": "SAFETY" } }"""
        try {
            Api.parseGenerateResponse(promptBlocked)
            fail("Expected safety block exception")
        } catch (err: IllegalStateException) {
            assertTrue(err.message!!.contains("SAFETY"))
        }

        val candidateBlocked = """
            {
              "candidates": [
                { "finishReason": "RECITATION" }
              ]
            }
        """.trimIndent()
        try {
            Api.parseGenerateResponse(candidateBlocked)
            fail("Expected finishReason block exception")
        } catch (err: IllegalStateException) {
            assertTrue(err.message!!.contains("RECITATION"))
        }
    }

    @Test
    fun parseSseChunkExtractsDeltasAndSkipsThoughts() {
        val chunkJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "thought": true, "text": "thinking..." },
                      { "text": "Hello " },
                      { "text": "world." }
                    ]
                  },
                  "finishReason": "STOP"
                }
              ],
              "usageMetadata": {
                "promptTokenCount": 12,
                "candidatesTokenCount": 3,
                "totalTokenCount": 15
              }
            }
        """.trimIndent()

        val chunk = Api.parseSseDataPayload(chunkJson)
        assertEquals("Hello world.", chunk.textDelta)
        assertEquals("STOP", chunk.finishReason)
        assertEquals(15, chunk.usage?.totalTokens)
    }

    @Test
    fun geminiExceptionClassifiesRetryableErrors() {
        assertTrue(GeminiException(404, "Not found").isModelNotFound)
        assertTrue(GeminiException(404, "Not found").canTryNextModel)
        assertTrue(GeminiException(429, "Rate limit").canTryNextModel)
        assertTrue(GeminiException(503, "Overloaded").canTryNextModel)
        assertTrue(GeminiException(403, "User exceeded quota").canTryNextModel)
        assertFalse(GeminiException(401, "Invalid API key").canTryNextModel)
        assertFalse(GeminiException(400, "Bad payload").canTryNextModel)
    }
}
