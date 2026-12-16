package com.axel.aiwriter

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.Html
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class ProcessTextActivity : Activity() {
    private data class Choice(val label: String, val id: String, val desc: String = "")

    private val executor = Executors.newSingleThreadExecutor()

    private val actions = listOf(
        Choice("Rewrite", "rewrite"),
        Choice("Answer", "answer"),
        Choice("Make shorter", "shorter"),
        Choice("Fix English", "fix_english"),
        Choice("Translate", "translate"),
        Choice("Custom", "custom")
    )

    private val builtInVoices = listOf(
        Choice("Axel", "axel", "Your saved personal master voice"),
        Choice("Standard", "standard", "Neutral, clear human voice"),
        Choice("Gen X", "gen_x", "Practical, direct, low on hype"),
        Choice("Millennial", "millennial", "Conversational, warm, clear"),
        Choice("Gen-Z", "gen_z", "Current, concise, expressive"),
        Choice("Teenager", "teenager", "Informal, candid, direct")
    )

    private val translateLanguages = listOf(
        "English", "Swedish", "Spanish", "German", "French", "Portuguese", "Arabic"
    )

    private lateinit var screenScroll: ScrollView
    private lateinit var modeSubtitle: TextView
    private lateinit var imageCard: LinearLayout
    private lateinit var imagePreview: ImageView
    private lateinit var imageMeta: TextView
    private lateinit var source: EditText
    private lateinit var sourceStats: TextView
    private lateinit var instructions: EditText
    private lateinit var translateLangStrip: HorizontalScrollView
    private lateinit var voiceRow: UiKit.SelectorHandle
    private lateinit var profileRow: UiKit.SelectorHandle
    private lateinit var generateBtn: Button
    private lateinit var streamingBar: LinearLayout
    private lateinit var streamProgress: ProgressBar
    private lateinit var statusView: TextView
    private lateinit var outputPanel: LinearLayout
    private lateinit var result: EditText
    private lateinit var draftNavRow: LinearLayout
    private lateinit var draftCounter: TextView
    private lateinit var wordDeltaBadge: TextView
    private lateinit var prevDraftChip: TextView
    private lateinit var nextDraftChip: TextView

    private val actionChips = mutableMapOf<String, TextView>()
    private val draftHistory = ArrayList<String>()
    private var draftIndex = -1

    private var selectedAction = "rewrite"
    private var selectedVoice = "axel"
    private var selectedProfile = "natural"
    private var readOnly = false
    private var canReplace = false
    private var loadedImage: ImageUtils.LoadedImage? = null
    private var autoTriggered = false
    private var hasIncomingInput = false
    private var pendingAutoPasteClipboard = false
    private var activeCancelToken: CancelToken? = null

    private fun dp(value: Int) = UiKit.dp(this, value)

    private var startupFailed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            readOnly = intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
            canReplace = intent.action == Intent.ACTION_PROCESS_TEXT && !readOnly

            val selectedText = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
            val extraInitialText = intent.getStringExtra(EXTRA_INITIAL_TEXT).orEmpty()
            val extraInitialAction = intent.getStringExtra(EXTRA_INITIAL_ACTION).orEmpty()
            val isSendAction = intent.action == Intent.ACTION_SEND
            val sharedText = if (isSendAction) {
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                    ?: intent.getStringExtra(Intent.EXTRA_HTML_TEXT)
                        ?.let { Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString() }
                    ?: ""
            } else ""

            val sharedImageUri = if (isSendAction && intent.type?.startsWith("image/") == true) {
                intent.parcelableUri(Intent.EXTRA_STREAM) ?: intent.clipData?.getItemAt(0)?.uri
            } else null

            if (savedInstanceState != null) {
                selectedAction = savedInstanceState.getString(STATE_ACTION) ?: "rewrite"
                selectedVoice = savedInstanceState.getString(STATE_VOICE) ?: Prefs.resolvedInitialVoice(this)
                selectedProfile = savedInstanceState.getString(STATE_PROFILE) ?: Prefs.resolvedInitialProfile(this)
                autoTriggered = savedInstanceState.getBoolean(STATE_AUTO_TRIGGERED, true)
                draftHistory.clear()
                savedInstanceState.getStringArrayList(STATE_DRAFTS)?.let { draftHistory.addAll(it) }
                draftIndex = savedInstanceState.getInt(STATE_DRAFT_INDEX, draftHistory.lastIndex)
                loadedImage = ImageUtils.loadFromCache(savedInstanceState.getString(STATE_IMAGE_CACHE))
            } else {
                ImageUtils.clearCache(this)
                selectedVoice = Prefs.resolvedInitialVoice(this)
                selectedProfile = Prefs.resolvedInitialProfile(this)
                if (extraInitialAction in setOf("rewrite", "answer", "shorter", "fix_english", "translate", "custom")) {
                    selectedAction = extraInitialAction
                } else if (sharedImageUri != null) {
                    selectedAction = "answer"
                }
            }

            val initialSource = savedInstanceState?.getString(STATE_SOURCE)
                ?: selectedText.ifBlank { sharedText.ifBlank { extraInitialText } }
            hasIncomingInput = selectedText.isNotBlank() || sharedText.isNotBlank() || sharedImageUri != null
            pendingAutoPasteClipboard = savedInstanceState == null &&
                intent.getBooleanExtra(EXTRA_AUTO_PASTE_CLIPBOARD, false) &&
                initialSource.isBlank()

            val (scroll, root) = buildScreen(initialSource, savedInstanceState)
            setContentView(scroll)
            UiKit.applyEdgeToEdge(this, scroll, root)

            if (savedInstanceState != null) {
                val savedResult = savedInstanceState.getString(STATE_RESULT).orEmpty()
                if (savedResult.isNotBlank() || draftHistory.isNotEmpty()) {
                    result.setText(savedResult.ifBlank { draftHistory.getOrNull(draftIndex).orEmpty() })
                    outputPanel.visibility = View.VISIBLE
                    updateDraftControls()
                }
            } else if (sharedImageUri != null) {
                loadSharedImageAsync(sharedImageUri, autoStartAfterLoad = Prefs.autoGenerateOnSelection(this))
            } else if (hasIncomingInput && Prefs.autoGenerateOnSelection(this) && !autoTriggered && Prefs.apiKey(this).isNotBlank()) {
                autoTriggered = true
                source.post { generate() }
            } else if (extraInitialText.isNotBlank() && extraInitialAction !in setOf("translate", "custom") && !autoTriggered && Prefs.apiKey(this).isNotBlank()) {
                autoTriggered = true
                source.post { generate() }
            }
        }.onFailure { err ->
            startupFailed = true
            showStartupError(err)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pendingAutoPasteClipboard && !startupFailed && ::source.isInitialized) {
            pendingAutoPasteClipboard = false
            runCatching {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty().trim()
                if (clipText.isNotBlank() && source.text.isNullOrBlank()) {
                    source.setText(clipText)
                    updateSourceStats()
                    if (::statusView.isInitialized) {
                        statusView.setTextColor(UiKit.CYAN)
                        statusView.text = "Loaded clipboard — pick an action or tap Generate."
                    }
                }
            }
        }
    }

    private fun showStartupError(err: Throwable) {
        val trace = err.stackTraceToString()
        val scroll = ScrollView(this).apply { setBackgroundColor(UiKit.BG) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(40), dp(20), dp(28))
            addView(UiKit.heading(this@ProcessTextActivity, "Writer Studio error", 22f))
            addView(UiKit.body(this@ProcessTextActivity, err.message ?: err.javaClass.simpleName, 14f, UiKit.CORAL).apply {
                setPadding(0, dp(8), 0, dp(12))
            })
            addView(UiKit.primaryButton(this@ProcessTextActivity, "Copy crash log") {
                copyToClipboard("Crash log", trace, "Crash log copied")
            })
            addView(UiKit.body(this@ProcessTextActivity, trace, 11f, UiKit.TEXT_MUTED).apply {
                setPadding(0, dp(14), 0, 0)
            })
        }
        scroll.addView(box)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        if (!startupFailed) {
            runCatching { refreshVoiceAndProfileUI() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!startupFailed && ::source.isInitialized) {
            outState.putString(STATE_SOURCE, source.text.toString())
            outState.putString(STATE_INSTRUCTIONS, instructions.text.toString())
            outState.putString(STATE_RESULT, result.text.toString())
            outState.putString(STATE_ACTION, selectedAction)
            outState.putString(STATE_VOICE, selectedVoice)
            outState.putString(STATE_PROFILE, selectedProfile)
            outState.putStringArrayList(STATE_DRAFTS, draftHistory)
            outState.putInt(STATE_DRAFT_INDEX, draftIndex)
            outState.putString(STATE_IMAGE_CACHE, loadedImage?.cachePath)
            outState.putBoolean(STATE_AUTO_TRIGGERED, autoTriggered)
        }
    }

    private fun buildScreen(sourceText: String, savedInstanceState: Bundle?): Pair<ScrollView, LinearLayout> {
        screenScroll = ScrollView(this).apply { setBackgroundColor(UiKit.BG) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Top Bar
        val topNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        topNav.addView(UiKit.secondaryButton(this, "‹ Home", heightDp = 38) {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            )
            finish()
        })
        topNav.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        topNav.addView(
            UiKit.chip(this, "Voice Studio", true, UiKit.VIOLET) {
                startActivity(Intent(this, VoiceStudioActivity::class.java))
            }
        )
        root.addView(topNav)

        root.addView(UiKit.heading(this, "Writer Studio", 25f))
        modeSubtitle = UiKit.body(this, subtitleText(), 13f, UiKit.TEXT_SECONDARY).apply {
            setPadding(0, dp(4), 0, dp(14))
        }
        root.addView(modeSubtitle)

        // Screenshot Preview Card
        imageCard = UiKit.card(this, paddingDp = 12).apply {
            visibility = if (loadedImage != null) View.VISIBLE else View.GONE
        }
        imagePreview = ImageView(this).apply {
            adjustViewBounds = true
            maxHeight = dp(240)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Attached screenshot preview"
            clipToOutline = true
            background = UiKit.roundedBox(this@ProcessTextActivity, UiKit.BG, UiKit.BORDER, 12, 1)
        }
        imageCard.addView(imagePreview, UiKit.fullWidthWrap(0, 10, this))

        val imgFooter = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        imageMeta = UiKit.body(this, "", 12f, UiKit.TEXT_SECONDARY)
        imgFooter.addView(imageMeta, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        imgFooter.addView(
            UiKit.chip(this, "Swap", false) { pickReplacementImage() }.apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
            }
        )
        imgFooter.addView(
            UiKit.chip(this, "Remove", false, UiKit.CORAL) {
                loadedImage = null
                ImageUtils.clearCache(this)
                imageCard.visibility = View.GONE
                modeSubtitle.text = subtitleText()
            }
        )
        imageCard.addView(imgFooter)
        root.addView(imageCard, UiKit.fullWidthWrap(0, 12, this))
        renderImagePreview()

        // Source Card
        val sourceCard = UiKit.card(this)
        val sourceHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiKit.eyebrow(this@ProcessTextActivity, if (loadedImage != null) "OPTIONAL CONTEXT" else "SOURCE TEXT"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            sourceStats = UiKit.body(this@ProcessTextActivity, "", 11f, UiKit.TEXT_MUTED)
            addView(sourceStats)
        }
        sourceCard.addView(sourceHeader)

        source = UiKit.styledInput(
            this,
            if (loadedImage != null) "Add optional context for the reply" else "Paste or type text to transform",
            sourceText,
            minLines = 4,
            textSizeSp = 15.5f
        )
        UiKit.enableInnerScroll(source, 9)
        source.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updateSourceStats()
        })
        sourceCard.addView(source, UiKit.fullWidthWrap(8, 8, this))
        updateSourceStats()

        val sourceActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sourceActions.addView(
            UiKit.chip(this, "Paste", false) { pasteIntoSource() }.apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
            }
        )
        sourceActions.addView(
            UiKit.chip(this, "Screenshot", false) { pickReplacementImage() }.apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
            }
        )
        sourceActions.addView(
            UiKit.chip(this, "Clear", false) {
                source.setText("")
                updateSourceStats()
            }
        )
        sourceCard.addView(sourceActions)
        root.addView(sourceCard, UiKit.fullWidthWrap(0, 12, this))

        // Action Chips Strip
        root.addView(UiKit.eyebrow(this, "ACTION  •  WHAT TO DO").apply { setPadding(dp(2), 0, 0, dp(8)) })
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.forEach { choice ->
            val chip = UiKit.chip(this, choice.label, choice.id == selectedAction) {
                selectAction(choice.id)
            }
            actionChips[choice.id] = chip
            chipRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        val actionScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }
        root.addView(actionScroll, UiKit.fullWidthWrap(0, 10, this))

        // Quick Target Languages (visible for Translate)
        val langRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        translateLanguages.forEach { lang ->
            val chip = UiKit.chip(this, lang, false, UiKit.VIOLET) {
                instructions.setText("Translate to $lang")
            }
            langRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        }
        translateLangStrip = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = if (selectedAction == "translate") View.VISIBLE else View.GONE
            addView(langRow)
        }
        root.addView(translateLangStrip, UiKit.fullWidthWrap(0, 10, this))

        // Voice & Profile Dual Selector Pills
        val styleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        voiceRow = UiKit.selectorRow(this, "VOICE", "", "") { openVoicePicker() }
        profileRow = UiKit.selectorRow(this, "PROFILE", "", "") { openProfilePicker() }
        styleRow.addView(
            voiceRow.root,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        styleRow.addView(
            profileRow.root,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(styleRow, UiKit.fullWidthWrap(0, 12, this))
        refreshVoiceAndProfileUI()

        // Extra Instructions
        val savedInstructions = savedInstanceState?.getString(STATE_INSTRUCTIONS).orEmpty()
        instructions = UiKit.styledInput(this, "", savedInstructions, minLines = 2, textSizeSp = 14.5f)
        root.addView(UiKit.eyebrow(this, "EXTRA INSTRUCTIONS  •  OPTIONAL").apply { setPadding(dp(2), 0, 0, dp(6)) })
        root.addView(instructions, UiKit.fullWidthWrap(0, 14, this))
        updateInstructionHint()

        // Generate & Active Streaming Cancel Bar
        generateBtn = UiKit.primaryButton(this, "Generate text", heightDp = 52) {
            generate()
        }
        root.addView(generateBtn, UiKit.fullWidthWrap(0, 8, this))

        streamingBar = UiKit.card(this, paddingDp = 12, fillColor = UiKit.SURFACE_ELEVATED, strokeColor = UiKit.CYAN).apply {
            visibility = View.GONE
            val top = LinearLayout(this@ProcessTextActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val progCol = LinearLayout(this@ProcessTextActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    streamProgress = ProgressBar(this@ProcessTextActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                        isIndeterminate = true
                        indeterminateTintList = ColorStateList.valueOf(UiKit.CYAN)
                    }
                    addView(streamProgress, LinearLayout.LayoutParams(-1, dp(6)))
                }
                addView(progCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(12)
                })
                addView(
                    UiKit.secondaryButton(
                        this@ProcessTextActivity,
                        "Cancel",
                        fillColor = UiKit.CORAL_TINT,
                        textColor = UiKit.CORAL,
                        strokeColor = UiKit.CORAL,
                        heightDp = 38
                    ) {
                        activeCancelToken?.cancel()
                    }
                )
            }
            addView(top)
        }
        root.addView(streamingBar, UiKit.fullWidthWrap(0, 8, this))

        statusView = UiKit.body(this, "", 13f, UiKit.CYAN).apply {
            setPadding(dp(2), dp(2), dp(2), dp(10))
        }
        root.addView(statusView)

        // Output Studio Card
        outputPanel = UiKit.card(this, strokeColor = Color.argb(110, 92, 220, 226)).apply {
            visibility = View.GONE
        }
        val outHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiKit.eyebrow(this@ProcessTextActivity, "FINISHED TEXT"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            wordDeltaBadge = UiKit.badge(this@ProcessTextActivity, "", UiKit.EMERALD, UiKit.EMERALD_TINT, UiKit.EMERALD).apply {
                visibility = View.GONE
            }
            addView(wordDeltaBadge)
        }
        outputPanel.addView(outHeader)

        draftNavRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
        }
        prevDraftChip = UiKit.chip(this, "‹ Prev", false) { stepDraft(-1) }
        draftCounter = UiKit.body(this, "Draft 1 / 1", 12f, UiKit.TEXT_SECONDARY, true).apply {
            gravity = Gravity.CENTER
        }
        nextDraftChip = UiKit.chip(this, "Next ›", false) { stepDraft(1) }
        draftNavRow.addView(prevDraftChip)
        draftNavRow.addView(draftCounter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        draftNavRow.addView(nextDraftChip)
        outputPanel.addView(draftNavRow)

        result = UiKit.styledInput(this, "Your finished text appears here", "", minLines = 5, textSizeSp = 15.5f)
        UiKit.enableInnerScroll(result, 12)
        outputPanel.addView(result, UiKit.fullWidthWrap(10, 10, this))

        // Primary Finish / Replace CTA
        outputPanel.addView(
            UiKit.primaryButton(this, if (canReplace) "Replace selected text" else "Copy & close", UiKit.EMERALD, UiKit.CYAN_DARK, 48) {
                val output = result.text.toString().trim()
                if (output.isNotBlank()) {
                    if (canReplace) setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, output))
                    else copyToClipboard("Axel AI Writer", output)
                    finish()
                }
            },
            UiKit.fullWidthWrap(0, 8, this)
        )

        val secondaryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        secondaryRow.addView(
            UiKit.secondaryButton(this, "Copy", heightDp = 44) {
                result.text.toString().trim().takeIf { it.isNotBlank() }?.let { copyToClipboard("Axel AI Writer", it) }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        )
        secondaryRow.addView(
            UiKit.secondaryButton(this, "Share", heightDp = 44) {
                shareResult()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        )
        secondaryRow.addView(
            UiKit.secondaryButton(this, "Regenerate", heightDp = 44) {
                if (generateBtn.isEnabled) generate()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f)
        )
        outputPanel.addView(secondaryRow, UiKit.fullWidthWrap(0, 10, this))

        // Quick 1-Tap Refine Strip
        outputPanel.addView(UiKit.eyebrow(this, "QUICK REFINE", UiKit.TEXT_MUTED).apply { setPadding(0, 0, 0, dp(6)) })
        val refineRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        refineRow.addView(
            UiKit.chip(this, "Use as source", false) {
                val txt = result.text.toString().trim()
                if (txt.isNotBlank()) {
                    source.setText(txt)
                    updateSourceStats()
                    screenScroll.smoothScrollTo(0, 0)
                    Toast.makeText(this, "Moved draft to source", Toast.LENGTH_SHORT).show()
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }
        )
        refineRow.addView(
            UiKit.chip(this, "Shorter", false) { quickRefine("shorter", selectedProfile, "") }
                .apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }
        )
        refineRow.addView(
            UiKit.chip(this, "More direct", false) {
                quickRefine("rewrite", selectedProfile, "Make this tighter and more direct.")
            }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }
        )
        refineRow.addView(
            UiKit.chip(this, "Warmer", false) {
                quickRefine("rewrite", "natural", "Keep every fact, but make the tone noticeably warmer and kinder.")
            }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }
        )
        refineRow.addView(
            UiKit.chip(this, "Polite & firm", false) { quickRefine("rewrite", "polite_firm", "") }
        )
        outputPanel.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(refineRow)
            },
            UiKit.fullWidthWrap(0, 10, this)
        )

        // Teach Voice from Final Edit (AI Plugin / Voice Training Loop)
        outputPanel.addView(
            UiKit.secondaryButton(
                this,
                "Teach active voice from this draft",
                fillColor = UiKit.VIOLET_TINT,
                textColor = UiKit.VIOLET,
                strokeColor = Color.argb(110, 155, 140, 255),
                heightDp = 42
            ) {
                teachVoiceFromResult()
            }
        )

        root.addView(outputPanel)
        screenScroll.addView(root)
        return screenScroll to root
    }

    private fun selectAction(actionId: String) {
        selectedAction = actionId
        actionChips.forEach { (id, chip) ->
            UiKit.updateChip(this, chip, id == selectedAction)
        }
        translateLangStrip.visibility = if (selectedAction == "translate") View.VISIBLE else View.GONE
        updateInstructionHint()
    }

    private fun openVoicePicker() {
        val custom = VoiceStore.customVoices(this).map {
            UiKit.SelectOption(it.id, "${it.name} (Trained)", it.roleTag.ifBlank { it.summary.take(56) })
        }
        val builtIn = builtInVoices.map { UiKit.SelectOption(it.id, it.label, it.desc) }
        val all = listOf(builtIn.first()) + custom + builtIn.drop(1)
        UiKit.showChoiceDialog(
            this,
            "Choose Voice",
            all,
            selectedVoice,
            extraActionLabel = "+ Train new voice in Voice Studio",
            onExtraAction = { startActivity(Intent(this, VoiceStudioActivity::class.java)) }
        ) { option ->
            selectedVoice = option.id
            Prefs.recordLastStyle(this, selectedVoice, selectedProfile)
            refreshVoiceAndProfileUI()
        }
    }

    private fun openProfilePicker() {
        UiKit.showChoiceDialog(this, "Choose Profile", MainActivity.PROFILE_OPTIONS, selectedProfile) { option ->
            selectedProfile = option.id
            Prefs.recordLastStyle(this, selectedVoice, selectedProfile)
            refreshVoiceAndProfileUI()
        }
    }

    private fun refreshVoiceAndProfileUI() {
        if (!::voiceRow.isInitialized || !::profileRow.isInitialized) return
        val customPack = VoiceStore.findCustomVoice(this, selectedVoice)
        val voiceTitle = customPack?.name ?: builtInVoices.firstOrNull { it.id == selectedVoice }?.label ?: run {
            selectedVoice = "axel"
            "Axel"
        }
        voiceRow.titleView.text = voiceTitle
        val voiceTag = if (customPack != null) "Trained" else ""
        voiceRow.subtitleView.text = voiceTag
        voiceRow.subtitleView.visibility = if (voiceTag.isBlank()) View.GONE else View.VISIBLE

        val profileTitle = MainActivity.PROFILE_OPTIONS.firstOrNull { it.id == selectedProfile }?.title ?: "Natural"
        profileRow.titleView.text = profileTitle
    }

    private fun updateInstructionHint() {
        if (!::instructions.isInitialized) return
        instructions.hint = when (selectedAction) {
            "translate" -> "Pick a language above or type target language"
            "custom" -> "Tell Axel exactly what to do"
            "answer" -> "For example: Keep under two sentences, calm and firm"
            else -> "Optional constraint, audience, or length target"
        }
    }

    private fun updateSourceStats() {
        if (!::sourceStats.isInitialized || !::source.isInitialized) return
        val text = source.text.toString()
        val words = UiKit.wordCount(text)
        sourceStats.text = "$words words · ${text.length} chars"
    }

    private fun subtitleText(): String =
        if (loadedImage != null) "Read the screenshot and draft your reply." else "Highlight, rewrite, answer, or refine in your voice."

    private fun loadSharedImageAsync(uri: android.net.Uri, autoStartAfterLoad: Boolean) {
        statusView.setTextColor(UiKit.CYAN)
        statusView.text = "Loading & optimizing screenshot…"
        generateBtn.isEnabled = false
        executor.execute {
            runCatching {
                ImageUtils.loadAndOptimize(this, uri)
            }.onSuccess { img ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    loadedImage = img
                    renderImagePreview()
                    modeSubtitle.text = subtitleText()
                    generateBtn.isEnabled = true
                    statusView.text = "Screenshot ready (${img.width}×${img.height})"
                    if (autoStartAfterLoad && !autoTriggered && Prefs.apiKey(this).isNotBlank()) {
                        autoTriggered = true
                        generate()
                    }
                }
            }.onFailure { err ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    generateBtn.isEnabled = true
                    statusView.setTextColor(UiKit.CORAL)
                    statusView.text = err.message ?: "Could not load image."
                }
            }
        }
    }

    private fun renderImagePreview() {
        if (!::imageCard.isInitialized) return
        val img = loadedImage
        if (img == null) {
            imageCard.visibility = View.GONE
            return
        }
        val bmp = BitmapFactory.decodeByteArray(img.bytes, 0, img.bytes.size)
        imagePreview.setImageBitmap(bmp)
        imageMeta.text = "Screenshot · ${img.width}×${img.height} (${img.bytes.size / 1024} KB)"
        imageCard.visibility = View.VISIBLE
    }

    private fun generate() {
        val key = Prefs.apiKey(this)
        val sourceText = source.text.toString().trim()
        val img = loadedImage
        if (key.isBlank()) {
            statusView.setTextColor(UiKit.AMBER)
            statusView.text = "Open Home → Settings & models and add your Gemini API key first."
            return
        }
        if (sourceText.isBlank() && img == null) {
            statusView.setTextColor(UiKit.AMBER)
            statusView.text = "Enter source text or attach a screenshot first."
            return
        }
        if ((selectedAction == "translate" || selectedAction == "custom") && instructions.text.toString().isBlank()) {
            statusView.setTextColor(UiKit.AMBER)
            statusView.text = "Add the translation target language or custom instruction."
            return
        }

        val action = selectedAction
        val voice = selectedVoice
        val profile = selectedProfile
        val extra = instructions.text.toString().trim()
        val voiceRules = Prefs.style(this)
        val customPack = VoiceStore.findCustomVoice(this, voice)
        val hasImage = img != null
        val modelCandidates = Prefs.modelsForRequest(this, action, hasImage)

        val cancelToken = CancelToken()
        activeCancelToken = cancelToken
        setRunningUI(true, "Streaming with ${modelCandidates.first().removePrefix("gemini-")}…")
        var revealedDuringStream = false

        executor.execute {
            var successResult: Api.RewriteResult? = null
            var lastError: Exception? = null

            for ((index, model) in modelCandidates.withIndex()) {
                if (cancelToken.isCancelled) {
                    lastError = RequestCancelledException()
                    break
                }
                if (index > 0) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            statusView.text = "Falling back to ${model.removePrefix("gemini-")}…"
                        }
                    }
                }
                try {
                    successResult = Api.rewriteWithResult(
                        apiKey = key,
                        model = model,
                        text = sourceText,
                        action = action,
                        voice = voice,
                        profile = profile,
                        customInstruction = extra,
                        axelStyle = voiceRules,
                        customVoicePack = customPack,
                        imageBytes = img?.bytes,
                        imageMimeType = img?.mimeType ?: "image/jpeg",
                        cancelToken = cancelToken,
                        onPartialText = { partial ->
                            runOnUiThread {
                                if (isFinishing || isDestroyed || cancelToken.isCancelled) return@runOnUiThread
                                result.setText(partial)
                                if (!revealedDuringStream) {
                                    revealedDuringStream = true
                                    outputPanel.visibility = View.VISIBLE
                                    screenScroll.post { screenScroll.smoothScrollTo(0, outputPanel.top) }
                                }
                            }
                        }
                    )
                    break
                } catch (cancelled: RequestCancelledException) {
                    lastError = cancelled
                    break
                } catch (error: GeminiException) {
                    lastError = error
                    if (error.isModelNotFound) {
                        Prefs.markModelUnavailable(this, model)
                    }
                    if (!error.canTryNextModel) break
                } catch (error: Exception) {
                    lastError = error
                    break
                }
            }

            if (successResult != null) {
                val res = successResult
                Prefs.markModelSucceeded(this, res.model, hasImage)
                Prefs.recordUsage(this, sourceText.length, res.text.length, res.usage)
                Prefs.recordLastStyle(this, voice, profile)

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    activeCancelToken = null
                    draftHistory.add(res.text)
                    draftIndex = draftHistory.lastIndex
                    result.setText(res.text)
                    outputPanel.visibility = View.VISIBLE
                    updateDraftControls()
                    updateWordDelta(sourceText, res.text)
                    val fallbackNote = if (res.model != modelCandidates.first()) " · fallback" else ""
                    val tokenNote = if (res.usage.totalTokens > 0) " · ${res.usage.totalTokens} tok" else ""
                    setRunningUI(false, "Ready · ${res.model.removePrefix("gemini-")}$fallbackNote$tokenNote", UiKit.EMERALD)
                    screenScroll.post { screenScroll.smoothScrollTo(0, outputPanel.top) }
                }
            } else {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    activeCancelToken = null
                    val incomplete = lastError as? IncompleteGeneration
                    if (incomplete != null && incomplete.partialText.isNotBlank()) {
                        draftHistory.add(incomplete.partialText)
                        draftIndex = draftHistory.lastIndex
                        result.setText(incomplete.partialText)
                        outputPanel.visibility = View.VISIBLE
                        updateDraftControls()
                    }
                    val color = if (lastError is RequestCancelledException) UiKit.AMBER else UiKit.CORAL
                    setRunningUI(false, lastError?.message ?: "Request failed", color)
                }
            }
        }
    }

    private fun setRunningUI(running: Boolean, message: String, statusColor: Int = UiKit.CYAN) {
        generateBtn.isEnabled = !running
        generateBtn.visibility = if (running) View.GONE else View.VISIBLE
        streamingBar.visibility = if (running) View.VISIBLE else View.GONE
        statusView.setTextColor(statusColor)
        statusView.text = message
    }

    private fun quickRefine(actionId: String, profileId: String, extraText: String) {
        if (!generateBtn.isEnabled) return
        val current = result.text.toString().trim()
        if (current.isBlank()) return
        source.setText(current)
        updateSourceStats()
        selectAction(actionId)
        selectedProfile = profileId
        refreshVoiceAndProfileUI()
        if (extraText.isNotBlank()) instructions.setText(extraText)
        generate()
    }

    private fun stepDraft(delta: Int) {
        if (draftHistory.isEmpty()) return
        val next = (draftIndex + delta).coerceIn(0, draftHistory.lastIndex)
        if (next != draftIndex) {
            draftIndex = next
            result.setText(draftHistory[draftIndex])
            updateDraftControls()
            updateWordDelta(source.text.toString(), draftHistory[draftIndex])
        }
    }

    private fun updateDraftControls() {
        if (!::draftNavRow.isInitialized) return
        if (draftHistory.size <= 1) {
            draftNavRow.visibility = View.GONE
            return
        }
        draftNavRow.visibility = View.VISIBLE
        draftCounter.text = "Draft ${draftIndex + 1} / ${draftHistory.size}"
        prevDraftChip.isEnabled = draftIndex > 0
        prevDraftChip.alpha = if (draftIndex > 0) 1f else 0.45f
        nextDraftChip.isEnabled = draftIndex < draftHistory.lastIndex
        nextDraftChip.alpha = if (draftIndex < draftHistory.lastIndex) 1f else 0.45f
    }

    private fun updateWordDelta(srcText: String, outText: String) {
        if (!::wordDeltaBadge.isInitialized) return
        val outWords = UiKit.wordCount(outText)
        val srcWords = UiKit.wordCount(srcText)
        wordDeltaBadge.visibility = View.VISIBLE
        wordDeltaBadge.text = if (srcWords > 0) "$srcWords → $outWords words" else "$outWords words"
    }

    private fun teachVoiceFromResult() {
        val edited = result.text.toString().trim()
        if (edited.isBlank()) {
            Toast.makeText(this, "Generate or write a draft first", Toast.LENGTH_SHORT).show()
            return
        }
        val targetVoiceId = if (VoiceStore.findCustomVoice(this, selectedVoice) != null) selectedVoice else VoiceStore.AXEL_ID
        val targetName = VoiceStore.findCustomVoice(this, targetVoiceId)?.name ?: "Axel"
        VoiceStore.appendLearnedSample(this, targetVoiceId, edited)
        Toast.makeText(this, "Saved draft to $targetName's Voice Studio samples", Toast.LENGTH_LONG).show()
    }

    private fun pasteIntoSource() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (clipText.isBlank()) {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        source.setText(clipText)
        updateSourceStats()
    }

    private fun shareResult() {
        val output = result.text.toString().trim()
        if (output.isBlank()) return
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, output)
                },
                "Share finished text"
            )
        )
    }

    private fun pickReplacementImage() {
        @Suppress("DEPRECATION")
        runCatching {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                },
                REQ_SWAP_IMAGE
            )
        }.onFailure {
            Toast.makeText(this, "No image picker available.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_SWAP_IMAGE && resultCode == RESULT_OK && uri != null) {
            loadSharedImageAsync(uri, autoStartAfterLoad = false)
        }
    }

    override fun onDestroy() {
        activeCancelToken?.cancel()
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_INITIAL_TEXT = "com.axel.aiwriter.extra.INITIAL_TEXT"
        const val EXTRA_INITIAL_ACTION = "com.axel.aiwriter.extra.INITIAL_ACTION"
        const val EXTRA_AUTO_PASTE_CLIPBOARD = "com.axel.aiwriter.extra.AUTO_PASTE_CLIPBOARD"
        private const val REQ_SWAP_IMAGE = 88
        private const val STATE_SOURCE = "state_source"
        private const val STATE_INSTRUCTIONS = "state_instructions"
        private const val STATE_RESULT = "state_result"
        private const val STATE_ACTION = "state_action"
        private const val STATE_VOICE = "state_voice"
        private const val STATE_PROFILE = "state_profile"
        private const val STATE_DRAFTS = "state_drafts"
        private const val STATE_DRAFT_INDEX = "state_draft_index"
        private const val STATE_IMAGE_CACHE = "state_image_cache"
        private const val STATE_AUTO_TRIGGERED = "state_auto_triggered"
    }
}
