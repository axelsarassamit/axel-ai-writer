package com.axel.aiwriter

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class VoiceStudioActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var screenScroll: ScrollView
    private lateinit var voiceChipContainer: LinearLayout
    private lateinit var nameField: EditText
    private lateinit var roleField: EditText
    private lateinit var directnessChip: TextView
    private lateinit var brevityChip: TextView
    private lateinit var warmthChip: TextView
    private lateinit var formalityChip: TextView
    private lateinit var bannedField: EditText
    private lateinit var samplesField: EditText
    private lateinit var learnedChip: TextView
    private lateinit var trainBtn: Button
    private lateinit var trainProgressBar: LinearLayout
    private lateinit var trainStatus: TextView
    private lateinit var deleteVoiceBtn: TextView

    private lateinit var dnaSummaryView: TextView
    private lateinit var dnaHighlightsView: TextView
    private lateinit var rulesField: EditText
    private lateinit var refineField: EditText

    private lateinit var sandboxPromptField: EditText
    private lateinit var sandboxOutputField: EditText
    private lateinit var sandboxStatus: TextView

    private var activeVoiceId = VoiceStore.AXEL_ID
    private var currentTraits = VoiceTraits()
    private var lastLoadedPack: VoicePack? = null
    private var pluginResultMode = false
    private var activeCancelToken: CancelToken? = null

    private var pendingExportContent = ""
    private var pendingLoadMode = LOAD_SAMPLES

    private fun dp(value: Int) = UiKit.dp(this, value)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val action = intent?.action
        pluginResultMode = action == VoiceStore.ACTION_PICK_VOICE || action == VoiceStore.ACTION_TRAIN_VOICE

        val initialSamplesFromIntent = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (savedInstanceState != null) {
            activeVoiceId = savedInstanceState.getString(STATE_VOICE_ID) ?: VoiceStore.AXEL_ID
            pendingExportContent = savedInstanceState.getString(STATE_EXPORT_CONTENT).orEmpty()
            currentTraits = VoiceTraits(
                directness = savedInstanceState.getInt(STATE_TRAIT_DIRECT, 4),
                brevity = savedInstanceState.getInt(STATE_TRAIT_BREVITY, 4),
                warmth = savedInstanceState.getInt(STATE_TRAIT_WARMTH, 3),
                formality = savedInstanceState.getInt(STATE_TRAIT_FORMAL, 2)
            ).clamped()
        } else if (action == VoiceStore.ACTION_TRAIN_VOICE) {
            activeVoiceId = NEW_VOICE_ID
        } else {
            val preferred = intent?.getStringExtra(VoiceStore.EXTRA_VOICE_ID)
            if (!preferred.isNullOrBlank()) activeVoiceId = preferred
        }

        setContentView(buildScreen(savedInstanceState, initialSamplesFromIntent))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_VOICE_ID, activeVoiceId)
        outState.putString(STATE_EXPORT_CONTENT, pendingExportContent)
        outState.putInt(STATE_TRAIT_DIRECT, currentTraits.directness)
        outState.putInt(STATE_TRAIT_BREVITY, currentTraits.brevity)
        outState.putInt(STATE_TRAIT_WARMTH, currentTraits.warmth)
        outState.putInt(STATE_TRAIT_FORMAL, currentTraits.formality)
        outState.putString(STATE_NAME, nameField.text.toString())
        outState.putString(STATE_ROLE, roleField.text.toString())
        outState.putString(STATE_BANNED, bannedField.text.toString())
        outState.putString(STATE_SAMPLES, samplesField.text.toString())
        outState.putString(STATE_RULES, rulesField.text.toString())
        outState.putString(STATE_SANDBOX_PROMPT, sandboxPromptField.text.toString())
        outState.putString(STATE_SANDBOX_OUT, sandboxOutputField.text.toString())
    }

    private fun buildScreen(savedInstanceState: Bundle?, intentSamples: String): View {
        screenScroll = ScrollView(this).apply { setBackgroundColor(UiKit.BG) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Top Bar
        val topNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        topNav.addView(UiKit.secondaryButton(this, "‹ Back", heightDp = 38) { finish() })
        topNav.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        if (pluginResultMode) {
            topNav.addView(UiKit.badge(this, "AI PLUGIN BRIDGE", UiKit.EMERALD, UiKit.EMERALD_TINT, UiKit.EMERALD))
        } else {
            topNav.addView(UiKit.badge(this, "VOICE PACK v1", UiKit.VIOLET, UiKit.VIOLET_TINT, UiKit.VIOLET))
        }
        root.addView(topNav)

        // Hero Header with Nano Banana Emblem
        val hero = UiKit.gradientCard(this, paddingDp = 16).apply {
            val row = LinearLayout(this@VoiceStudioActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val emblemFrame = FrameLayout(this@VoiceStudioActivity).apply {
                background = UiKit.roundedBox(this@VoiceStudioActivity, UiKit.BG, Color.argb(120, 155, 140, 255), 14, 1)
                clipToOutline = true
                addView(
                    ImageView(this@VoiceStudioActivity).apply {
                        setImageResource(R.drawable.img_voice_studio)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        contentDescription = "Voice Studio emblem"
                    },
                    FrameLayout.LayoutParams(-1, -1)
                )
            }
            row.addView(emblemFrame, LinearLayout.LayoutParams(dp(58), dp(58)).apply { marginEnd = dp(14) })

            val col = LinearLayout(this@VoiceStudioActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(UiKit.eyebrow(this@VoiceStudioActivity, "VOICE TRAINER & PLUGIN ADD-ON", UiKit.VIOLET))
                addView(UiKit.heading(this@VoiceStudioActivity, "Voice Studio", 24f).apply { setPadding(0, dp(2), 0, dp(2)) })
                addView(UiKit.body(this@VoiceStudioActivity, "Train a personal voice from writing samples and export it for your AI plugin.", 12.5f))
            }
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(row)
        }
        root.addView(hero, UiKit.fullWidthWrap(0, 12, this))

        if (pluginResultMode) {
            root.addView(
                UiKit.primaryButton(this, "Use selected voice in AI plugin", UiKit.EMERALD, UiKit.CYAN_DARK, 50) {
                    returnVoiceToPlugin()
                },
                UiKit.fullWidthWrap(0, 12, this)
            )
        }

        // Voice Switcher Strip
        root.addView(UiKit.eyebrow(this, "VOICE PROFILES").apply { setPadding(dp(2), 0, 0, dp(8)) })
        voiceChipContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(voiceChipContainer)
            },
            UiKit.fullWidthWrap(0, 12, this)
        )

        // Section 1: Train from Your Writing
        val trainCard = UiKit.card(this)
        val trainHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiKit.eyebrow(this@VoiceStudioActivity, "1 · TRAIN FROM YOUR WRITING"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            deleteVoiceBtn = UiKit.chip(this@VoiceStudioActivity, "Delete", false, UiKit.CORAL) {
                confirmDeleteActiveVoice()
            }.apply { visibility = View.GONE }
            addView(deleteVoiceBtn)
        }
        trainCard.addView(trainHeader)

        nameField = UiKit.styledInput(this, "Voice name (e.g., Founder Direct, Casual Notes)", "")
        roleField = UiKit.styledInput(this, "Primary context (e.g., LinkedIn, client replies, Slack)", "")
        trainCard.addView(nameField, UiKit.fullWidthWrap(10, 8, this))
        trainCard.addView(roleField, UiKit.fullWidthWrap(0, 10, this))

        trainCard.addView(UiKit.eyebrow(this, "TRAIT DIALS (TAP TO CYCLE 1–5)", UiKit.TEXT_MUTED).apply { setPadding(0, 0, 0, dp(6)) })
        val traitsGrid1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        directnessChip = UiKit.chip(this, "", true, UiKit.CYAN) {
            currentTraits = currentTraits.copy(directness = nextLevel(currentTraits.directness))
            renderTraitChips()
        }
        brevityChip = UiKit.chip(this, "", true, UiKit.CYAN) {
            currentTraits = currentTraits.copy(brevity = nextLevel(currentTraits.brevity))
            renderTraitChips()
        }
        traitsGrid1.addView(directnessChip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        traitsGrid1.addView(brevityChip, LinearLayout.LayoutParams(0, -2, 1f))
        trainCard.addView(traitsGrid1, UiKit.fullWidthWrap(0, 6, this))

        val traitsGrid2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        warmthChip = UiKit.chip(this, "", true, UiKit.VIOLET) {
            currentTraits = currentTraits.copy(warmth = nextLevel(currentTraits.warmth))
            renderTraitChips()
        }
        formalityChip = UiKit.chip(this, "", true, UiKit.VIOLET) {
            currentTraits = currentTraits.copy(formality = nextLevel(currentTraits.formality))
            renderTraitChips()
        }
        traitsGrid2.addView(warmthChip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        traitsGrid2.addView(formalityChip, LinearLayout.LayoutParams(0, -2, 1f))
        trainCard.addView(traitsGrid2, UiKit.fullWidthWrap(0, 10, this))

        bannedField = UiKit.styledInput(this, "Banned words/punctuation (e.g., em dashes, delve, leverage)", "")
        trainCard.addView(bannedField, UiKit.fullWidthWrap(0, 10, this))

        samplesField = UiKit.styledInput(
            this,
            "Paste 2–5 writing samples separated by --- (emails, messages, posts, notes)",
            "",
            minLines = 5,
            textSizeSp = 14f
        )
        UiKit.enableInnerScroll(samplesField, 10)
        trainCard.addView(samplesField, UiKit.fullWidthWrap(0, 8, this))

        val sampleTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sampleTools.addView(
            UiKit.chip(this, "Load .txt / .md", false) {
                pendingLoadMode = LOAD_SAMPLES
                pickDocument("*/*")
            }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }
        )
        learnedChip = UiKit.chip(this, "Load learned edits", false, UiKit.VIOLET) {
            loadLearnedEditsIntoSamples()
        }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }
        sampleTools.addView(learnedChip)
        sampleTools.addView(
            UiKit.chip(this, "Clear", false) { samplesField.setText("") }
        )
        trainCard.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(sampleTools)
            },
            UiKit.fullWidthWrap(0, 10, this)
        )

        trainBtn = UiKit.primaryButton(this, "Analyze & Train Voice", UiKit.VIOLET, UiKit.CYAN_DARK, 48) {
            runVoiceTraining("")
        }
        trainCard.addView(trainBtn, UiKit.fullWidthWrap(0, 8, this))

        trainProgressBar = UiKit.card(this, paddingDp = 10, fillColor = UiKit.SURFACE_ELEVATED, strokeColor = UiKit.VIOLET).apply {
            visibility = View.GONE
            val row = LinearLayout(this@VoiceStudioActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    ProgressBar(this@VoiceStudioActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                        isIndeterminate = true
                        indeterminateTintList = ColorStateList.valueOf(UiKit.VIOLET)
                    },
                    LinearLayout.LayoutParams(0, dp(6), 1f).apply { marginEnd = dp(10) }
                )
                addView(
                    UiKit.secondaryButton(
                        this@VoiceStudioActivity,
                        "Cancel",
                        fillColor = UiKit.CORAL_TINT,
                        textColor = UiKit.CORAL,
                        strokeColor = UiKit.CORAL,
                        heightDp = 36
                    ) { activeCancelToken?.cancel() }
                )
            }
            addView(row)
        }
        trainCard.addView(trainProgressBar, UiKit.fullWidthWrap(0, 6, this))

        trainStatus = UiKit.body(this, "", 12.5f, UiKit.CYAN)
        trainCard.addView(trainStatus)
        root.addView(trainCard, UiKit.fullWidthWrap(0, 12, this))

        // Section 2: Voice DNA & Compiled Rules
        val dnaCard = UiKit.card(this)
        dnaCard.addView(UiKit.eyebrow(this, "2 · VOICE DNA & RULES"))
        dnaSummaryView = UiKit.body(this, "", 13.5f, UiKit.TEXT_PRIMARY).apply {
            setPadding(0, dp(8), 0, dp(6))
        }
        dnaCard.addView(dnaSummaryView)
        dnaHighlightsView = UiKit.body(this, "", 12f, UiKit.TEXT_SECONDARY).apply {
            setPadding(0, 0, 0, dp(8))
        }
        dnaCard.addView(dnaHighlightsView)

        rulesField = UiKit.styledInput(this, "Compiled voice rules markdown", "", minLines = 6, textSizeSp = 13.5f)
        UiKit.enableInnerScroll(rulesField, 14)
        dnaCard.addView(rulesField, UiKit.fullWidthWrap(0, 8, this))

        dnaCard.addView(
            UiKit.secondaryButton(this, "Save voice changes", fillColor = UiKit.CYAN_TINT, textColor = UiKit.CYAN, strokeColor = UiKit.CYAN, heightDp = 44) {
                saveManualEdits()
            },
            UiKit.fullWidthWrap(0, 10, this)
        )

        val refineRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        refineField = UiKit.styledInput(this, "Refine feedback (e.g., shorter, warmer)", "")
        refineRow.addView(
            refineField,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f).apply { marginEnd = dp(8) }
        )
        refineRow.addView(
            UiKit.secondaryButton(this, "Refine", fillColor = UiKit.VIOLET_TINT, textColor = UiKit.VIOLET, strokeColor = UiKit.VIOLET, heightDp = 44) {
                val feedback = refineField.text.toString().trim()
                if (feedback.isBlank()) {
                    Toast.makeText(this, "Type how to adjust this voice first", Toast.LENGTH_SHORT).show()
                } else {
                    runVoiceTraining(feedback)
                }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f)
        )
        dnaCard.addView(refineRow)
        root.addView(dnaCard, UiKit.fullWidthWrap(0, 12, this))

        // Section 3: Live Voice Sandbox
        val sandboxCard = UiKit.card(this)
        sandboxCard.addView(UiKit.eyebrow(this, "3 · LIVE VOICE SANDBOX"))
        sandboxCard.addView(UiKit.body(this, "Test how this voice sounds before plugging it in.", 12.5f).apply {
            setPadding(0, dp(4), 0, dp(8))
        })

        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "Recruiter reply" to "Thank a recruiter politely, decline the role for now, and say I'm focused on building my own infrastructure tools.",
            "Fix update" to "Explain to the team that the midnight outage happened because a TLS cert rotated silently and I automated renewal checks so it stays fixed.",
            "Social post" to "Write a 3-sentence post about why I keep my Android app dependency-free instead of adding 40 libraries."
        ).forEach { (label, prompt) ->
            presetRow.addView(
                UiKit.chip(this, label, false) {
                    sandboxPromptField.setText(prompt)
                }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }
            )
        }
        sandboxCard.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(presetRow)
            },
            UiKit.fullWidthWrap(0, 8, this)
        )

        sandboxPromptField = UiKit.styledInput(
            this,
            "Enter a prompt or draft to test this voice",
            "Thank a client for waiting, confirm the deploy is live, and state next steps in 2 sentences.",
            minLines = 2
        )
        sandboxCard.addView(sandboxPromptField, UiKit.fullWidthWrap(0, 8, this))
        sandboxCard.addView(
            UiKit.secondaryButton(this, "Test this voice live", fillColor = UiKit.CYAN_TINT, textColor = UiKit.CYAN, strokeColor = UiKit.CYAN, heightDp = 44) {
                testVoiceInSandbox()
            },
            UiKit.fullWidthWrap(0, 8, this)
        )
        sandboxStatus = UiKit.body(this, "", 12f, UiKit.CYAN)
        sandboxCard.addView(sandboxStatus)
        sandboxOutputField = UiKit.styledInput(this, "Live sandbox output appears here", "", minLines = 3)
        UiKit.enableInnerScroll(sandboxOutputField, 8)
        sandboxCard.addView(sandboxOutputField, UiKit.fullWidthWrap(6, 0, this))
        root.addView(sandboxCard, UiKit.fullWidthWrap(0, 12, this))

        // Section 4: AI Plugin Add-on Export & Bridge
        val exportCard = UiKit.card(this, strokeColor = Color.argb(110, 61, 220, 151))
        exportCard.addView(UiKit.eyebrow(this, "4 · AI PLUGIN ADD-ON & EXPORTS", UiKit.EMERALD))
        exportCard.addView(
            UiKit.body(
                this,
                "Export portable Voice Packs (axel.voice-pack.v1), Antigravity SKILL.md modules, or VOICE_RULES.md for your upcoming AI plugin.",
                12.5f
            ).apply { setPadding(0, dp(4), 0, dp(10)) }
        )

        if (pluginResultMode) {
            exportCard.addView(
                UiKit.primaryButton(this, "Use this voice in plugin", UiKit.EMERALD, UiKit.CYAN_DARK, 48) {
                    returnVoiceToPlugin()
                },
                UiKit.fullWidthWrap(0, 8, this)
            )
        }

        val exportRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        exportRow1.addView(
            UiKit.secondaryButton(this, "Export .axelvoice.json", heightDp = 44) {
                val pack = buildPackFromInputs()
                pendingExportContent = pack.toJsonString()
                createDocument("${VoicePack.slugify(pack.name)}.axelvoice.json", "application/json")
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
        )
        exportRow1.addView(
            UiKit.secondaryButton(this, "Export SKILL.md", fillColor = UiKit.VIOLET_TINT, textColor = UiKit.VIOLET, strokeColor = UiKit.VIOLET, heightDp = 44) {
                val pack = buildPackFromInputs()
                pendingExportContent = pack.toPluginSkillMarkdown()
                createDocument("SKILL.md", "text/markdown")
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        exportCard.addView(exportRow1, UiKit.fullWidthWrap(0, 8, this))

        val exportRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        exportRow2.addView(
            UiKit.secondaryButton(this, "Export VOICE_RULES.md", heightDp = 44) {
                val pack = buildPackFromInputs()
                pendingExportContent = pack.toRulesMarkdown()
                createDocument("VOICE_RULES.md", "text/markdown")
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
        )
        exportRow2.addView(
            UiKit.secondaryButton(this, "Share Voice Pack", heightDp = 44) {
                val pack = buildPackFromInputs()
                startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "${pack.name} Voice Pack")
                            putExtra(Intent.EXTRA_TEXT, pack.toJsonString())
                        },
                        "Share Voice Pack"
                    )
                )
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        exportCard.addView(exportRow2, UiKit.fullWidthWrap(0, 8, this))

        val copyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        copyRow.addView(
            UiKit.chip(this, "Copy System Prompt", false, UiKit.EMERALD) {
                val pack = buildPackFromInputs()
                copyToClipboard("Voice System Prompt", pack.toSystemInstruction(), "Copied plugin system prompt")
            }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) } }
        )
        copyRow.addView(
            UiKit.chip(this, "Copy Pack JSON", false) {
                val pack = buildPackFromInputs()
                copyToClipboard("Voice Pack JSON", pack.toJsonString(), "Copied axel.voice-pack.v1 JSON")
            }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        )
        exportCard.addView(copyRow)
        root.addView(exportCard)

        screenScroll.addView(root)
        UiKit.applyEdgeToEdge(this, screenScroll, root)

        loadVoiceIntoEditor(activeVoiceId)
        if (savedInstanceState != null) {
            nameField.setText(savedInstanceState.getString(STATE_NAME).orEmpty())
            roleField.setText(savedInstanceState.getString(STATE_ROLE).orEmpty())
            bannedField.setText(savedInstanceState.getString(STATE_BANNED).orEmpty())
            samplesField.setText(savedInstanceState.getString(STATE_SAMPLES).orEmpty())
            rulesField.setText(savedInstanceState.getString(STATE_RULES).orEmpty())
            sandboxPromptField.setText(savedInstanceState.getString(STATE_SANDBOX_PROMPT).orEmpty())
            sandboxOutputField.setText(savedInstanceState.getString(STATE_SANDBOX_OUT).orEmpty())
            renderTraitChips()
        } else if (intentSamples.isNotBlank()) {
            samplesField.setText(intentSamples)
        }

        return screenScroll
    }

    private fun refreshVoiceChips() {
        voiceChipContainer.removeAllViews()
        val voices = VoiceStore.customVoices(this)

        addVoiceSwitchChip("Axel (Master)", VoiceStore.AXEL_ID, UiKit.CYAN) {
            loadVoiceIntoEditor(VoiceStore.AXEL_ID)
        }
        voices.forEach { pack ->
            addVoiceSwitchChip(pack.name, pack.id, UiKit.VIOLET) {
                loadVoiceIntoEditor(pack.id)
            }
        }
        addVoiceSwitchChip("+ New Voice", NEW_VOICE_ID, UiKit.EMERALD) {
            loadVoiceIntoEditor(NEW_VOICE_ID)
        }
        addVoiceSwitchChip("Import Pack", "__import__", UiKit.AMBER) {
            showImportDialog()
        }
    }

    private fun addVoiceSwitchChip(label: String, id: String, accent: Int, onClick: () -> Unit) {
        val chip = UiKit.chip(this, label, id == activeVoiceId, accent) { onClick() }
        voiceChipContainer.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
    }

    private fun loadVoiceIntoEditor(voiceId: String) {
        activeVoiceId = voiceId
        refreshVoiceChips()

        when (voiceId) {
            NEW_VOICE_ID -> {
                lastLoadedPack = null
                nameField.setText("")
                nameField.isEnabled = true
                roleField.setText("")
                currentTraits = VoiceTraits()
                bannedField.setText("em dashes, delve, leverage")
                samplesField.setText("")
                rulesField.setText("")
                dnaSummaryView.text = "New voice profile — paste 2–5 writing samples above and tap Analyze & Train Voice."
                dnaHighlightsView.text = ""
                deleteVoiceBtn.visibility = View.GONE
            }
            VoiceStore.AXEL_ID -> {
                val pack = VoiceStore.buildAxelPack(this)
                lastLoadedPack = pack
                populateFromPack(pack, lockName = true, showDelete = false)
            }
            else -> {
                val pack = VoiceStore.findCustomVoice(this, voiceId) ?: VoiceStore.buildAxelPack(this)
                activeVoiceId = pack.id
                lastLoadedPack = pack
                populateFromPack(pack, lockName = false, showDelete = true)
            }
        }
        renderTraitChips()
        updateLearnedChipCount()
    }

    private fun populateFromPack(pack: VoicePack, lockName: Boolean, showDelete: Boolean) {
        nameField.setText(pack.name)
        nameField.isEnabled = !lockName
        roleField.setText(pack.roleTag)
        currentTraits = pack.traits.clamped()
        bannedField.setText(pack.bannedTerms.joinToString(", "))
        samplesField.setText(pack.fewShotSamples.joinToString("\n\n---\n\n"))
        rulesField.setText(pack.rulesMarkdown)
        dnaSummaryView.text = pack.summary.ifBlank { "Custom writing rules ready." }
        dnaHighlightsView.text = buildString {
            if (pack.dos.isNotEmpty()) appendLine("Do: ${pack.dos.joinToString(" · ")}")
            if (pack.donts.isNotEmpty()) append("Don't: ${pack.donts.joinToString(" · ")}")
        }.trim()
        deleteVoiceBtn.visibility = if (showDelete) View.VISIBLE else View.GONE
    }

    private fun renderTraitChips() {
        val t = currentTraits.clamped()
        directnessChip.text = "Directness ${t.directness}/5"
        brevityChip.text = "Brevity ${t.brevity}/5"
        warmthChip.text = "Warmth ${t.warmth}/5"
        formalityChip.text = "Formality ${t.formality}/5"
    }

    private fun nextLevel(current: Int): Int = if (current >= 5) 1 else current + 1

    private fun updateLearnedChipCount() {
        val id = if (activeVoiceId == NEW_VOICE_ID) VoiceStore.AXEL_ID else activeVoiceId
        val count = VoiceStore.learnedSamples(this, id).size
        learnedChip.text = if (count > 0) "Load learned ($count)" else "Load learned"
    }

    private fun loadLearnedEditsIntoSamples() {
        val id = if (activeVoiceId == NEW_VOICE_ID) VoiceStore.AXEL_ID else activeVoiceId
        val learned = VoiceStore.learnedSamples(this, id)
        if (learned.isEmpty()) {
            Toast.makeText(this, "No saved edits yet. Use 'Teach active voice' in Writer.", Toast.LENGTH_LONG).show()
            return
        }
        val current = samplesField.text.toString().trim()
        val combined = if (current.isBlank()) {
            learned.joinToString("\n\n---\n\n")
        } else {
            "$current\n\n---\n\n${learned.joinToString("\n\n---\n\n")}"
        }
        samplesField.setText(combined)
        Toast.makeText(this, "Added ${learned.size} learned sample(s)", Toast.LENGTH_SHORT).show()
    }

    private fun parseSamplesList(): List<String> {
        val raw = samplesField.text.toString().trim()
        if (raw.isBlank()) return emptyList()
        return if (raw.contains("---")) {
            raw.split(Regex("(?m)^-{3,}\\s*$")).map { it.trim() }.filter { it.isNotBlank() }
        } else {
            raw.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf(raw) }
        }
    }

    private fun parseBannedList(): List<String> =
        bannedField.text.toString()
            .split(',', '\n')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    private fun buildPackFromInputs(): VoicePack {
        val base = lastLoadedPack
        val name = nameField.text.toString().trim().ifBlank { "Custom Voice" }
        val id = when {
            activeVoiceId == VoiceStore.AXEL_ID -> VoiceStore.AXEL_ID
            activeVoiceId == NEW_VOICE_ID -> VoicePack.newVoiceId(name)
            else -> activeVoiceId
        }
        return VoicePack(
            id = id,
            name = if (id == VoiceStore.AXEL_ID) "Axel" else name,
            roleTag = roleField.text.toString().trim(),
            version = base?.version ?: 1,
            summary = base?.summary ?: "",
            traits = currentTraits.clamped(),
            dos = base?.dos ?: emptyList(),
            donts = base?.donts ?: emptyList(),
            bannedTerms = parseBannedList(),
            rulesMarkdown = rulesField.text.toString().trim(),
            fewShotSamples = parseSamplesList().take(5)
        )
    }

    private fun runVoiceTraining(refinementFeedback: String) {
        val key = Prefs.apiKey(this)
        if (key.isBlank()) {
            trainStatus.setTextColor(UiKit.AMBER)
            trainStatus.text = "Add your Gemini API key in Home → Settings first."
            return
        }
        val voiceName = nameField.text.toString().trim().ifBlank { "My Personal Voice" }
        val roleTag = roleField.text.toString().trim()
        val samples = parseSamplesList()
        val existingPack = if (refinementFeedback.isNotBlank()) buildPackFromInputs() else lastLoadedPack
        if (samples.isEmpty() && existingPack?.rulesMarkdown.isNullOrBlank()) {
            trainStatus.setTextColor(UiKit.AMBER)
            trainStatus.text = "Paste at least one writing sample above first."
            return
        }

        val traits = currentTraits.clamped()
        val banned = parseBannedList()
        val models = Prefs.modelsForRequest(this, "custom", false)
        val cancelToken = CancelToken()
        activeCancelToken = cancelToken
        setTrainingRunning(true, if (refinementFeedback.isBlank()) "Analyzing your writing DNA…" else "Refining voice rules…")

        executor.execute {
            var trained: VoicePack? = null
            var lastError: Exception? = null
            var usedModel = ""

            for (model in models) {
                if (cancelToken.isCancelled) {
                    lastError = RequestCancelledException()
                    break
                }
                try {
                    trained = Api.trainVoice(
                        apiKey = key,
                        model = model,
                        voiceName = if (activeVoiceId == VoiceStore.AXEL_ID) "Axel" else voiceName,
                        roleTag = roleTag,
                        traits = traits,
                        bannedTerms = banned,
                        samples = samples,
                        existingPack = existingPack,
                        refinementFeedback = refinementFeedback,
                        cancelToken = cancelToken
                    )
                    usedModel = model
                    break
                } catch (cancelled: RequestCancelledException) {
                    lastError = cancelled
                    break
                } catch (err: GeminiException) {
                    lastError = err
                    if (err.isModelNotFound) Prefs.markModelUnavailable(this, model)
                    if (!err.canTryNextModel) break
                } catch (err: Exception) {
                    lastError = err
                    break
                }
            }

            if (trained != null) {
                Prefs.markModelSucceeded(this, usedModel, false)
                val finalPack = if (activeVoiceId == VoiceStore.AXEL_ID) {
                    trained.copy(id = VoiceStore.AXEL_ID, name = "Axel")
                } else {
                    trained
                }
                persistPack(finalPack)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    activeCancelToken = null
                    activeVoiceId = finalPack.id
                    lastLoadedPack = finalPack
                    populateFromPack(finalPack, lockName = finalPack.id == VoiceStore.AXEL_ID, showDelete = finalPack.id != VoiceStore.AXEL_ID)
                    refreshVoiceChips()
                    refineField.setText("")
                    setTrainingRunning(false, "Voice trained & saved ✓ (${usedModel.removePrefix("gemini-")})", UiKit.EMERALD)
                }
            } else {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    activeCancelToken = null
                    val color = if (lastError is RequestCancelledException) UiKit.AMBER else UiKit.CORAL
                    setTrainingRunning(false, lastError?.message ?: "Training failed", color)
                }
            }
        }
    }

    private fun saveManualEdits() {
        val pack = buildPackFromInputs()
        if (pack.rulesMarkdown.isBlank()) {
            Toast.makeText(this, "Write or train voice rules before saving.", Toast.LENGTH_SHORT).show()
            return
        }
        persistPack(pack)
        activeVoiceId = pack.id
        lastLoadedPack = pack
        refreshVoiceChips()
        Toast.makeText(this, "Saved ${pack.name}", Toast.LENGTH_SHORT).show()
    }

    private fun persistPack(pack: VoicePack) {
        if (pack.id == VoiceStore.AXEL_ID) {
            Prefs.save(
                context = this,
                apiKey = Prefs.apiKey(this),
                textModel = Prefs.textModel(this),
                screenshotModel = Prefs.screenshotModel(this),
                style = pack.rulesMarkdown
            )
        } else {
            VoiceStore.saveCustomVoice(this, pack)
        }
    }

    private fun testVoiceInSandbox() {
        val key = Prefs.apiKey(this)
        val prompt = sandboxPromptField.text.toString().trim()
        if (key.isBlank()) {
            sandboxStatus.setTextColor(UiKit.AMBER)
            sandboxStatus.text = "Add your Gemini API key in Settings first."
            return
        }
        if (prompt.isBlank()) {
            sandboxStatus.setTextColor(UiKit.AMBER)
            sandboxStatus.text = "Enter a test prompt above."
            return
        }

        val pack = buildPackFromInputs()
        if (pack.rulesMarkdown.isBlank()) {
            sandboxStatus.setTextColor(UiKit.AMBER)
            sandboxStatus.text = "Train or enter Voice Rules above first."
            return
        }

        val models = Prefs.modelsForRequest(this, "custom", false)
        val cancelToken = CancelToken()
        activeCancelToken = cancelToken
        sandboxStatus.setTextColor(UiKit.CYAN)
        sandboxStatus.text = "Streaming preview in ${pack.name}'s voice…"

        executor.execute {
            var res: Api.RewriteResult? = null
            var lastErr: Exception? = null
            for (model in models) {
                if (cancelToken.isCancelled) {
                    lastErr = RequestCancelledException()
                    break
                }
                try {
                    res = Api.rewriteWithResult(
                        apiKey = key,
                        model = model,
                        text = prompt,
                        action = "custom",
                        voice = pack.id,
                        profile = "natural",
                        customInstruction = "Write the requested response directly in this voice.",
                        axelStyle = pack.rulesMarkdown,
                        customVoicePack = pack,
                        cancelToken = cancelToken,
                        onPartialText = { partial ->
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed && !cancelToken.isCancelled) {
                                    sandboxOutputField.setText(partial)
                                }
                            }
                        }
                    )
                    break
                } catch (cancelled: RequestCancelledException) {
                    lastErr = cancelled
                    break
                } catch (err: GeminiException) {
                    lastErr = err
                    if (err.isModelNotFound) Prefs.markModelUnavailable(this, model)
                    if (!err.canTryNextModel) break
                } catch (err: Exception) {
                    lastErr = err
                    break
                }
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                activeCancelToken = null
                if (res != null) {
                    Prefs.markModelSucceeded(this, res!!.model, false)
                    Prefs.recordUsage(this, prompt.length, res!!.text.length, res!!.usage)
                    sandboxOutputField.setText(res!!.text)
                    sandboxStatus.setTextColor(UiKit.EMERALD)
                    sandboxStatus.text = "Preview ready (${res!!.model.removePrefix("gemini-")})"
                } else {
                    sandboxStatus.setTextColor(UiKit.CORAL)
                    sandboxStatus.text = lastErr?.message ?: "Sandbox request failed."
                }
            }
        }
    }

    private fun confirmDeleteActiveVoice() {
        val pack = lastLoadedPack ?: return
        if (pack.id == VoiceStore.AXEL_ID) return
        AlertDialog.Builder(this)
            .setTitle("Delete ${pack.name}?")
            .setMessage("This removes the saved custom Voice Pack from this device.")
            .setPositiveButton("Delete") { _, _ ->
                VoiceStore.deleteCustomVoice(this, pack.id)
                loadVoiceIntoEditor(VoiceStore.AXEL_ID)
                Toast.makeText(this, "Deleted ${pack.name}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showImportDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiKit.SURFACE)
            setPadding(dp(18), dp(14), dp(18), dp(10))
        }
        container.addView(UiKit.body(this, "Paste an axel.voice-pack.v1 JSON or VOICE_RULES.md document, or load a file.", 12.5f))
        val pasteBox = UiKit.styledInput(this, "Paste JSON or Markdown here", "", minLines = 5, textSizeSp = 13f)
        UiKit.enableInnerScroll(pasteBox, 9)
        container.addView(pasteBox, UiKit.fullWidthWrap(10, 8, this))

        lateinit var dialog: AlertDialog
        container.addView(
            UiKit.secondaryButton(this, "Pick .json / .md file", heightDp = 42) {
                dialog.dismiss()
                pendingLoadMode = LOAD_IMPORT_PACK
                pickDocument("*/*")
            }
        )

        dialog = AlertDialog.Builder(this)
            .setTitle("Import Voice Pack")
            .setView(container)
            .setPositiveButton("Import") { _, _ ->
                importRawVoicePack(pasteBox.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        dialog.window?.setBackgroundDrawable(UiKit.roundedBox(this, UiKit.SURFACE, UiKit.BORDER, 18, 1))
    }

    private fun importRawVoicePack(raw: String) {
        runCatching {
            VoicePack.parseImport(raw)
        }.onSuccess { imported ->
            val unique = if (imported.id == VoiceStore.AXEL_ID) {
                imported.copy(id = VoicePack.newVoiceId(imported.name))
            } else {
                imported
            }
            VoiceStore.saveCustomVoice(this, unique)
            loadVoiceIntoEditor(unique.id)
            Toast.makeText(this, "Imported ${unique.name}", Toast.LENGTH_SHORT).show()
        }.onFailure { err ->
            Toast.makeText(this, err.message ?: "Invalid Voice Pack format", Toast.LENGTH_LONG).show()
        }
    }

    private fun returnVoiceToPlugin() {
        val pack = buildPackFromInputs()
        if (pack.rulesMarkdown.isBlank()) {
            Toast.makeText(this, "Train or enter Voice Rules before returning to plugin.", Toast.LENGTH_LONG).show()
            return
        }
        persistPack(pack)
        val resultIntent = Intent().apply {
            putExtra(VoiceStore.EXTRA_VOICE_ID, pack.id)
            putExtra(VoiceStore.EXTRA_VOICE_NAME, pack.name)
            putExtra(VoiceStore.EXTRA_VOICE_PACK_JSON, pack.toJsonString())
            putExtra(VoiceStore.EXTRA_VOICE_SYSTEM_PROMPT, pack.toSystemInstruction())
            putExtra(VoiceStore.EXTRA_VOICE_RULES_MARKDOWN, pack.toRulesMarkdown())
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    private fun setTrainingRunning(running: Boolean, message: String, statusColor: Int = UiKit.CYAN) {
        trainBtn.isEnabled = !running
        trainBtn.visibility = if (running) View.GONE else View.VISIBLE
        trainProgressBar.visibility = if (running) View.VISIBLE else View.GONE
        trainStatus.setTextColor(statusColor)
        trainStatus.text = message
    }

    private fun pickDocument(mime: String) {
        @Suppress("DEPRECATION")
        runCatching {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = mime
                },
                REQ_LOAD_TEXT
            )
        }.onFailure {
            Toast.makeText(this, "No document picker available.", Toast.LENGTH_LONG).show()
        }
    }

    private fun createDocument(filename: String, mime: String) {
        @Suppress("DEPRECATION")
        runCatching {
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = mime
                    putExtra(Intent.EXTRA_TITLE, filename)
                },
                REQ_EXPORT_FILE
            )
        }.onFailure {
            Toast.makeText(this, "No file saver available on this device.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (resultCode != RESULT_OK) return

        when (requestCode) {
            REQ_LOAD_TEXT -> {
                val content = runCatching {
                    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                }.getOrElse {
                    Toast.makeText(this, "Could not read file.", Toast.LENGTH_LONG).show()
                    return
                }
                if (pendingLoadMode == LOAD_IMPORT_PACK) {
                    importRawVoicePack(content)
                } else {
                    val existing = samplesField.text.toString().trim()
                    samplesField.setText(if (existing.isBlank()) content.trim() else "$existing\n\n---\n\n${content.trim()}")
                }
            }
            REQ_EXPORT_FILE -> {
                if (pendingExportContent.isBlank()) return
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { it.write(pendingExportContent.toByteArray(Charsets.UTF_8)) }
                        ?: error("Output stream unavailable")
                }.onSuccess {
                    Toast.makeText(this, "Exported Voice Pack file", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(this, "Export failed: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroy() {
        activeCancelToken?.cancel()
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val NEW_VOICE_ID = "__new__"
        private const val REQ_LOAD_TEXT = 101
        private const val REQ_EXPORT_FILE = 102
        private const val LOAD_SAMPLES = 1
        private const val LOAD_IMPORT_PACK = 2

        private const val STATE_VOICE_ID = "vs_voice_id"
        private const val STATE_EXPORT_CONTENT = "vs_export_content"
        private const val STATE_TRAIT_DIRECT = "vs_trait_direct"
        private const val STATE_TRAIT_BREVITY = "vs_trait_brevity"
        private const val STATE_TRAIT_WARMTH = "vs_trait_warmth"
        private const val STATE_TRAIT_FORMAL = "vs_trait_formal"
        private const val STATE_NAME = "vs_name"
        private const val STATE_ROLE = "vs_role"
        private const val STATE_BANNED = "vs_banned"
        private const val STATE_SAMPLES = "vs_samples"
        private const val STATE_RULES = "vs_rules"
        private const val STATE_SANDBOX_PROMPT = "vs_sandbox_prompt"
        private const val STATE_SANDBOX_OUT = "vs_sandbox_out"
    }
}
