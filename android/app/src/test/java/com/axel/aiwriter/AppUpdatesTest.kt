package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatesTest {
    @Test
    fun comparesStandardSemanticVersions() {
        assertTrue(AppUpdates.compareVersions("2.0.0", "1.8.0") > 0)
        assertTrue(AppUpdates.compareVersions("1.8.0", "1.7.1") > 0)
        assertTrue(AppUpdates.compareVersions("1.7.1", "1.8.0") < 0)
        assertEquals(0, AppUpdates.compareVersions("1.8.0", "1.8.0"))
    }

    @Test
    fun handlesLeadingVPrefixAndBuildMetadata() {
        assertEquals(0, AppUpdates.compareVersions("v1.8.0+29", "1.8.0"))
        assertTrue(AppUpdates.compareVersions("V2.0.0", "v1.9.9") > 0)
    }

    @Test
    fun handlesDifferentSegmentLengths() {
        assertEquals(0, AppUpdates.compareVersions("1.8", "1.8.0"))
        assertTrue(AppUpdates.compareVersions("1.8.0.1", "1.8.0") > 0)
    }

    @Test
    fun ranksStableReleaseAbovePrerelease() {
        assertTrue(AppUpdates.compareVersions("1.8.0", "1.8.0-rc1") > 0)
        assertTrue(AppUpdates.compareVersions("1.8.0-rc1", "1.8.0") < 0)
        assertTrue(AppUpdates.compareVersions("1.8.0-rc2", "1.8.0-rc1") > 0)
        assertTrue(AppUpdates.compareVersions("1.8.0-rc1", "1.7.1") > 0)
    }
}
