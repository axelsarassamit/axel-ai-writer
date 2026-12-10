# AI Plugin Integration & Voice Pack Specification

**Axel AI Writer v1.8.0** ships **Voice Studio**, turning personal writing examples into portable, reusable **Voice Packs** that external AI plugins, MCP assistants, and Android companion apps can consume directly.

---

## 1. Portable `axel.voice-pack.v1` JSON Schema

Exported `.axelvoice.json` files and Android Intent payloads use this canonical JSON format:

```json
{
  "schema": "axel.voice-pack.v1",
  "id": "voice_founder_ops_42190",
  "name": "Founder Ops",
  "roleTag": "Engineering updates & client replies",
  "version": 2,
  "updatedAt": "2026-12-10T15:30:00Z",
  "summary": "Direct, factual, calm voice focused on root causes and concrete numbers.",
  "traits": {
    "directness": 5,
    "brevity": 4,
    "warmth": 3,
    "formality": 2
  },
  "dos": [
    "Lead with the concrete outcome or root cause",
    "Use plain accurate verbs and exact numbers"
  ],
  "donts": [
    "Avoid consultant filler and hedging",
    "Never invent facts not present in the prompt"
  ],
  "bannedTerms": ["em dashes", "delve", "leverage", "orchestrate"],
  "rulesMarkdown": "## Core Cadence\nUse short sentences...",
  "fewShotSamples": [
    "TLS expired on edge-02 at 02:14 UTC. Automated renewal monitoring. Fixed permanently."
  ]
}
```

---

## 2. Export Formats for External AI Plugins

From **Voice Studio → Section 4 (AI Plugin Add-on & Exports)**, any trained voice (including **Axel**) can be exported in three plug-and-play formats:

1. **`.axelvoice.json` (`axel.voice-pack.v1`)**: Full structured representation for programmatic plugin ingestion, trait-aware routing, and re-importing back into Axel AI Writer.
2. **`SKILL.md`**: Pre-formatted Antigravity / agent skill file with YAML frontmatter (`name: voice-<slug>`, `description`) and strict fact-preservation guardrails—ready to drop into `.agents/skills/voice-<slug>/SKILL.md` or an upcoming AI plugin's skill directory.
3. **`VOICE_RULES.md`**: Standalone human-readable style guide compatible with system prompts, custom instructions, and agent rules (`GEMINI.md` / `AGENTS.md`).
4. **System Prompt Clipboard Export**: Copies a compact compiled `systemInstruction` string containing summary, trait dials, Do's/Don'ts, banned terms, detailed rules, and up to 3 truncated style-only samples.

---

## 3. Android Plugin Intent Bridge (IPC)

An external Android AI plugin app can launch **Voice Studio** directly to pick an existing voice or train a brand-new voice from text/drafts it sends over:

### Intent Actions
- `com.axel.aiwriter.action.PICK_VOICE` — Lets the user choose or tweak a voice and tap **Use this voice in plugin**.
- `com.axel.aiwriter.action.TRAIN_VOICE` — Opens Voice Studio directly in **+ New Voice** mode. Pass optional `Intent.EXTRA_TEXT` to pre-fill writing samples from your plugin.

### Result Extras (`RESULT_OK`)
When the user confirms selection, `VoiceStudioActivity` returns:

| Extra Key | Type | Description |
| :--- | :--- | :--- |
| `com.axel.aiwriter.extra.VOICE_ID` | `String` | Stable voice identifier (`"axel"` or `"voice_..."`) |
| `com.axel.aiwriter.extra.VOICE_NAME` | `String` | Human-readable voice name |
| `com.axel.aiwriter.extra.VOICE_PACK_JSON` | `String` | Full `axel.voice-pack.v1` JSON payload |
| `com.axel.aiwriter.extra.VOICE_SYSTEM_PROMPT` | `String` | Ready-to-inject LLM `systemInstruction` |
| `com.axel.aiwriter.extra.VOICE_RULES_MARKDOWN` | `String` | Formatted Markdown rules document |

### Kotlin Integration Example

```kotlin
private val pickVoiceLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult()
) { result ->
    if (result.resultCode == Activity.RESULT_OK && result.data != null) {
        val data = result.data!!
        val systemPrompt = data.getStringExtra("com.axel.aiwriter.extra.VOICE_SYSTEM_PROMPT")
        val voicePackJson = data.getStringExtra("com.axel.aiwriter.extra.VOICE_PACK_JSON")
        // Inject systemPrompt or parse voicePackJson in your AI plugin
    }
}

fun launchVoiceTrainer(samplesText: String? = null) {
    val intent = Intent("com.axel.aiwriter.action.TRAIN_VOICE").apply {
        if (!samplesText.isNullOrBlank()) {
            putExtra(Intent.EXTRA_TEXT, samplesText)
        }
    }
    pickVoiceLauncher.launch(intent)
}
```
