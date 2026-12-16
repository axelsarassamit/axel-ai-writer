package com.axel.aiwriter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

object DriveSync {
    const val DRIVE_SYNC_SCHEMA_V1 = "axel.drive-sync.v1"
    const val DRIVE_FOLDER_NAME = "Axel AI Writer"
    const val DRIVE_SETTINGS_FILENAME = "axel-ai-writer-settings.json"
    const val DRIVE_SKILL_FOLDER_NAME = GeminiSkillSync.GEMINI_SKILL_NAME

    data class SyncSettings(
        val textModel: String = Prefs.AUTO_MODEL,
        val screenshotModel: String = Prefs.AUTO_MODEL,
        val defaultVoice: String = VoiceStore.AXEL_ID,
        val defaultProfile: String = "natural",
        val rememberLastStyle: Boolean = true,
        val lastVoice: String = VoiceStore.AXEL_ID,
        val lastProfile: String = "natural",
        val axelStyle: String = Prefs.DEFAULT_STYLE,
        val autoGenerateOnSelection: Boolean = true
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("textModel", textModel)
            .put("screenshotModel", screenshotModel)
            .put("defaultVoice", defaultVoice)
            .put("defaultProfile", defaultProfile)
            .put("rememberLastStyle", rememberLastStyle)
            .put("lastVoice", lastVoice)
            .put("lastProfile", lastProfile)
            .put("axelStyle", axelStyle)
            .put("autoGenerateOnSelection", autoGenerateOnSelection)

        companion object {
            fun fromJson(obj: JSONObject?): SyncSettings {
                if (obj == null) return SyncSettings()
                val rawText = obj.optString("textModel", Prefs.AUTO_MODEL).trim()
                val rawImg = obj.optString("screenshotModel", Prefs.AUTO_MODEL).trim()
                val defVoice = obj.optString("defaultVoice", VoiceStore.AXEL_ID).ifBlank { VoiceStore.AXEL_ID }
                val defProfile = obj.optString("defaultProfile", "natural").ifBlank { "natural" }
                return SyncSettings(
                    textModel = if (Prefs.isValidModelId(rawText)) rawText else Prefs.AUTO_MODEL,
                    screenshotModel = if (Prefs.isValidModelId(rawImg)) rawImg else Prefs.AUTO_MODEL,
                    defaultVoice = defVoice,
                    defaultProfile = defProfile,
                    rememberLastStyle = obj.optBoolean("rememberLastStyle", true),
                    lastVoice = obj.optString("lastVoice", defVoice).ifBlank { defVoice },
                    lastProfile = obj.optString("lastProfile", defProfile).ifBlank { defProfile },
                    axelStyle = obj.optString("axelStyle", "").trim().ifBlank { Prefs.DEFAULT_STYLE },
                    autoGenerateOnSelection = obj.optBoolean("autoGenerateOnSelection", true)
                )
            }
        }
    }

    data class DriveBundle(
        val schema: String = DRIVE_SYNC_SCHEMA_V1,
        val updatedAt: String = Instant.now().toString(),
        val updatedBy: String = "android",
        val settings: SyncSettings,
        val customVoices: List<VoicePack>,
        val learnedSamples: Map<String, List<String>>
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("schema", DRIVE_SYNC_SCHEMA_V1)
            .put("updatedAt", updatedAt)
            .put("updatedBy", updatedBy)
            .put("settings", settings.toJson())
            .put("customVoices", JSONArray().apply { customVoices.forEach { put(it.toJson()) } })
            .put("learnedSamples", JSONObject().apply {
                learnedSamples.forEach { (k, v) -> put(k, JSONArray(v)) }
            })

        companion object {
            fun normalize(obj: JSONObject): DriveBundle {
                val settings = SyncSettings.fromJson(obj.optJSONObject("settings"))
                val voices = mutableListOf<VoicePack>()
                val voicesArr = obj.optJSONArray("customVoices")
                if (voicesArr != null) {
                    for (i in 0 until voicesArr.length()) {
                        val entry = voicesArr.optJSONObject(i) ?: continue
                        runCatching { VoicePack.fromJson(entry) }.getOrNull()?.let(voices::add)
                    }
                }
                val learned = linkedMapOf<String, List<String>>()
                val learnedObj = obj.optJSONObject("learnedSamples")
                if (learnedObj != null) {
                    val keys = learnedObj.keys()
                    while (keys.hasNext()) {
                        val vid = keys.next()
                        val arr = learnedObj.optJSONArray(vid) ?: continue
                        val list = (0 until arr.length()).mapNotNull { idx ->
                            arr.optString(idx, "").trim().takeIf { it.isNotBlank() }
                        }
                        if (list.isNotEmpty()) learned[vid] = list
                    }
                }
                return DriveBundle(
                    schema = DRIVE_SYNC_SCHEMA_V1,
                    updatedAt = obj.optString("updatedAt", "").ifBlank { Instant.now().toString() },
                    updatedBy = obj.optString("updatedBy", "windows-web").ifBlank { "windows-web" },
                    settings = settings,
                    customVoices = voices,
                    learnedSamples = learned
                )
            }
        }
    }

