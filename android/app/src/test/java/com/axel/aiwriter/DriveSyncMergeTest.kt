package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSyncMergeTest {

    private fun pack(id: String, name: String, updatedAt: String) = VoicePack(
        id = id,
        name = name,
        roleTag = "Custom",
        version = 1,
        updatedAt = updatedAt,
        summary = "Summary for $name",
        traits = VoiceTraits(directness = 4, brevity = 4, warmth = 3, formality = 2),
        dos = listOf("Be concrete"),
        donts = listOf("No fluff"),
        bannedTerms = listOf("delve"),
        rulesMarkdown = "Rules for $name",
        fewShotSamples = listOf("Sample sentence for $name")
    )

    @Test
    fun mergeRemoteWithLocalRespectsTimestampsDeletionsAndValidModels() {
        val lastSynced = "2026-12-15T12:00:00Z"

        val localKeepNewer = pack("shared_local_newer", "Local Newer Name", "2026-12-16T08:00:00Z")
        val remoteOlderSameId = pack("shared_local_newer", "Remote Stale Name", "2026-12-15T15:00:00Z")

        val localOlderSameId = pack("shared_remote_newer", "Local Stale Name", "2026-12-15T14:00:00Z")
        val remoteNewerSameId = pack("shared_remote_newer", "Remote Fresh Name", "2026-12-16T09:00:00Z")

        val localAddedAfterSync = pack("local_new", "Brand New Local", "2026-12-16T10:00:00Z")
        val localDeletedRemotely = pack("deleted_on_windows", "Old Before Sync", "2026-12-15T06:00:00Z")
        val remoteAdded = pack("remote_new", "Windows Created Voice", "2026-12-16T07:00:00Z")

        val remoteSettings = DriveSync.SyncSettings(
            textModel = "gemini-3-flash-preview",
            screenshotModel = "invalid-model-xyz",
            defaultVoice = "shared_remote_newer",
            defaultProfile = "professional",
            rememberLastStyle = true,
            lastVoice = "shared_remote_newer",
            lastProfile = "professional",
            axelStyle = "Direct plain language only.",
            autoGenerateOnSelection = false
        )
        val localSettings = DriveSync.SyncSettings(
            textModel = "auto",
            screenshotModel = "gemini-2.5-flash",
            defaultVoice = VoiceStore.AXEL_ID,
            defaultProfile = "natural",
            rememberLastStyle = true,
            lastVoice = VoiceStore.AXEL_ID,
            lastProfile = "natural",
            axelStyle = "Old local rules",
            autoGenerateOnSelection = true
        )

        val remoteLearned = mapOf(
            "axel" to listOf("r1", "r2", "r3", "r4", "r5", "shared")
        )
        val localLearned = mapOf(
            "axel" to listOf("shared", "l1", "l2", "l3", "l4")
        )

        val merged = DriveSync.mergeRemoteWithLocal(
            remoteSettings = remoteSettings,
            remoteVoices = listOf(remoteOlderSameId, remoteNewerSameId, remoteAdded),
            remoteLearned = remoteLearned,
            localSettings = localSettings,
            localVoices = listOf(localKeepNewer, localOlderSameId, localAddedAfterSync, localDeletedRemotely),
            localLearned = localLearned,
            lastSyncedAt = lastSynced
        )

        assertTrue(merged.hasLocalNewerAdditions)

        val byId = merged.customVoices.associateBy { it.id }
        assertEquals("Local Newer Name", byId["shared_local_newer"]?.name)
        assertEquals("Remote Fresh Name", byId["shared_remote_newer"]?.name)
        assertEquals("Brand New Local", byId["local_new"]?.name)
        assertEquals("Windows Created Voice", byId["remote_new"]?.name)
        assertFalse(byId.containsKey("deleted_on_windows"))

        // Capped at 8 distinct learned samples
        val axelSamples = merged.learnedSamples["axel"]!!
        assertEquals(8, axelSamples.size)
        assertEquals(listOf("r1", "r2", "r3", "r4", "r5", "shared", "l1", "l2"), axelSamples)

        // Valid remote model kept; invalid remote screenshotModel falls back to localSettings
        assertEquals("gemini-3-flash-preview", merged.settings.textModel)
        assertEquals("gemini-2.5-flash", merged.settings.screenshotModel)
        assertEquals("Direct plain language only.", merged.settings.axelStyle)
        assertFalse(merged.settings.autoGenerateOnSelection)
    }
}
