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
    private var startupFailed = false

    private var activeStudioTab = 0 // 0=Studio, 1=Importer, 2=Playbook & Sync
    private var activeChannelSummary = ""
    private var tabBtnStudio: TextView? = null
    private var tabBtnImporter: TextView? = null
    private var tabBtnPlaybook: TextView? = null
    private var channelSummaryBanner: TextView? = null
    private var studioContainer: LinearLayout? = null
    private var importerContainer: LinearLayout? = null
    private var playbookContainer: LinearLayout? = null

    private val corpusExcerpts = mutableListOf<CorpusImporter.CorpusExcerpt>()
    private val corpusParticipants = linkedMapOf<String, Int>()
    private var selectedCorpusAuthor: String? = null
    private var scrubPiiEnabled = true
    private var screenshotSenderHint = ""
    private var importerBusy = false
    private var importerStatus = "Import WhatsApp (.txt/.zip), Messenger (.json/.html), Gmail Sent, EML/MBOX, DOCX/TXT/RTF, or Chat Screenshots."
    private var importerLastSummary = ""

    private var playbookSyncBusy = false
    private var playbookStatus = ""

    private var pendingExportContent = ""
    private var pendingLoadMode = LOAD_SAMPLES

    private fun dp(value: Int) = UiKit.dp(this, value)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            val action = intent?.action
            pluginResultMode = action == VoiceStore.ACTION_PICK_VOICE || action == VoiceStore.ACTION_TRAIN_VOICE

            val initialSamplesFromIntent = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            if (savedInstanceState != null) {
                activeVoiceId = savedInstanceState.getString(STATE_VOICE_ID) ?: VoiceStore.AXEL_ID
                pendingExportContent = savedInstanceState.getString(STATE_EXPORT_CONTENT).orEmpty()
                activeStudioTab = savedInstanceState.getInt(STATE_TAB, 0)
                activeChannelSummary = savedInstanceState.getString(STATE_CHANNEL_SUMMARY).orEmpty()
                scrubPiiEnabled = savedInstanceState.getBoolean(STATE_SCRUB_PII, true)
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

            val (scroll, root) = buildScreen(savedInstanceState, initialSamplesFromIntent)
            setContentView(scroll)
            UiKit.applyEdgeToEdge(this, scroll, root)
            switchStudioTab(activeStudioTab)
        }.onFailure { err ->
            startupFailed = true
            showStartupError(err)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!startupFailed && GoogleAuth.hasPendingPkceExchange(this)) {
            playbookSyncBusy = true
            playbookStatus = "Finishing Google sign-in…"
            playbookContainer?.let { renderPlaybookSyncInto(it) }
            GoogleAuth.completePendingPkceExchange(this) { res ->
                playbookSyncBusy = false
                playbookStatus = if (res.ok) {
                    "Connected ${res.email ?: "Google"}! Tap Pull & Merge."
                } else {
                    res.error ?: "Sign-in failed."
                }
                playbookContainer?.let { renderPlaybookSyncInto(it) }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, activeStudioTab)
        outState.putString(STATE_CHANNEL_SUMMARY, activeChannelSummary)
        outState.putBoolean(STATE_SCRUB_PII, scrubPiiEnabled)
        if (startupFailed) return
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

    private fun buildScreen(savedInstanceState: Bundle?, intentSamples: String): Pair<android.widget.ScrollView, LinearLayout> {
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

        // 3-Tab Segmented Navigation Bar
        root.addView(buildSegmentedTabBar(), UiKit.fullWidthWrap(0, 14, this))
        val preStudioChildCount = root.childCount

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

        val summaryBanner = TextView(this).apply {
            textSize = 12f
            setTextColor(UiKit.TEXT_PRIMARY)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#1D2336"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), android.graphics.Color.parseColor("#3B4566"))
            }
            visibility = View.GONE
        }
        channelSummaryBanner = summaryBanner
        updateChannelSummaryBanner()
        root.addView(summaryBanner, UiKit.fullWidthWrap(0, 12, this))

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
        val skillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        skillRow.addView(
            UiKit.secondaryButton(this, "Export SKILL .zip", heightDp = 42) {
                launchStudioExportZip()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        skillRow.addView(
            UiKit.secondaryButton(this, "Import SKILL.md / Pack", heightDp = 42) {
                launchStudioImportFiles()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        exportCard.addView(skillRow)

        exportCard.addView(copyRow)
        root.addView(exportCard)

        val movedStudioViews = mutableListOf<View>()
        for (i in preStudioChildCount until root.childCount) {
            movedStudioViews.add(root.getChildAt(i))
        }
        val studioWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (v in movedStudioViews) {
            root.removeView(v)
            studioWrap.addView(v)
        }
        studioContainer = studioWrap
        root.addView(studioWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val importerWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        importerContainer = importerWrap
        renderCorpusImporterInto(importerWrap)
        root.addView(importerWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val playbookWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        playbookContainer = playbookWrap
        renderPlaybookSyncInto(playbookWrap)
        root.addView(playbookWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        screenScroll.addView(root)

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

        return Pair(screenScroll, root)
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
                        channelSummary = activeChannelSummary,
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
        if (resultCode != RESULT_OK || data == null) return

        val uris = collectUrisFromIntent(data)
        if (uris.isEmpty()) return

        when (requestCode) {
            REQ_LOAD_TEXT -> {
                val uri = uris.first()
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
                val uri = uris.first()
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
            REQ_EXPORT_ZIP -> {
                val uri = uris.first()
                runCatching {
                    val files = GeminiSkillSync.buildMatchMyWritingStyleSkill(this)
                    val zipBytes = GeminiSkillSync.buildMatchMyWritingStyleZipBytes(files)
                    contentResolver.openOutputStream(uri)?.use { it.write(zipBytes) }
                        ?: error("Output stream unavailable")
                }.onSuccess {
                    playbookStatus = "Exported match-my-writing-style.zip (${java.time.Instant.now().toString().take(16)})."
                    playbookContainer?.let { renderPlaybookSyncInto(it) }
                    Toast.makeText(this, "Exported match-my-writing-style.zip", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(this, "ZIP export failed: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
            REQ_IMPORT_FILES -> {
                if (pendingLoadMode == LOAD_CORPUS_FILES) {
                    importCorpusUrisInBackground(uris)
                } else {
                    val uri = uris.first()
                    val content = runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    }.getOrElse { err ->
                        Toast.makeText(this, "Could not read file: ${err.message}", Toast.LENGTH_LONG).show()
                        return
                    }
                    handleImportedSkillOrPackContent(content)
                }
            }
            REQ_PICK_CORPUS_IMAGES -> {
                extractScreenshotSamplesInBackground(uris)
            }
        }
    }

    private fun collectUrisFromIntent(data: Intent): List<Uri> {
        val list = mutableListOf<Uri>()
        val clip = data.clipData
        if (clip != null && clip.itemCount > 0) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let(list::add)
            }
        }
        if (list.isEmpty()) {
            data.data?.let(list::add)
        }
        return list
    }

    private fun buildSegmentedTabBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#131722"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), android.graphics.Color.parseColor("#252B3B"))
            }
        }
        fun makeTab(label: String, tabIndex: Int): TextView = TextView(this).apply {
            text = label
            textSize = 12.5f
            gravity = android.view.Gravity.CENTER
            setPadding(dp(6), dp(10), dp(6), dp(10))
            setOnClickListener { switchStudioTab(tabIndex) }
        }
        val b0 = makeTab("Voice Studio", 0)
        val b1 = makeTab("Corpus Importer", 1)
        val b2 = makeTab("Playbook & Sync", 2)
        tabBtnStudio = b0
        tabBtnImporter = b1
        tabBtnPlaybook = b2
        bar.addView(b0, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(b1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(b2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return bar
    }

    private fun switchStudioTab(tab: Int) {
        activeStudioTab = tab.coerceIn(0, 2)
        studioContainer?.visibility = if (activeStudioTab == 0) View.VISIBLE else View.GONE
        importerContainer?.visibility = if (activeStudioTab == 1) View.VISIBLE else View.GONE
        playbookContainer?.visibility = if (activeStudioTab == 2) View.VISIBLE else View.GONE

        fun styleBtn(tv: TextView?, active: Boolean) {
            if (tv == null) return
            tv.setTextColor(if (active) android.graphics.Color.WHITE else UiKit.TEXT_SECONDARY)
            tv.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            tv.background = if (active) {
                android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.parseColor("#4F46E5"))
                    cornerRadius = dp(9).toFloat()
                }
            } else null
        }
        styleBtn(tabBtnStudio, activeStudioTab == 0)
        styleBtn(tabBtnImporter, activeStudioTab == 1)
        styleBtn(tabBtnPlaybook, activeStudioTab == 2)

        if (activeStudioTab == 1) {
            importerContainer?.let { renderCorpusImporterInto(it) }
        } else if (activeStudioTab == 2) {
            playbookContainer?.let { renderPlaybookSyncInto(it) }
        }
    }

    private fun updateChannelSummaryBanner() {
        val banner = channelSummaryBanner ?: return
        if (activeChannelSummary.isBlank()) {
            banner.visibility = View.GONE
        } else {
            banner.text = "Loaded balanced corpus mix: $activeChannelSummary"
            banner.visibility = View.VISIBLE
        }
    }

    @Suppress("DEPRECATION")
    private fun launchStudioExportZip() {
        runCatching {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
                putExtra(Intent.EXTRA_TITLE, "match-my-writing-style.zip")
            }
            startActivityForResult(intent, REQ_EXPORT_ZIP)
        }.onFailure {
            Toast.makeText(this, "No file saver available on this device.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun launchStudioImportFiles() {
        pendingLoadMode = LOAD_SKILL_OR_PACK
        runCatching {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/markdown", "text/plain", "application/json", "application/octet-stream"))
            }
            startActivityForResult(intent, REQ_IMPORT_FILES)
        }.onFailure {
            Toast.makeText(this, "No file picker available.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun launchCorpusFilesImport() {
        pendingLoadMode = LOAD_CORPUS_FILES
        runCatching {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            startActivityForResult(intent, REQ_IMPORT_FILES)
        }.onFailure {
            Toast.makeText(this, "No file picker available.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun promptScreenshotCorpusImport() {
        val key = SecureKeyStore.readApiKey(this)
        if (key.isBlank()) {
            Toast.makeText(this, "Add your Gemini API key in Main Settings first to extract chat screenshots.", Toast.LENGTH_LONG).show()
            return
        }
        val input = android.widget.EditText(this).apply {
            setText(screenshotSenderHint)
            hint = "Optional sender hint (e.g., Right / blue bubbles, Axel)"
            setSingleLine(true)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
            addView(UiKit.body(this@VoiceStudioActivity, "Gemini Vision OCR extracts ONLY your messages from chat screenshots.", 12f, UiKit.TEXT_SECONDARY))
            addView(input)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Import Chat Screenshots")
            .setView(box)
            .setPositiveButton("Choose Images") { _, _ ->
                screenshotSenderHint = input.text.toString().trim()
                runCatching {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    startActivityForResult(intent, REQ_PICK_CORPUS_IMAGES)
                }.onFailure {
                    Toast.makeText(this, "No image picker available.", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handleImportedSkillOrPackContent(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            importRawVoicePack(trimmed)
            return
        }
        runCatching {
            val parsed = GeminiSkillSync.parseMatchMyWritingStyleSkill(trimmed)
            val localSettings = DriveSync.localSettingsSnapshot(this)
            val merged = DriveSync.mergeRemoteWithLocal(
                remoteSettings = localSettings.copy(
                    axelStyle = parsed.axelStyle.ifBlank { localSettings.axelStyle },
                    defaultVoice = parsed.defaultVoice ?: localSettings.defaultVoice,
                    defaultProfile = parsed.defaultProfile ?: localSettings.defaultProfile
                ),
                remoteVoices = parsed.customVoices ?: VoiceStore.customVoices(this),
                remoteLearned = parsed.learnedSamples ?: VoiceStore.allLearnedSamples(this),
                localSettings = localSettings,
                localVoices = VoiceStore.customVoices(this),
                localLearned = VoiceStore.allLearnedSamples(this),
                lastSyncedAt = null
            )
            DriveSync.applyMergedState(
                this,
                merged,
                Prefs.lastDriveSyncedAt(this)?.takeIf { it.isNotBlank() } ?: java.time.Instant.now().toString()
            )
            refreshVoiceChips()
            loadVoiceIntoEditor(activeVoiceId)
            playbookStatus = "Imported ${parsed.mode} SKILL.md (${merged.customVoices.size} Voice Pack(s))."
            playbookContainer?.let { renderPlaybookSyncInto(it) }
            Toast.makeText(this, playbookStatus, Toast.LENGTH_LONG).show()
        }.onFailure { err ->
            Toast.makeText(this, "Import failed: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importCorpusUrisInBackground(uris: List<Uri>) {
        if (importerBusy) return
        importerBusy = true
        importerStatus = "Parsing ${uris.size} file(s) locally…"
        importerContainer?.let { renderCorpusImporterInto(it) }
        Thread {
            val imported = mutableListOf<CorpusImporter.CorpusExcerpt>()
            val warnings = mutableListOf<String>()
            val summaries = mutableListOf<String>()
            for (u in uris) {
                val res = CorpusImporter.parseImportedUri(applicationContext, u)
                imported.addAll(res.excerpts)
                warnings.addAll(res.warnings)
                if (res.excerpts.isNotEmpty()) summaries.add(res.sourceSummary)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                importerBusy = false
                mergeParsedCorpus(imported, summaries, warnings)
            }
        }.apply { isDaemon = true; start() }
    }

    private fun extractScreenshotSamplesInBackground(uris: List<Uri>) {
        if (importerBusy) return
        val apiKey = SecureKeyStore.readApiKey(this)
        if (apiKey.isBlank()) {
            Toast.makeText(this, "Missing Gemini API key.", Toast.LENGTH_LONG).show()
            return
        }
        val model = Prefs.screenshotModel(this)
        val hint = screenshotSenderHint
        importerBusy = true
        importerStatus = "Extracting your messages from ${uris.size} screenshot(s) via Gemini Vision…"
        importerContainer?.let { renderCorpusImporterInto(it) }
        Thread {
            val extracted = mutableListOf<CorpusImporter.CorpusExcerpt>()
            val warnings = mutableListOf<String>()
            for ((idx, uri) in uris.withIndex()) {
                val outcome = runCatching {
                    val rawBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Unable to open image")
                    val mime = contentResolver.getType(uri) ?: "image/jpeg"
                    val (lines, _) = Api.extractScreenshotVoiceSamples(
                        apiKey = apiKey,
                        model = model,
                        imageBytes = rawBytes,
                        imageMimeType = mime,
                        senderHint = hint
                    )
                    lines
                }
                outcome.onSuccess { lines ->
                    lines.forEachIndexed { lineIdx, msg ->
                        val words = CorpusImporter.countWords(msg)
                        if (words >= 3) {
                            extracted.add(
                                CorpusImporter.CorpusExcerpt(
                                    id = "scr_${System.currentTimeMillis()}_${idx}_$lineIdx",
                                    sourceType = "screenshot",
                                    sourceLabel = "Screenshot #${idx + 1}",
                                    author = hint.ifBlank { "You (Screenshot)" },
                                    channelTag = CorpusImporter.ChannelTag.CHAT,
                                    text = msg,
                                    wordCount = words,
                                    selected = true
                                )
                            )
                        }
                    }
                }.onFailure { err ->
                    warnings.add("Screenshot #${idx + 1}: ${err.message ?: "OCR failed"}")
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                importerBusy = false
                mergeParsedCorpus(
                    extracted,
                    if (extracted.isNotEmpty()) listOf("${extracted.size} screenshot message(s)") else emptyList(),
                    warnings
                )
            }
        }.apply { isDaemon = true; start() }
    }

    private fun importGmailSentInBackground() {
        if (importerBusy) return
        val status = GoogleAuth.status(this)
        if (!status.connected) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Google Sign-In Required")
                .setMessage("Connect your Google account in Playbook & Sync (or Main Settings) first so Android can read your Gmail Sent folder (read-only).")
                .setPositiveButton("Open Playbook & Sync") { _, _ -> switchStudioTab(2) }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        importerBusy = true
        importerStatus = "Fetching up to 25 recent Gmail Sent emails (read-only)…"
        importerContainer?.let { renderCorpusImporterInto(it) }
        Thread {
            val outcome = runCatching {
                val token = GoogleAuth.getValidAccessToken(applicationContext)
                GmailImporter.fetchSentExcerpts(token, maxEmails = 25)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                importerBusy = false
                outcome.onSuccess { res ->
                    mergeParsedCorpus(res.excerpts, listOf(res.sourceSummary), res.warnings)
                }.onFailure { err ->
                    importerStatus = err.message ?: "Gmail import failed."
                    importerContainer?.let { renderCorpusImporterInto(it) }
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Gmail Sent Import")
                        .setMessage(importerStatus)
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.apply { isDaemon = true; start() }
    }

    private fun showPasteCorpusDialog() {
        val input = android.widget.EditText(this).apply {
            hint = "Paste WhatsApp lines, Messenger copy-paste, emails, or docs…"
            minLines = 6
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
            addView(input)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Paste Chat or Prose")
            .setView(box)
            .setPositiveButton("Parse Text") { _, _ ->
                val raw = input.text.toString().trim()
                if (raw.isNotEmpty()) {
                    val res = CorpusImporter.parsePastedUniversalText(raw)
                    mergeParsedCorpus(res.excerpts, listOf(res.sourceSummary), res.warnings)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun mergeParsedCorpus(
        newExcerpts: List<CorpusImporter.CorpusExcerpt>,
        summaries: List<String>,
        warnings: List<String>
    ) {
        if (newExcerpts.isNotEmpty()) {
            corpusExcerpts.addAll(0, newExcerpts)
            val rebuilt = CorpusImporter.buildParticipantList(corpusExcerpts)
            corpusParticipants.clear()
            rebuilt.forEach { corpusParticipants[it.name] = it.count }
        }
        val summaryStr = summaries.filter { it.isNotBlank() }.joinToString(" · ")
        importerLastSummary = summaryStr
        importerStatus = when {
            newExcerpts.isEmpty() && warnings.isNotEmpty() -> warnings.first()
            newExcerpts.isEmpty() -> "No usable excerpts found in the selected source."
            warnings.isNotEmpty() -> "Added ${newExcerpts.size} excerpt(s). Note: ${warnings.first()}"
            else -> "Added ${newExcerpts.size} excerpt(s). Filter your author below, adjust tags if needed, then Load into Studio."
        }
        importerContainer?.let { renderCorpusImporterInto(it) }
    }

    private fun renderCorpusImporterInto(container: LinearLayout) {
        container.removeAllViews()

        val card = UiKit.card(this)
        card.addView(UiKit.eyebrow(this, "MULTI-CHANNEL CORPUS IMPORTER"))
        card.addView(UiKit.body(this, importerStatus, 13f, UiKit.TEXT_PRIMARY).apply {
            setPadding(0, dp(6), 0, dp(4))
        })
        if (importerLastSummary.isNotBlank()) {
            card.addView(UiKit.body(this, "Sources: $importerLastSummary", 12f, UiKit.TEXT_SECONDARY))
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        row1.addView(
            UiKit.primaryButton(this, if (importerBusy) "Working…" else "Import Files (.zip / WA / FB / DOCX)", heightDp = 44) {
                if (!importerBusy) launchCorpusFilesImport()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f).apply { marginEnd = dp(8) }
        )
        row1.addView(
            UiKit.secondaryButton(this, "Screenshots OCR", heightDp = 44) {
                if (!importerBusy) promptScreenshotCorpusImport()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        card.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        row2.addView(
            UiKit.secondaryButton(this, "1-Click Gmail Sent", heightDp = 42) {
                if (!importerBusy) importGmailSentInBackground()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        row2.addView(
            UiKit.secondaryButton(this, "Paste Chat / Prose", heightDp = 42) {
                if (!importerBusy) showPasteCorpusDialog()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        card.addView(row2)

        val piiCheck = android.widget.CheckBox(this).apply {
            text = "Scrub PII (replace emails, phone numbers, URLs, long IDs)"
            isChecked = scrubPiiEnabled
            setTextColor(UiKit.TEXT_PRIMARY)
            textSize = 12.5f
            setOnCheckedChangeListener { _, checked ->
                scrubPiiEnabled = checked
                renderCorpusImporterInto(container)
            }
        }
        card.addView(piiCheck, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        container.addView(card, UiKit.fullWidthWrap(0, 12, this))

        if (corpusExcerpts.isEmpty()) {
            val emptyCard = UiKit.card(this)
            emptyCard.addView(UiKit.eyebrow(this, "NO EXCERPTS IMPORTED YET"))
            emptyCard.addView(UiKit.body(
                this,
                "Supported formats: WhatsApp .txt/.zip exports, Meta Messenger JSON/HTML archives (auto-fixes UTF-8 mojibake), Gmail Sent, .eml/.mbox, .docx/.txt/.md/.rtf documents, and chat screenshots.",
                12.5f,
                UiKit.TEXT_SECONDARY
            ).apply { setPadding(0, dp(6), 0, 0) })
            container.addView(emptyCard, UiKit.fullWidthWrap(0, 12, this))
            return
        }

        // Sender Picker + Channel Filter Card
        val filterCard = UiKit.card(this)
        filterCard.addView(UiKit.eyebrow(this, "SENDER PICKER (ISOLATE YOUR OWN MESSAGES)"))
        val authorStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun addAuthorChip(label: String, authorValue: String?, count: Int) {
            val active = selectedCorpusAuthor == authorValue
            val chip = TextView(this).apply {
                text = "$label ($count)"
                textSize = 12f
                setTextColor(if (active) android.graphics.Color.WHITE else UiKit.TEXT_SECONDARY)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (active) android.graphics.Color.parseColor("#4F46E5") else android.graphics.Color.parseColor("#1D2336"))
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), android.graphics.Color.parseColor(if (active) "#6366F1" else "#2E3650"))
                }
                setOnClickListener {
                    selectedCorpusAuthor = authorValue
                    corpusExcerpts.forEach { ex ->
                        ex.selected = (authorValue == null || ex.author == authorValue)
                    }
                    renderCorpusImporterInto(container)
                }
            }
            authorStrip.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            })
        }
        addAuthorChip("All Authors", null, corpusExcerpts.size)
        corpusParticipants.entries.take(12).forEach { (author, count) ->
            addAuthorChip(author, author, count)
        }
        filterCard.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(0, dp(8), 0, dp(8))
                addView(authorStrip)
            }
        )

        val selectedCount = corpusExcerpts.count { it.selected }
        filterCard.addView(UiKit.body(
            this,
            "Selected for balancing: $selectedCount of ${corpusExcerpts.size} excerpt(s) (preview capped to first 30 below)",
            12f,
            UiKit.TEXT_SECONDARY
        ))

        val ctaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        ctaRow.addView(
            UiKit.primaryButton(this, "Load Balanced Samples into Studio (up to 24)", heightDp = 46) {
                val balanced = CorpusImporter.selectBalancedTrainingSamples(
                    excerpts = corpusExcerpts,
                    scrubPiiEnabled = scrubPiiEnabled,
                    maxSamples = 24,
                    maxTotalChars = 24_000
                )
                if (balanced.samples.isEmpty()) {
                    Toast.makeText(this, "Select at least one excerpt first.", Toast.LENGTH_SHORT).show()
                    return@primaryButton
                }
                activeChannelSummary = balanced.channelSummary
                updateChannelSummaryBanner()
                samplesField.setText(balanced.samples.joinToString("\n\n---\n\n"))
                switchStudioTab(0)
                Toast.makeText(
                    this,
                    "Loaded ${balanced.samples.size} balanced samples (${balanced.channelSummary}) into Voice Studio!",
                    Toast.LENGTH_LONG
                ).show()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f).apply { marginEnd = dp(8) }
        )
        ctaRow.addView(
            UiKit.secondaryButton(this, "Clear", heightDp = 46) {
                corpusExcerpts.clear()
                corpusParticipants.clear()
                selectedCorpusAuthor = null
                importerLastSummary = ""
                importerStatus = "Cleared imported corpus."
                renderCorpusImporterInto(container)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.55f)
        )
        filterCard.addView(ctaRow)
        container.addView(filterCard, UiKit.fullWidthWrap(0, 12, this))

        // Preview Excerpts List
        val previewCard = UiKit.card(this)
        previewCard.addView(UiKit.eyebrow(this, "EXCERPT REVIEW & CHANNEL TAGS (TAP TAG TO CYCLE)"))
        corpusExcerpts.take(30).forEach { ex ->
            val itemBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.parseColor(if (ex.selected) "#171D2E" else "#10131C"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), android.graphics.Color.parseColor(if (ex.selected) "#364163" else "#202534"))
                }
            }
            val topMeta = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val checkLabel = TextView(this).apply {
                text = (if (ex.selected) "☑ " else "☐ ") + "${ex.author} · ${ex.wordCount}w"
                textSize = 12f
                setTextColor(if (ex.selected) UiKit.TEXT_PRIMARY else UiKit.TEXT_MUTED)
                setTypeface(null, android.graphics.Typeface.BOLD)
                setOnClickListener {
                    ex.selected = !ex.selected
                    renderCorpusImporterInto(container)
                }
            }
            topMeta.addView(checkLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val tagChip = TextView(this).apply {
                text = ex.channelTag.label
                textSize = 11f
                setTextColor(android.graphics.Color.WHITE)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.parseColor("#2A3452"))
                    cornerRadius = dp(10).toFloat()
                }
                setOnClickListener {
                    val idx = corpusExcerpts.indexOfFirst { it.id == ex.id }
                    if (idx >= 0) {
                        val tags = CorpusImporter.ChannelTag.entries
                        val nextTag = tags[(ex.channelTag.ordinal + 1) % tags.size]
                        corpusExcerpts[idx] = ex.copy(channelTag = nextTag)
                        renderCorpusImporterInto(container)
                    }
                }
            }
            topMeta.addView(tagChip)
            itemBox.addView(topMeta)

            val rawPreview = if (scrubPiiEnabled) CorpusImporter.scrubPii(ex.text) else ex.text
            val snippet = rawPreview.take(200) + if (rawPreview.length > 200) "…" else ""
            itemBox.addView(UiKit.body(this, "${ex.sourceLabel}\n$snippet", 11.5f, UiKit.TEXT_SECONDARY).apply {
                setPadding(0, dp(4), 0, 0)
            })
            previewCard.addView(itemBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
        }
        container.addView(previewCard, UiKit.fullWidthWrap(0, 12, this))
    }

    private fun renderPlaybookSyncInto(container: LinearLayout) {
        container.removeAllViews()

        val mixCard = UiKit.card(this)
        mixCard.addView(UiKit.eyebrow(this, "THE 40 / 35 / 25 VOICE CORPUS PLAYBOOK"))
        mixCard.addView(UiKit.body(
            this,
            "Great voices come from balanced real writing—not prompts alone. Aim for roughly 12–24 samples across 3 channels:\n\n" +
                "• 40% Real Chats (WhatsApp / Messenger / Screenshots): Export WhatsApp chat 'Without Media' (.txt/.zip), upload Messenger JSON/HTML archives, or pick chat screenshots. Filter ONLY your own name so AI learns your cadence.\n\n" +
                "• 35% Real Emails (Gmail Sent / .eml / .mbox): Tap '1-Click Gmail Sent' in the Importer tab or drop exported emails. Quoted replies & signatures are stripped cleanly.\n\n" +
                "• 25% Work Docs & Notes (.docx / .txt / .md / .rtf): Import briefs, notes, or pasted articles so AI matches your longer-form structure.",
            12.5f,
            UiKit.TEXT_SECONDARY
        ).apply { setPadding(0, dp(8), 0, 0) })
        container.addView(mixCard, UiKit.fullWidthWrap(0, 12, this))

        val syncCard = UiKit.card(this)
        syncCard.addView(UiKit.eyebrow(this, "GOOGLE DRIVE & GEMINI SKILL SYNC"))
        val status = GoogleAuth.status(this)
        val lastSync = Prefs.lastDriveSyncedAt(this).orEmpty()
        val connLine = if (status.connected) {
            "Connected: ${status.email ?: "Google account"}" + if (status.viaWebBridge) " (Web Bridge)" else " (PKCE)"
        } else {
            "Not signed in yet — connect Google below or from the Home screen."
        }
        syncCard.addView(UiKit.body(this, connLine, 14f, UiKit.TEXT_PRIMARY, true).apply {
            setPadding(0, dp(6), 0, dp(4))
        })
        syncCard.addView(UiKit.body(
            this,
            if (lastSync.isNotBlank()) "Last synced: $lastSync" else "Not synced to Google Drive yet",
            12f,
            UiKit.TEXT_SECONDARY
        ))
        if (playbookStatus.isNotBlank()) {
            syncCard.addView(UiKit.body(this, playbookStatus, 12f, UiKit.TEXT_PRIMARY).apply {
                setPadding(0, dp(6), 0, 0)
            })
        }

        val syncRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        if (status.connected) {
            syncRow.addView(
                UiKit.primaryButton(this, if (playbookSyncBusy) "Syncing…" else "Pull & Merge", heightDp = 44) {
                    if (!playbookSyncBusy) pullDriveFromPlaybook(container)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f).apply { marginEnd = dp(8) }
            )
            syncRow.addView(
                UiKit.secondaryButton(this, "Save to Drive", heightDp = 44) {
                    if (!playbookSyncBusy) confirmPushDriveFromPlaybook(container)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        } else {
            if (status.oauthConfigured) {
                syncRow.addView(
                    UiKit.primaryButton(this, if (playbookSyncBusy) "Waiting…" else "Sign in with Google", heightDp = 44) {
                        if (playbookSyncBusy) return@primaryButton
                        playbookSyncBusy = true
                        playbookStatus = "Waiting for Google sign-in in browser…"
                        renderPlaybookSyncInto(container)
                        GoogleAuth.startPkceLoopbackSignIn(this, includeGmail = true) { res ->
                            playbookSyncBusy = false
                            playbookStatus = if (res.ok) "Connected ${res.email ?: "Google"}! Tap Pull & Merge." else (res.error ?: "Sign-in failed.")
                            renderPlaybookSyncInto(container)
                        }
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f).apply { marginEnd = dp(8) }
                )
            }
            syncRow.addView(
                UiKit.secondaryButton(this, "Web Studio Bridge", heightDp = 44) {
                    GoogleAuth.startWebStudioBridgeSignIn(this)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        syncCard.addView(syncRow)

        val skillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        skillRow.addView(
            UiKit.secondaryButton(this, "Export match-my-writing-style.zip", heightDp = 42) {
                launchStudioExportZip()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f).apply { marginEnd = dp(8) }
        )
        skillRow.addView(
            UiKit.secondaryButton(this, "Import SKILL.md", heightDp = 42) {
                launchStudioImportFiles()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f)
        )
        syncCard.addView(skillRow)

        container.addView(syncCard, UiKit.fullWidthWrap(0, 12, this))
    }

    private fun pullDriveFromPlaybook(container: LinearLayout) {
        playbookSyncBusy = true
        playbookStatus = "Pulling settings & Voice Packs from Google Drive…"
        renderPlaybookSyncInto(container)
        Thread {
            val outcome = runCatching { DriveSync.pullAndMergeFromDrive(applicationContext) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                playbookSyncBusy = false
                outcome.onSuccess { res ->
                    refreshVoiceChips()
                    loadVoiceIntoEditor(activeVoiceId)
                    playbookStatus = if (!res.found) {
                        "No Drive sync bundle found yet — tap 'Save to Drive' to publish your Voice Packs."
                    } else {
                        "Merged ${res.mergedVoicesCount} Voice Pack(s) and ${res.learnedSamplesCount} sample(s)."
                    }
                    renderPlaybookSyncInto(container)
                }.onFailure { err ->
                    playbookStatus = err.message ?: "Drive pull failed."
                    renderPlaybookSyncInto(container)
                }
            }
        }.apply { isDaemon = true; start() }
    }

    private fun confirmPushDriveFromPlaybook(container: LinearLayout) {
        android.app.AlertDialog.Builder(this)
            .setTitle("Save to Google Drive?")
            .setMessage("Uploads your Axel Style Rules, Custom Voice Packs, learned samples, and updates match-my-writing-style/SKILL.md in Google Drive.")
            .setPositiveButton("Upload") { _, _ ->
                playbookSyncBusy = true
                playbookStatus = "Uploading Voice Packs & match-my-writing-style to Google Drive…"
                renderPlaybookSyncInto(container)
                Thread {
                    val outcome = runCatching { DriveSync.pushToDrive(applicationContext) }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        playbookSyncBusy = false
                        outcome.onSuccess { res ->
                            playbookStatus = "Saved ${res.voiceCount} custom Voice Pack(s) & SKILL.md to Google Drive."
                            renderPlaybookSyncInto(container)
                        }.onFailure { err ->
                            playbookStatus = err.message ?: "Drive upload failed."
                            renderPlaybookSyncInto(container)
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showStartupError(err: Throwable) {
        val details = buildString {
            appendLine(err::class.java.simpleName + ": " + (err.message ?: "Unknown startup error"))
            appendLine()
            append(err.stackTraceToString().take(1500))
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(UiKit.BG) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        root.addView(UiKit.eyebrow(this, "AXEL AI WRITER · VOICE STUDIO RECOVERY"))
        root.addView(UiKit.body(this, "Voice Studio ran into a startup error.", 16f, UiKit.TEXT_PRIMARY, true).apply {
            setPadding(0, dp(8), 0, dp(8))
        })
        root.addView(UiKit.body(this, details, 11.5f, UiKit.TEXT_SECONDARY))
        root.addView(UiKit.secondaryButton(this, "Close", heightDp = 44) { finish() }, UiKit.fullWidthWrap(14, 0, this))
        scroll.addView(root)
        setContentView(scroll)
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
        private const val REQ_EXPORT_ZIP = 103
        private const val REQ_IMPORT_FILES = 104
        private const val REQ_PICK_CORPUS_IMAGES = 105
        private const val LOAD_SAMPLES = 1
        private const val LOAD_IMPORT_PACK = 2
        private const val LOAD_SKILL_OR_PACK = 3
        private const val LOAD_CORPUS_FILES = 4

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
        private const val STATE_TAB = "vs_active_tab"
        private const val STATE_CHANNEL_SUMMARY = "vs_channel_summary"
        private const val STATE_SCRUB_PII = "vs_scrub_pii"
    }
}
