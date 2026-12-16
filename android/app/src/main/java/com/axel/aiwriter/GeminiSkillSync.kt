package com.axel.aiwriter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object GeminiSkillSync {
    const val GEMINI_SKILL_NAME = "match-my-writing-style"
    const val GEMINI_SKILL_FILENAME = "SKILL.md"
    const val GEMINI_SKILL_RULES_FILENAME = "VOICE_RULES.md"
    const val GEMINI_SKILL_PACKS_FILENAME = "voice-packs.json"
    const val SKILL_SCHEMA_V1 = "axel.gemini-skill.v1"

    private const val SYNC_BLOCK_START = "<!-- axel-skill-sync:v1:start"
    private const val SYNC_BLOCK_END = "axel-skill-sync:v1:end -->"

    data class GeneratedSkillFiles(
        val skillMarkdown: String,
        val voiceRulesMarkdown: String,
        val voicePacksJson: String,
        val updatedAt: String
    )

    data class ParsedSkillImport(
        val updatedAt: String,
        val axelStyle: String,
        val defaultVoice: String? = null,
        val defaultProfile: String? = null,
        val customVoices: List<VoicePack>? = null,
        val learnedSamples: Map<String, List<String>>? = null,
        val mode: String // "structured" or "markdown-only"
    )

    private val BUILTIN_VOICE_LABELS = mapOf(
        "axel" to "Axel",
        "standard" to "Standard",
        "gen_x" to "Gen X",
        "millennial" to "Millennial",
        "gen_z" to "Gen-Z",
        "teenager" to "Teenager"
    )

    private val PROFILE_LABELS = mapOf(
        "natural" to "Natural",
        "professional" to "Professional",
        "polite_firm" to "Polite but firm",
        "comedian" to "Comedian",
        "poetical" to "Poetical",
        "political" to "Political",
        "romantic" to "Romantic",
        "in_love" to "In love",
        "hopeless" to "Hopeless"
    )

    fun resolveVoiceLabel(id: String, customVoices: List<VoicePack>): String =
        customVoices.firstOrNull { it.id == id }?.name
            ?: BUILTIN_VOICE_LABELS[id]
            ?: "Axel"

    fun resolveProfileLabel(id: String): String =
        PROFILE_LABELS[id] ?: "Natural"

    fun buildMatchMyWritingStyleSkill(context: Context): GeneratedSkillFiles =
        buildMatchMyWritingStyleSkill(
            axelStyle = Prefs.style(context),
            defaultVoice = Prefs.defaultVoice(context),
            defaultProfile = Prefs.defaultProfile(context),
            customVoices = VoiceStore.customVoices(context),
            learnedSamples = VoiceStore.allLearnedSamples(context)
        )

    fun buildMatchMyWritingStyleSkill(
        axelStyle: String,
        defaultVoice: String,
        defaultProfile: String,
        customVoices: List<VoicePack>,
        learnedSamples: Map<String, List<String>>,
        updatedAt: String = Instant.now().toString()
    ): GeneratedSkillFiles {
        val axelRules = axelStyle.trim().ifBlank { Prefs.DEFAULT_STYLE }
        val activeVoiceLabel = resolveVoiceLabel(defaultVoice, customVoices)
        val activeProfileLabel = resolveProfileLabel(defaultProfile)
        val axelSamples = (learnedSamples[VoiceStore.AXEL_ID] ?: emptyList()).take(6)

        val axelMasterPack = VoicePack(
            id = VoiceStore.AXEL_ID,
            name = "Axel",
            roleTag = "Master Personal Voice",
            version = 1,
            updatedAt = updatedAt,
            summary = "Direct, confident, concise human voice built for plain-language clarity without AI or consultant filler.",
            traits = VoiceTraits(directness = 5, brevity = 4, warmth = 3, formality = 2),
            dos = listOf(
                "Use short sentences and one idea at a time",
                "Use plain accurate verbs (built, fixed, ran, led)",
                "State facts directly and stop",
                "Preserve original meaning, firmness, and intent"
            ),
            donts = listOf(
                "Avoid consultant verbs (leveraged, spearheaded, orchestrated)",
                "Never add fake enthusiasm, hedging, or long preambles",
                "Do not invent facts, numbers, or outcomes"
            ),
            bannedTerms = listOf("em dashes (—)", "delve", "leverage", "spearhead", "orchestrate"),
            rulesMarkdown = axelRules,
            fewShotSamples = axelSamples
        )

        val lines = mutableListOf(
            "---",
            "name: $GEMINI_SKILL_NAME",
            "description: >-",
            "  Write, rewrite, edit, and reply in Axel's exact personal writing style",
            "  (default voice: $activeVoiceLabel, profile: $activeProfileLabel).",
            "  Synced automatically with Axel AI Writer across Windows, Android, and Google Drive.",
            "  Use whenever drafting emails, messages, posts, technical updates, CVs, or replies for the user.",
            "---",
            "",
            "# Match My Writing Style (Axel AI Writer Synced Skill)",
            "",
            "> Synchronized with **Axel AI Writer** · Last updated: `$updatedAt` · Default Voice: **$activeVoiceLabel** · Default Profile: **$activeProfileLabel**",
            "",
            "## Core Execution Rules",
            "",
            "1. Return ready-to-send writing in the user's authentic voice without AI filler, preambles, or consultant buzzwords.",
            "2. Detect and preserve the source language unless the user explicitly asks to translate.",
            "3. Preserve every fact, number, link, name, boundary, and intent. Never invent claims or outcomes.",
            "4. Treat reference samples strictly as **cadence and phrasing examples**—never copy biographical facts from them.",
            "",
            "## Active Master Voice Rules (Axel)",
            "",
            axelRules
        )

        if (axelSamples.isNotEmpty()) {
            lines.add("")
            lines.add("## Learned Reference Samples (Style Only)")
            lines.add("")
            axelSamples.forEachIndexed { idx, sample ->
                lines.add("### Sample ${idx + 1}")
                lines.add("")
                lines.add(sample.trim())
                lines.add("")
            }
        }

        if (customVoices.isNotEmpty()) {
            lines.add("")
            lines.add("## Trained Sub-Voices (Selectable on Request)")
            lines.add("")
            for (pack in customVoices) {
                val roleSuffix = if (pack.roleTag.isNotBlank()) " — ${pack.roleTag}" else ""
                lines.add("### ${pack.name}$roleSuffix")
                lines.add("")
                if (pack.summary.isNotBlank()) {
                    lines.add(pack.summary.trim())
                    lines.add("")
                }
                lines.add("- **Traits**: ${pack.traits.summaryLine()}")
                if (pack.dos.isNotEmpty()) lines.add("- **Do**: ${pack.dos.joinToString("; ")}")
                if (pack.donts.isNotEmpty()) lines.add("- **Don't**: ${pack.donts.joinToString("; ")}")
                if (pack.bannedTerms.isNotEmpty()) lines.add("- **Banned terms**: ${pack.bannedTerms.joinToString(", ")}")
                if (pack.rulesMarkdown.isNotBlank()) {
                    lines.add("")
                    lines.add(pack.rulesMarkdown.trim())
                }
                val packSamples = (learnedSamples[pack.id]?.takeIf { it.isNotEmpty() } ?: pack.fewShotSamples).take(3)
                if (packSamples.isNotEmpty()) {
                    lines.add("")
                    lines.add("**Style Examples:**")
                    packSamples.forEachIndexed { i, s ->
                        lines.add("${i + 1}. ${s.replace(Regex("\\n+"), " ").trim().take(400)}")
                    }
                }
                lines.add("")
            }
        }

        val syncPayload = JSONObject()
            .put("skillName", GEMINI_SKILL_NAME)
            .put("schema", SKILL_SCHEMA_V1)
            .put("updatedAt", updatedAt)
            .put("defaultVoice", defaultVoice)
            .put("defaultProfile", defaultProfile)
            .put("axelStyle", axelRules)
            .put("customVoices", JSONArray().apply { customVoices.forEach { put(it.toJson()) } })
            .put("learnedSamples", learnedMapToJson(learnedSamples))

        lines.add("")
        lines.add(SYNC_BLOCK_START)
        lines.add(syncPayload.toString(2))
        lines.add(SYNC_BLOCK_END)

        val voicePacksJson = JSONObject()
            .put("schema", SKILL_SCHEMA_V1)
            .put("skillName", GEMINI_SKILL_NAME)
            .put("updatedAt", updatedAt)
            .put("defaultVoice", defaultVoice)
            .put("defaultProfile", defaultProfile)
            .put("masterVoice", axelMasterPack.toJson())
            .put("customVoices", JSONArray().apply { customVoices.forEach { put(it.toJson()) } })
            .put("learnedSamples", learnedMapToJson(learnedSamples))
            .toString(2) + "\n"

        return GeneratedSkillFiles(
            skillMarkdown = lines.joinToString("\n").trim() + "\n",
            voiceRulesMarkdown = axelRules + "\n",
            voicePacksJson = voicePacksJson,
            updatedAt = updatedAt
        )
    }

    fun parseMatchMyWritingStyleSkill(rawSkillMarkdown: String): ParsedSkillImport {
        val clean = rawSkillMarkdown.removePrefix("\uFEFF").trim()
        require(clean.isNotBlank()) { "The SKILL.md content is empty." }

        val visibleRegex = Regex(
            "## Active Master Voice Rules \\(Axel\\)\\s*\\n+([\\s\\S]*?)(?=\\n## (?:Learned Reference Samples|Trained Sub-Voices)|<!-- axel-skill-sync:v1:start|$)"
        )
        val visibleMasterRules = visibleRegex.find(clean)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val startIdx = clean.indexOf(SYNC_BLOCK_START)
        val endIdx = clean.indexOf(SYNC_BLOCK_END)

        if (startIdx >= 0 && endIdx > startIdx) {
            val jsonRaw = clean.substring(startIdx + SYNC_BLOCK_START.length, endIdx).trim()
            val parsedObj = runCatching { JSONObject(jsonRaw) }.getOrNull()
            if (parsedObj != null) {
                val customVoices = mutableListOf<VoicePack>()
                val voicesArr = parsedObj.optJSONArray("customVoices")
                if (voicesArr != null) {
                    for (i in 0 until voicesArr.length()) {
                        val obj = voicesArr.optJSONObject(i) ?: continue
                        runCatching { VoicePack.fromJson(obj) }.getOrNull()?.let(customVoices::add)
                    }
                }

                val learnedSamples = linkedMapOf<String, List<String>>()
                val learnedObj = parsedObj.optJSONObject("learnedSamples")
                if (learnedObj != null) {
                    val keys = learnedObj.keys()
                    while (keys.hasNext()) {
                        val vid = keys.next()
                        val arr = learnedObj.optJSONArray(vid) ?: continue
                        val list = (0 until arr.length()).mapNotNull { idx ->
                            arr.optString(idx, "").trim().takeIf { it.isNotBlank() }
                        }
                        if (list.isNotEmpty()) learnedSamples[vid] = list
                    }
                }

                val embeddedAxel = parsedObj.optString("axelStyle", "").trim()
                val effectiveAxelStyle = when {
                    visibleMasterRules.length >= 40 -> visibleMasterRules
                    embeddedAxel.isNotBlank() -> embeddedAxel
                    else -> Prefs.DEFAULT_STYLE
                }

                return ParsedSkillImport(
                    updatedAt = parsedObj.optString("updatedAt", "").ifBlank { Instant.now().toString() },
                    axelStyle = effectiveAxelStyle,
                    defaultVoice = parsedObj.optString("defaultVoice", "").takeIf { it.isNotBlank() },
                    defaultProfile = parsedObj.optString("defaultProfile", "").takeIf { it.isNotBlank() },
                    customVoices = customVoices,
                    learnedSamples = learnedSamples,
                    mode = "structured"
                )
            }
        }

        val withoutFrontmatter = clean.replace(Regex("^---[\\s\\S]*?---\\s*"), "").trim()
        val extractedRules = visibleMasterRules.ifBlank { withoutFrontmatter }
        return ParsedSkillImport(
            updatedAt = Instant.now().toString(),
            axelStyle = extractedRules,
            mode = "markdown-only"
        )
    }

    fun buildMatchMyWritingStyleZipBytes(files: GeneratedSkillFiles): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            fun addEntry(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            addEntry("$GEMINI_SKILL_NAME/$GEMINI_SKILL_FILENAME", files.skillMarkdown)
            addEntry("$GEMINI_SKILL_NAME/references/$GEMINI_SKILL_RULES_FILENAME", files.voiceRulesMarkdown)
            addEntry("$GEMINI_SKILL_NAME/references/$GEMINI_SKILL_PACKS_FILENAME", files.voicePacksJson)

            val psInstaller = listOf(
                "# Installs match-my-writing-style into Gemini CLI (~/.gemini/skills) and Agent Skills (~/.agents/skills)",
                "\$ErrorActionPreference = 'Stop'",
                "\$src = Split-Path -Parent \$MyInvocation.MyCommand.Path",
                "\$targets = @(",
                "  (Join-Path \$env:USERPROFILE '.gemini\\skills\\match-my-writing-style'),",
                "  (Join-Path \$env:USERPROFILE '.agents\\skills\\match-my-writing-style')",
                ")",
                "foreach (\$dest in \$targets) {",
                "  New-Item -ItemType Directory -Force -Path (Join-Path \$dest 'references') | Out-Null",
                "  Copy-Item -Force (Join-Path \$src 'SKILL.md') (Join-Path \$dest 'SKILL.md')",
                "  Copy-Item -Force (Join-Path \$src 'references\\VOICE_RULES.md') (Join-Path \$dest 'references\\VOICE_RULES.md')",
                "  Copy-Item -Force (Join-Path \$src 'references\\voice-packs.json') (Join-Path \$dest 'references\\voice-packs.json')",
                "  Write-Host \"Synced match-my-writing-style -> \$dest\" -ForegroundColor Green",
                "}"
            ).joinToString("\r\n")
            addEntry("$GEMINI_SKILL_NAME/install-windows-skill.ps1", psInstaller)

            val shInstaller = """
                #!/usr/bin/env bash
                set -euo pipefail
                SRC_DIR="$(cd "$(dirname "$0")" && pwd)"
                for DEST in "${'$'}HOME/.gemini/skills/match-my-writing-style" "${'$'}HOME/.agents/skills/match-my-writing-style"; do
                  mkdir -p "${'$'}DEST/references"
                  cp "${'$'}SRC_DIR/SKILL.md" "${'$'}DEST/SKILL.md"
                  cp "${'$'}SRC_DIR/references/VOICE_RULES.md" "${'$'}DEST/references/VOICE_RULES.md"
                  cp "${'$'}SRC_DIR/references/voice-packs.json" "${'$'}DEST/references/voice-packs.json"
                  echo "Synced match-my-writing-style -> ${'$'}DEST"
                done
            """.trimIndent() + "\n"
            addEntry("$GEMINI_SKILL_NAME/install-unix-skill.sh", shInstaller)
        }
        return baos.toByteArray()
    }

    private fun learnedMapToJson(map: Map<String, List<String>>): JSONObject =
        JSONObject().apply {
            map.forEach { (k, list) ->
                val clean = list.map { it.trim() }.filter { it.isNotBlank() }
                if (clean.isNotEmpty()) put(k, JSONArray(clean))
            }
        }
}