    data class MergeResult(
        val settings: SyncSettings,
        val customVoices: List<VoicePack>,
        val learnedSamples: Map<String, List<String>>,
        val hasLocalNewerAdditions: Boolean
    )

    data class PullResult(
        val found: Boolean,
        val mergedVoicesCount: Int,
        val learnedSamplesCount: Int,
        val hasLocalNewerAdditions: Boolean,
        val sourceModifiedAt: String?,
        val updatedBy: String?
    )

    data class PushResult(
        val fileId: String,
        val modifiedTime: String,
        val voiceCount: Int
    )

    private fun parseEpochMs(iso: String?): Long {
        if (iso.isNullOrBlank()) return 0L
        return runCatching { Instant.parse(iso.trim()).toEpochMilli() }.getOrDefault(0L)
    }

    fun mergeRemoteWithLocal(
        remoteSettings: SyncSettings,
        remoteVoices: List<VoicePack>,
        remoteLearned: Map<String, List<String>>,
        localSettings: SyncSettings,
        localVoices: List<VoicePack>,
        localLearned: Map<String, List<String>>,
        lastSyncedAt: String?
    ): MergeResult {
        val lastSyncMs = parseEpochMs(lastSyncedAt)
        var hasLocalNewer = false

        val remoteById = remoteVoices.associateBy { it.id }
        val handled = hashSetOf<String>()
        val mergedVoices = mutableListOf<VoicePack>()

        for (lv in localVoices) {
            handled.add(lv.id)
            val rv = remoteById[lv.id]
            if (rv != null) {
                val localMs = parseEpochMs(lv.updatedAt)
                val remoteMs = parseEpochMs(rv.updatedAt)
                if (localMs > remoteMs) {
                    mergedVoices.add(lv)
                    hasLocalNewer = true
                } else {
                    mergedVoices.add(rv)
                }
            } else {
                val localMs = parseEpochMs(lv.updatedAt)
                if (lastSyncedAt.isNullOrBlank() || localMs > lastSyncMs) {
                    mergedVoices.add(lv)
                    hasLocalNewer = true
                }
            }
        }

        for (rv in remoteVoices) {
            if (rv.id !in handled) {
                mergedVoices.add(rv)
            }
        }

        mergedVoices.sortByDescending { parseEpochMs(it.updatedAt) }

        val mergedLearned = linkedMapOf<String, List<String>>()
        val allIds = (remoteLearned.keys + localLearned.keys).toSet()
        for (vid in allIds) {
            val rList = remoteLearned[vid].orEmpty()
            val lList = localLearned[vid].orEmpty()
            val combined = (rList + lList).map { it.trim() }.filter { it.isNotBlank() }.distinct().take(8)
            if (combined.isNotEmpty()) {
                mergedLearned[vid] = combined
                if (combined.size > rList.size || lList.any { it !in rList }) {
                    hasLocalNewer = true
                }
            }
        }

        val resolvedSettings = remoteSettings.copy(
            textModel = if (Prefs.isValidModelId(remoteSettings.textModel)) remoteSettings.textModel else localSettings.textModel,
            screenshotModel = if (Prefs.isValidModelId(remoteSettings.screenshotModel)) remoteSettings.screenshotModel else localSettings.screenshotModel
        )

        return MergeResult(
            settings = resolvedSettings,
            customVoices = mergedVoices,
            learnedSamples = mergedLearned,
            hasLocalNewerAdditions = hasLocalNewer
        )
    }

    fun localSettingsSnapshot(context: Context): SyncSettings = SyncSettings(
        textModel = Prefs.textModel(context),
        screenshotModel = Prefs.screenshotModel(context),
        defaultVoice = Prefs.defaultVoice(context),
        defaultProfile = Prefs.defaultProfile(context),
        rememberLastStyle = Prefs.rememberLastStyle(context),
        lastVoice = Prefs.lastVoice(context),
        lastProfile = Prefs.lastProfile(context),
        axelStyle = Prefs.style(context),
        autoGenerateOnSelection = Prefs.autoGenerateOnSelection(context)
    )

