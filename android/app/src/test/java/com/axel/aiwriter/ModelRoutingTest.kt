package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRoutingTest {
    @Test
    fun fixedModelSelectionBypassesAutoChain() {
        val candidates = Prefs.computeModelCandidates(
            selectedModel = "gemini-2.5-flash",
            action = "rewrite",
            hasImage = false
        )
        assertEquals(listOf("gemini-2.5-flash"), candidates)
    }

    @Test
    fun prioritizesLastWorkingAndDiscoveredModelsWhileSkippingFresh404s() {
        val now = 1_000_000_000L
        val candidates = Prefs.computeModelCandidates(
            selectedModel = Prefs.AUTO_MODEL,
            action = "rewrite",
            hasImage = false,
            lastWorkingModel = "gemini-2.5-flash",
            discoveredModels = setOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-3.9-flash"),
            unavailableTimestamps = mapOf(
                "gemini-3.8-flash" to (now - 10_000L),
                "gemini-3.7-flash" to (now - Prefs.MODEL_404_TTL_MS - 1_000L)
            ),
            nowMs = now
        )

        assertEquals("gemini-2.5-flash", candidates.first())
        assertFalse(candidates.contains("gemini-3.8-flash"))
        assertTrue(candidates.contains("gemini-3.7-flash"))
        // Verified discovered models precede unverified catalog entries
        assertTrue(candidates.indexOf("gemini-2.5-pro") < candidates.indexOf("gemini-3.6-flash"))
        assertTrue(candidates.indexOf("gemini-3.9-flash") < candidates.indexOf("gemini-3.6-flash"))
    }

    @Test
    fun selfHealsWhenEveryCatalogModelIsInCooldown() {
        val now = 1_000_000_000L
        val allFailed = Prefs.TEXT_MODEL_OPTIONS
            .filter { it.id != Prefs.AUTO_MODEL }
            .associate { it.id to (now - 5_000L) }

        val candidates = Prefs.computeModelCandidates(
            selectedModel = Prefs.AUTO_MODEL,
            action = "rewrite",
            hasImage = false,
            unavailableTimestamps = allFailed,
            nowMs = now
        )

        assertTrue(candidates.isNotEmpty())
    }
}