    fun applyMergedState(context: Context, merged: MergeResult, syncTimestamp: String) {
        Prefs.saveSyncSettings(
            context = context,
            textModel = merged.settings.textModel,
            screenshotModel = merged.settings.screenshotModel,
            style = merged.settings.axelStyle,
            defaultVoice = merged.settings.defaultVoice,
            defaultProfile = merged.settings.defaultProfile,
            rememberLastStyle = merged.settings.rememberLastStyle,
            lastVoice = merged.settings.lastVoice,
            lastProfile = merged.settings.lastProfile,
            autoGenerateOnSelection = merged.settings.autoGenerateOnSelection
        )
        VoiceStore.replaceAllVoices(context, merged.customVoices)
        VoiceStore.replaceAllLearnedSamples(context, merged.learnedSamples)
        Prefs.saveLastDriveSyncedAt(context, syncTimestamp)
    }

    fun pullAndMergeFromDrive(context: Context): PullResult {
        val accessToken = GoogleAuth.getValidAccessToken(context)
        val rootFolderId = findFolder(accessToken, parentId = null, name = DRIVE_FOLDER_NAME)
        val settingsMeta = (rootFolderId?.let { findFile(accessToken, it, DRIVE_SETTINGS_FILENAME) })
            ?: findFile(accessToken, null, DRIVE_SETTINGS_FILENAME)

        val skillFolderId = rootFolderId?.let { findFolder(accessToken, it, DRIVE_SKILL_FOLDER_NAME) }
        val skillMeta = skillFolderId?.let { findFile(accessToken, it, GeminiSkillSync.GEMINI_SKILL_FILENAME) }

        val localSettings = localSettingsSnapshot(context)
        val localVoices = VoiceStore.customVoices(context)
        val localLearned = VoiceStore.allLearnedSamples(context)
        val lastSyncedAt = Prefs.lastDriveSyncedAt(context)

        if (settingsMeta == null && skillMeta == null) {
            return PullResult(
                found = false,
                mergedVoicesCount = localVoices.size,
                learnedSamplesCount = localLearned.values.sumOf { it.size },
                hasLocalNewerAdditions = localVoices.isNotEmpty() || localLearned.isNotEmpty(),
                sourceModifiedAt = null,
                updatedBy = null
            )
        }

        var remoteBundle: DriveBundle? = null
        if (settingsMeta != null) {
            val content = downloadTextFile(accessToken, settingsMeta.first)
            val json = JSONObject(content)
            remoteBundle = DriveBundle.normalize(json)
        }

        val settingsMs = parseEpochMs(settingsMeta?.second ?: remoteBundle?.updatedAt)
        val skillMs = parseEpochMs(skillMeta?.second)

        val effectiveRemoteSettings: SyncSettings
        val effectiveRemoteVoices: List<VoicePack>
        val effectiveRemoteLearned: Map<String, List<String>>
        var sourceUpdatedBy: String? = remoteBundle?.updatedBy
        val sourceModifiedAt: String?

        if (skillMeta != null && (remoteBundle == null || skillMs > settingsMs + 5000L)) {
            val skillRaw = downloadTextFile(accessToken, skillMeta.first)
            val parsedSkill = GeminiSkillSync.parseMatchMyWritingStyleSkill(skillRaw)
            val baseSettings = remoteBundle?.settings ?: localSettings
            effectiveRemoteSettings = baseSettings.copy(
                axelStyle = parsedSkill.axelStyle.ifBlank { baseSettings.axelStyle },
                defaultVoice = parsedSkill.defaultVoice ?: baseSettings.defaultVoice,
                defaultProfile = parsedSkill.defaultProfile ?: baseSettings.defaultProfile
            )
            effectiveRemoteVoices = parsedSkill.customVoices ?: remoteBundle?.customVoices ?: localVoices
            effectiveRemoteLearned = parsedSkill.learnedSamples ?: remoteBundle?.learnedSamples ?: localLearned
            sourceUpdatedBy = "match-my-writing-style/SKILL.md"
            sourceModifiedAt = skillMeta.second ?: parsedSkill.updatedAt
        } else {
            val rb = remoteBundle!!
            effectiveRemoteSettings = rb.settings
            effectiveRemoteVoices = rb.customVoices
            effectiveRemoteLearned = rb.learnedSamples
            sourceModifiedAt = settingsMeta?.second ?: rb.updatedAt
        }

        val merged = mergeRemoteWithLocal(
            remoteSettings = effectiveRemoteSettings,
            remoteVoices = effectiveRemoteVoices,
            remoteLearned = effectiveRemoteLearned,
            localSettings = localSettings,
            localVoices = localVoices,
            localLearned = localLearned,
            lastSyncedAt = lastSyncedAt
        )
        applyMergedState(context, merged, Instant.now().toString())

        return PullResult(
            found = true,
            mergedVoicesCount = merged.customVoices.size,
            learnedSamplesCount = merged.learnedSamples.values.sumOf { it.size },
            hasLocalNewerAdditions = merged.hasLocalNewerAdditions,
            sourceModifiedAt = sourceModifiedAt,
            updatedBy = sourceUpdatedBy
        )
    }

    fun pushToDrive(context: Context): PushResult {
        val accessToken = GoogleAuth.getValidAccessToken(context)
        val rootFolderId = findFolder(accessToken, null, DRIVE_FOLDER_NAME)
            ?: createFolder(accessToken, null, DRIVE_FOLDER_NAME)
        val existingSettings = findFile(accessToken, rootFolderId, DRIVE_SETTINGS_FILENAME)
            ?: findFile(accessToken, null, DRIVE_SETTINGS_FILENAME)

        val now = Instant.now().toString()
        val settings = localSettingsSnapshot(context)
        val voices = VoiceStore.customVoices(context)
        val learned = VoiceStore.allLearnedSamples(context)

        val bundle = DriveBundle(
            schema = DRIVE_SYNC_SCHEMA_V1,
            updatedAt = now,
            updatedBy = "android",
            settings = settings,
            customVoices = voices,
            learnedSamples = learned
        )
        val savedSettings = upsertTextFile(
            accessToken = accessToken,
            existingFileId = existingSettings?.first,
            parentFolderId = rootFolderId,
            fileName = DRIVE_SETTINGS_FILENAME,
            mimeType = "application/json",
            content = bundle.toJson().toString(2),
            description = "Shared settings, custom Voice Packs, and writing rules for Axel AI Writer (Windows & Android)."
        )

        val skillFolderId = findFolder(accessToken, rootFolderId, DRIVE_SKILL_FOLDER_NAME)
            ?: createFolder(accessToken, rootFolderId, DRIVE_SKILL_FOLDER_NAME)
        val skillFiles = GeminiSkillSync.buildMatchMyWritingStyleSkill(
            axelStyle = settings.axelStyle,
            defaultVoice = settings.defaultVoice,
            defaultProfile = settings.defaultProfile,
            customVoices = voices,
            learnedSamples = learned,
            updatedAt = now
        )

        upsertTextFile(
            accessToken = accessToken,
            existingFileId = findFile(accessToken, skillFolderId, GeminiSkillSync.GEMINI_SKILL_FILENAME)?.first,
            parentFolderId = skillFolderId,
            fileName = GeminiSkillSync.GEMINI_SKILL_FILENAME,
            mimeType = "text/markdown",
            content = skillFiles.skillMarkdown,
            description = "Gemini skill match-my-writing-style synced with Axel AI Writer."
        )
        upsertTextFile(
            accessToken = accessToken,
            existingFileId = findFile(accessToken, skillFolderId, GeminiSkillSync.GEMINI_SKILL_RULES_FILENAME)?.first,
            parentFolderId = skillFolderId,
            fileName = GeminiSkillSync.GEMINI_SKILL_RULES_FILENAME,
            mimeType = "text/markdown",
            content = skillFiles.voiceRulesMarkdown,
            description = "Axel Master Voice Rules mirrored from Axel AI Writer."
        )
        upsertTextFile(
            accessToken = accessToken,
            existingFileId = findFile(accessToken, skillFolderId, GeminiSkillSync.GEMINI_SKILL_PACKS_FILENAME)?.first,
            parentFolderId = skillFolderId,
            fileName = GeminiSkillSync.GEMINI_SKILL_PACKS_FILENAME,
            mimeType = "application/json",
            content = skillFiles.voicePacksJson,
            description = "Structured Voice Packs for match-my-writing-style."
        )

        Prefs.saveLastDriveSyncedAt(context, savedSettings.second)
        return PushResult(
            fileId = savedSettings.first,
            modifiedTime = savedSettings.second,
            voiceCount = voices.size
        )
    }

    private fun driveRequest(
        url: String,
        accessToken: String,
        method: String = "GET",
        contentType: String? = null,
        body: ByteArray? = null
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            if (body != null) doOutput = true
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            if (code == 401) throw DriveAuthException()
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code !in 200..299) {
                val parsedMsg = runCatching {
                    JSONObject(text).optJSONObject("error")?.optString("message", "")
                }.getOrNull()?.takeIf { it.isNotBlank() }
                throw IllegalStateException(parsedMsg ?: "Google Drive request failed ($code)")
            }
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun findFolder(accessToken: String, parentId: String?, name: String): String? {
        val escaped = name.replace("'", "\\'")
        val parentClause = if (parentId != null) " and '$parentId' in parents" else ""
        val q = "name='$escaped'$parentClause and mimeType='application/vnd.google-apps.folder' and trashed=false"
        val url = "https://www.googleapis.com/drive/v3/files?q=${URLEncoder.encode(q, "UTF-8")}&fields=files(id,name)&spaces=drive&pageSize=5"
        val json = JSONObject(driveRequest(url, accessToken))
        return json.optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
    }

    private fun createFolder(accessToken: String, parentId: String?, name: String): String {
        val payload = JSONObject()
            .put("name", name)
            .put("mimeType", "application/vnd.google-apps.folder")
        if (parentId != null) payload.put("parents", JSONArray().put(parentId))
        val raw = driveRequest(
            url = "https://www.googleapis.com/drive/v3/files?fields=id",
            accessToken = accessToken,
            method = "POST",
            contentType = "application/json; charset=UTF-8",
            body = payload.toString().toByteArray(Charsets.UTF_8)
        )
        return JSONObject(raw).getString("id")
    }

    private fun findFile(accessToken: String, parentId: String?, name: String): Pair<String, String?>? {
        val escaped = name.replace("'", "\\'")
        val parentClause = if (parentId != null) " and '$parentId' in parents" else ""
        val q = "name='$escaped'$parentClause and trashed=false"
        val url = "https://www.googleapis.com/drive/v3/files?q=${URLEncoder.encode(q, "UTF-8")}&fields=files(id,name,modifiedTime)&orderBy=modifiedTime%20desc&spaces=drive&pageSize=5"
        val json = JSONObject(driveRequest(url, accessToken))
        val first = json.optJSONArray("files")?.optJSONObject(0) ?: return null
        val id = first.optString("id", "").trim()
        if (id.isBlank()) return null
        val mod = first.optString("modifiedTime", "").trim().takeIf { it.isNotBlank() }
        return id to mod
    }

    private fun downloadTextFile(accessToken: String, fileId: String): String {
        val encoded = URLEncoder.encode(fileId, "UTF-8")
        return driveRequest(
            url = "https://www.googleapis.com/drive/v3/files/$encoded?alt=media",
            accessToken = accessToken
        )
    }

    private fun upsertTextFile(
        accessToken: String,
        existingFileId: String?,
        parentFolderId: String,
        fileName: String,
        mimeType: String,
        content: String,
        description: String
    ): Pair<String, String> {
        if (!existingFileId.isNullOrBlank()) {
            val encoded = URLEncoder.encode(existingFileId, "UTF-8")
            val raw = driveRequest(
                url = "https://www.googleapis.com/upload/drive/v3/files/$encoded?uploadType=media&fields=id,modifiedTime",
                accessToken = accessToken,
                method = "PATCH",
                contentType = "$mimeType; charset=utf-8",
                body = content.toByteArray(Charsets.UTF_8)
            )
            val obj = JSONObject(raw)
            return (obj.optString("id", existingFileId).ifBlank { existingFileId }) to
                obj.optString("modifiedTime", Instant.now().toString()).ifBlank { Instant.now().toString() }
        }

        val boundary = "axel_drive_sync_${System.currentTimeMillis()}"
        val metadata = JSONObject()
            .put("name", fileName)
            .put("mimeType", mimeType)
            .put("parents", JSONArray().put(parentFolderId))
            .put("description", description)
            .toString()

        val multipart = buildString {
            append("--$boundary\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata)
            append("\r\n--$boundary\r\n")
            append("Content-Type: $mimeType; charset=UTF-8\r\n\r\n")
            append(content)
            append("\r\n--$boundary--")
        }

        val raw = driveRequest(
            url = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,modifiedTime",
            accessToken = accessToken,
            method = "POST",
            contentType = "multipart/related; boundary=$boundary",
            body = multipart.toByteArray(Charsets.UTF_8)
        )
        val obj = JSONObject(raw)
        return obj.getString("id") to obj.optString("modifiedTime", Instant.now().toString())
    }
}
