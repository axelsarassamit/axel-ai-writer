package com.axel.aiwriter

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val settingsMode get() = intent.getBooleanExtra("settings", false)

    // Home views
    private var onboardingCard: LinearLayout? = null
    private lateinit var heroStatusBadge: TextView
    private lateinit var heroVoiceBadge: TextView
    private lateinit var usageText: TextView
    private lateinit var usageBreakdown: TextView
    private lateinit var usageBar: ProgressBar
    private lateinit var routingText: TextView
    private lateinit var voiceCountBadge: TextView

    // Settings views & state
    private lateinit var apiKeyField: EditText
    private lateinit var keyToggleChip: TextView
    private lateinit var verifyStatus: TextView
    private lateinit var textModelRow: UiKit.SelectorHandle
    private lateinit var screenshotModelRow: UiKit.SelectorHandle
    private lateinit var defaultVoiceRow: UiKit.SelectorHandle
    private lateinit var defaultProfileRow: UiKit.SelectorHandle
    private lateinit var rememberToggle: UiKit.ToggleHandle
    private lateinit var autoGenerateToggle: UiKit.ToggleHandle
    private lateinit var styleField: EditText
    private lateinit var modelSyncBadge: TextView

    private var selectedTextModel = Prefs.AUTO_MODEL
    private var selectedScreenshotModel = Prefs.AUTO_MODEL
    private var selectedDefaultVoice = "axel"
    private var selectedDefaultProfile = "natural"
    private var keyVisible = false

    private var homeCloudContainer: LinearLayout? = null
    private var settingsCloudContainer: LinearLayout? = null
    private var cloudSyncBusy: Boolean = false
    private var cloudSyncNotice: String = ""

    private fun dp(value: Int) = UiKit.dp(this, value)

    private var startupFailed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            selectedTextModel = savedInstanceState?.getString(STATE_TEXT_MODEL) ?: Prefs.textModel(this)
            selectedScreenshotModel = savedInstanceState?.getString(STATE_SCREENSHOT_MODEL) ?: Prefs.screenshotModel(this)
            selectedDefaultVoice = savedInstanceState?.getString(STATE_DEFAULT_VOICE) ?: Prefs.defaultVoice(this)
            selectedDefaultProfile = savedInstanceState?.getString(STATE_DEFAULT_PROFILE) ?: Prefs.defaultProfile(this)
            keyVisible = savedInstanceState?.getBoolean(STATE_KEY_VISIBLE, false) ?: false

            val (scroll, root) = buildScreen(savedInstanceState)
            setContentView(scroll)
            UiKit.applyEdgeToEdge(this, scroll, root)
            refreshCloudSyncUi()
            if (savedInstanceState == null) {
                intent?.let { handleIncomingIntent(it) }
            }
        }.onFailure { err ->
            startupFailed = true
            showStartupError(err)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!startupFailed) {
            runCatching { handleIncomingIntent(intent) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!startupFailed) {
            runCatching { refreshHomeState() }
            if (GoogleAuth.hasPendingPkceExchange(this)) {
                runCatching { finishPendingOAuthInForeground() }
            } else {
                if (cloudSyncBusy && !GoogleAuth.isSignInInProgress()) {
                    cloudSyncBusy = false
                }
                runCatching { refreshCloudSyncUi() }
            }
        }
    }

    private fun showStartupError(err: Throwable) {
        val trace = err.stackTraceToString()
        val scroll = ScrollView(this).apply { setBackgroundColor(UiKit.BG) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(40), dp(20), dp(28))
            addView(UiKit.heading(this@MainActivity, "Startup error", 22f))
            addView(UiKit.body(this@MainActivity, err.message ?: err.javaClass.simpleName, 14f, UiKit.CORAL).apply {
                setPadding(0, dp(8), 0, dp(12))
            })
            addView(UiKit.primaryButton(this@MainActivity, "Copy crash log") {
                copyToClipboard("Crash log", trace, "Crash log copied")
            })
            addView(UiKit.body(this@MainActivity, trace, 11f, UiKit.TEXT_MUTED).apply {
                setPadding(0, dp(14), 0, 0)
            })
        }
        scroll.addView(box)
        setContentView(scroll)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (settingsMode && ::apiKeyField.isInitialized) {
            outState.putString(STATE_API_KEY, apiKeyField.text.toString())
            outState.putString(STATE_TEXT_MODEL, selectedTextModel)
            outState.putString(STATE_SCREENSHOT_MODEL, selectedScreenshotModel)
            outState.putString(STATE_DEFAULT_VOICE, selectedDefaultVoice)
            outState.putString(STATE_DEFAULT_PROFILE, selectedDefaultProfile)
            outState.putBoolean(STATE_REMEMBER_STYLE, rememberToggle.checked)
            outState.putBoolean(STATE_AUTO_GEN, autoGenerateToggle.checked)
            outState.putString(STATE_STYLE, styleField.text.toString())
            outState.putBoolean(STATE_KEY_VISIBLE, keyVisible)
        }
    }

    private fun buildScreen(savedInstanceState: Bundle?): Pair<ScrollView, LinearLayout> {
        val scroll = ScrollView(this).apply { setBackgroundColor(UiKit.BG) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        if (settingsMode) {
            buildSettingsContent(root, savedInstanceState)
        } else {
            buildHomeContent(root)
        }

        scroll.addView(root)
        return scroll to root
    }

    private fun buildHomeContent(root: LinearLayout) {
        // Hero Banner with Nano Banana artwork
        val heroCard = FrameLayout(this).apply {
            background = UiKit.roundedBox(this@MainActivity, UiKit.SURFACE, UiKit.BORDER, 22, 1)
            clipToOutline = true
        }
        heroCard.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.bg_hero_banner)
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = "Axel AI Writer studio artwork"
            },
            FrameLayout.LayoutParams(-1, -1)
        )
        heroCard.addView(
            View(this).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(
                        Color.argb(238, 7, 11, 18),
                        Color.argb(182, 7, 11, 18),
                        Color.argb(80, 7, 11, 18)
                    )
                )
            },
            FrameLayout.LayoutParams(-1, -1)
        )

        val heroOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))

            val topRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val brandBadge = FrameLayout(this@MainActivity).apply {
                    background = UiKit.roundedBox(this@MainActivity, UiKit.BG, UiKit.BORDER, 6, 1)
                    clipToOutline = true
                    addView(
                        ImageView(this@MainActivity).apply {
                            setImageResource(R.drawable.ic_axel_writer)
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            contentDescription = "Axel logo"
                        },
                        FrameLayout.LayoutParams(-1, -1)
                    )
                }
                addView(brandBadge, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
                addView(
                    UiKit.eyebrow(this@MainActivity, "YOUR WORDS · YOUR VOICE"),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                addView(UiKit.badge(this@MainActivity, "v${appVersionName()}"))
            }
            addView(topRow)

            addView(UiKit.heading(this@MainActivity, "Axel AI Writer", 29f).apply {
                setPadding(0, dp(8), 0, 0)
            })
            addView(UiKit.body(this@MainActivity, "Write with intention. Sound like yourself.", 14f, UiKit.TEXT_SECONDARY).apply {
                setPadding(0, dp(4), 0, dp(14))
            })

            val pillRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            heroStatusBadge = UiKit.badge(this@MainActivity, "")
            heroVoiceBadge = UiKit.badge(
                this@MainActivity,
                "",
                textColor = UiKit.VIOLET,
                bgColor = UiKit.VIOLET_TINT,
                strokeColor = Color.argb(90, 155, 140, 255)
            )
            pillRow.addView(heroStatusBadge, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            pillRow.addView(heroVoiceBadge)
            addView(pillRow)
        }
        heroCard.addView(heroOverlay, FrameLayout.LayoutParams(-1, -2))
        root.addView(heroCard, cardParams(bottomDp = 12))

        // First-run API key prompt (hidden once key is configured)
        val setup = UiKit.card(
            this,
            fillColor = UiKit.SURFACE_ELEVATED,
            strokeColor = Color.argb(120, 255, 181, 71)
        ).apply {
            addView(UiKit.eyebrow(this@MainActivity, "QUICK SETUP REQUIRED", UiKit.AMBER))
            addView(UiKit.body(this@MainActivity, "Connect your Gemini API key", 17f, UiKit.TEXT_PRIMARY, true).apply {
                setPadding(0, dp(6), 0, dp(4))
            })
            addView(UiKit.body(this@MainActivity, "Your key stays encrypted in Android Keystore on this device and calls Gemini directly.", 13f))
            val btnRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(12), 0, 0)
            }
            btnRow.addView(
                UiKit.primaryButton(this@MainActivity, "Add API key", UiKit.AMBER, UiKit.CYAN_DARK, 44) {
                    openSettings()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            )
            btnRow.addView(
                UiKit.secondaryButton(this@MainActivity, "Get Gemini key", heightDp = 44) {
                    safeOpenUrl("https://aistudio.google.com/apikey")
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(btnRow)
        }
        onboardingCard = setup
        root.addView(setup, cardParams(bottomDp = 12))

        root.addView(UiKit.eyebrow(this, "WRITING WORKSPACE").apply { setPadding(dp(2), dp(6), 0, dp(8)) })

        root.addView(
            actionCard(
                title = "Write or rewrite",
                subtitle = "Highlight text in any app, share, or tap Quick Tile",
                badgeLabel = "STREAMING STUDIO",
                badgeColor = UiKit.CYAN,
                badgeTint = UiKit.CYAN_TINT
            ) {
                startActivity(Intent(this, ProcessTextActivity::class.java))
            },
            cardParams(bottomDp = 10)
        )

        root.addView(
            actionCard(
                title = "Answer a screenshot",
                subtitle = "Read a message or chat image and draft your reply",
                badgeLabel = "VISION READY",
                badgeColor = UiKit.EMERALD,
                badgeTint = UiKit.EMERALD_TINT
            ) {
                pickScreenshot()
            },
            cardParams(bottomDp = 10)
        )

        // Featured Voice Studio & Plugin Add-on Card with Nano Banana Emblem
        val studioCard = UiKit.gradientCard(this).apply {
            background = UiKit.rippleBox(
                this@MainActivity,
                fillColor = UiKit.SURFACE_ELEVATED,
                strokeColor = Color.argb(120, 155, 140, 255),
                radiusDp = 18,
                strokeDp = 1,
                rippleColor = Color.argb(54, 155, 140, 255)
            )
            isClickable = true
            isFocusable = true
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val emblemFrame = FrameLayout(this@MainActivity).apply {
                background = UiKit.roundedBox(this@MainActivity, UiKit.BG, Color.argb(110, 155, 140, 255), 14, 1)
                clipToOutline = true
                addView(
                    ImageView(this@MainActivity).apply {
                        setImageResource(R.drawable.img_voice_studio)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        contentDescription = "Voice Studio emblem"
                    },
                    FrameLayout.LayoutParams(-1, -1)
                )
            }
            row.addView(emblemFrame, LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginEnd = dp(14) })

            val textCol = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                val header = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(
                        UiKit.eyebrow(this@MainActivity, "AI PLUGIN ADD-ON", UiKit.VIOLET),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    )
                    voiceCountBadge = UiKit.badge(
                        this@MainActivity,
                        "1 voice",
                        textColor = UiKit.VIOLET,
                        bgColor = UiKit.VIOLET_TINT,
                        strokeColor = Color.argb(90, 155, 140, 255)
                    )
                    addView(voiceCountBadge)
                }
                addView(header)
                addView(UiKit.body(this@MainActivity, "Voice Studio & Trainer", 17f, UiKit.TEXT_PRIMARY, true).apply {
                    setPadding(0, dp(4), 0, dp(2))
                })
                addView(UiKit.body(this@MainActivity, "Train custom voices from your samples & export Voice Packs or SKILL.md for your AI plugin.", 13f))
            }
            row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(row)
            setOnClickListener {
                startActivity(Intent(this@MainActivity, VoiceStudioActivity::class.java))
            }
        }
        root.addView(studioCard, cardParams(bottomDp = 12))

        // Daily Telemetry Card
        val meter = UiKit.card(this)
        val meterHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiKit.eyebrow(this@MainActivity, "TODAY'S TELEMETRY"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(
                UiKit.chip(this@MainActivity, "Quota", false) {
                    safeOpenUrl("https://ai.dev/rate-limit")
                }
            )
        }
        meter.addView(meterHeader)
        usageText = UiKit.body(this, "", 16f, UiKit.TEXT_PRIMARY, true).apply { setPadding(0, dp(8), 0, dp(4)) }
        meter.addView(usageText)
        usageBreakdown = UiKit.body(this, "", 12f, UiKit.TEXT_SECONDARY).apply { setPadding(0, 0, 0, dp(10)) }
        meter.addView(usageBreakdown)
        usageBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 25
            progressTintList = ColorStateList.valueOf(UiKit.CYAN)
            progressBackgroundTintList = ColorStateList.valueOf(UiKit.SURFACE_INPUT)
        }
        meter.addView(usageBar, LinearLayout.LayoutParams(-1, dp(6)))
        routingText = UiKit.body(this, "", 12f, UiKit.TEXT_MUTED).apply { setPadding(0, dp(8), 0, 0) }
        meter.addView(routingText)
        root.addView(meter, cardParams(bottomDp = 14))

        // Google Drive & Gemini Skill Sync Card (Home)
        val homeCloudWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        homeCloudContainer = homeCloudWrap
        renderCloudSyncCardInto(homeCloudWrap)
        root.addView(homeCloudWrap, cardParams(bottomDp = 14))

        // Bottom Controls
        val bottomActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottomActions.addView(
            UiKit.secondaryButton(this, "Settings & models", heightDp = 48) { openSettings() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginEnd = dp(8) }
        )
        bottomActions.addView(
            UiKit.secondaryButton(this, "Updates", heightDp = 48) { AppUpdates.check(this) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f)
        )
        root.addView(bottomActions)

        root.addView(
            UiKit.body(
                this,
                "Tip: In apps that block direct text replacement (Keep, Gmail, Instagram), use Android Share → Axel AI Writer.",
                12f,
                UiKit.TEXT_MUTED
            ).apply { setPadding(dp(2), dp(14), dp(2), 0) }
        )
    }

    private fun buildSettingsContent(root: LinearLayout, savedInstanceState: Bundle?) {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        nav.addView(UiKit.secondaryButton(this, "‹ Home", heightDp = 40) { finish() })
        nav.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        nav.addView(UiKit.badge(this, "v${appVersionName()}"))
        root.addView(nav)

        root.addView(UiKit.eyebrow(this, "CONFIGURATION"))
        root.addView(UiKit.heading(this, "Settings & Models", 26f).apply { setPadding(0, dp(4), 0, dp(4)) })
        root.addView(UiKit.body(this, "Encrypted API key, model routing, workflow defaults, and personal voice.", 13f).apply {
            setPadding(0, 0, 0, dp(16))
        })

        // 1. Gemini API Key Card
        val keyCard = UiKit.card(this)
        val keyHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiKit.eyebrow(this@MainActivity, "GEMINI API KEY"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            keyToggleChip = UiKit.chip(this@MainActivity, if (keyVisible) "Hide" else "Show", keyVisible) {
                toggleKeyVisibility()
            }
            addView(keyToggleChip)
        }
        keyCard.addView(keyHeader)

        val savedKey = savedInstanceState?.getString(STATE_API_KEY) ?: Prefs.apiKey(this)
        apiKeyField = UiKit.styledInput(this, "Paste key from Google AI Studio", savedKey, minLines = 1, secret = !keyVisible)
        if (keyVisible) {
            apiKeyField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            apiKeyField.transformationMethod = null
        }
        keyCard.addView(apiKeyField, UiKit.fullWidthWrap(10, 8, this))
        keyCard.addView(
            UiKit.body(
                this,
                "Encrypted with AES-256 Android Keystore and excluded from cloud backups.",
                12f,
                UiKit.TEXT_MUTED
            )
        )

        val keyButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        keyButtons.addView(
            UiKit.secondaryButton(this, "Verify & Sync Models", fillColor = UiKit.CYAN_TINT, textColor = UiKit.CYAN, strokeColor = UiKit.CYAN, heightDp = 44) {
                verifyAndSyncKey()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f).apply { marginEnd = dp(8) }
        )
        keyButtons.addView(
            UiKit.secondaryButton(this, "Get Key", heightDp = 44) {
                safeOpenUrl("https://aistudio.google.com/apikey")
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f)
        )
        keyCard.addView(keyButtons)

        verifyStatus = UiKit.body(this, "", 12f, UiKit.TEXT_SECONDARY).apply {
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        keyCard.addView(verifyStatus)
        root.addView(keyCard, cardParams(bottomDp = 12))

        // 2. Model Routing Card
        val modelCard = UiKit.card(this)
        val modelHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiKit.eyebrow(this@MainActivity, "MODEL ROUTING"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            modelSyncBadge = UiKit.badge(this@MainActivity, syncBadgeText())
            addView(modelSyncBadge)
        }
        modelCard.addView(modelHeader)

        textModelRow = UiKit.selectorRow(
            this,
            "TEXT MODEL",
            modelDisplayTitle(Prefs.allTextModelOptions(this), selectedTextModel),
            modelDisplaySubtitle(Prefs.allTextModelOptions(this), selectedTextModel)
        ) {
            val opts = Prefs.allTextModelOptions(this).map {
                val parts = it.label.split("•", limit = 2)
                UiKit.SelectOption(it.id, parts[0].trim(), parts.getOrElse(1) { "" }.trim())
            }
            UiKit.showChoiceDialog(this, "Select Text Model", opts, selectedTextModel) { choice ->
                selectedTextModel = choice.id
                textModelRow.titleView.text = choice.title
                textModelRow.subtitleView.text = choice.subtitle
                textModelRow.subtitleView.visibility = if (choice.subtitle.isBlank()) View.GONE else View.VISIBLE
            }
        }
        modelCard.addView(textModelRow.root, UiKit.fullWidthWrap(10, 10, this))

        screenshotModelRow = UiKit.selectorRow(
            this,
            "SCREENSHOT MODEL",
            modelDisplayTitle(Prefs.allImageModelOptions(this), selectedScreenshotModel),
            modelDisplaySubtitle(Prefs.allImageModelOptions(this), selectedScreenshotModel)
        ) {
            val opts = Prefs.allImageModelOptions(this).map {
                val parts = it.label.split("•", limit = 2)
                UiKit.SelectOption(it.id, parts[0].trim(), parts.getOrElse(1) { "" }.trim())
            }
            UiKit.showChoiceDialog(this, "Select Screenshot Model", opts, selectedScreenshotModel) { choice ->
                selectedScreenshotModel = choice.id
                screenshotModelRow.titleView.text = choice.title
                screenshotModelRow.subtitleView.text = choice.subtitle
                screenshotModelRow.subtitleView.visibility = if (choice.subtitle.isBlank()) View.GONE else View.VISIBLE
            }
        }
        modelCard.addView(screenshotModelRow.root, UiKit.fullWidthWrap(0, 8, this))

        val modelFooter = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        modelFooter.addView(
            UiKit.body(
                this,
                "Automatic remembers working models and caches 404 misses for 24h.",
                12f,
                UiKit.TEXT_MUTED
            ),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        modelFooter.addView(
            UiKit.chip(this, "Reset cache", false) {
                Prefs.clearModelRoutingCache(this)
                modelSyncBadge.text = syncBadgeText()
                Toast.makeText(this, "Fallback cache cleared", Toast.LENGTH_SHORT).show()
            }
        )
        modelCard.addView(modelFooter)
        root.addView(modelCard, cardParams(bottomDp = 12))

        // 3. Workflow Defaults Card
        val workflowCard = UiKit.card(this)
        workflowCard.addView(UiKit.eyebrow(this, "WORKFLOW DEFAULTS"))

        defaultVoiceRow = UiKit.selectorRow(
            this,
            "DEFAULT VOICE",
            voiceOptionLabel(selectedDefaultVoice),
            ""
        ) {
            val opts = buildVoiceOptions()
            UiKit.showChoiceDialog(
                this,
                "Default Voice",
                opts,
                selectedDefaultVoice,
                extraActionLabel = "+ Open Voice Studio",
                onExtraAction = { startActivity(Intent(this, VoiceStudioActivity::class.java)) }
            ) { choice ->
                selectedDefaultVoice = choice.id
                defaultVoiceRow.titleView.text = choice.title
            }
        }
        workflowCard.addView(defaultVoiceRow.root, UiKit.fullWidthWrap(10, 8, this))

        defaultProfileRow = UiKit.selectorRow(
            this,
            "DEFAULT PROFILE",
            profileOptionLabel(selectedDefaultProfile),
            ""
        ) {
            UiKit.showChoiceDialog(this, "Default Profile", PROFILE_OPTIONS, selectedDefaultProfile) { choice ->
                selectedDefaultProfile = choice.id
                defaultProfileRow.titleView.text = choice.title
            }
        }
        workflowCard.addView(defaultProfileRow.root, UiKit.fullWidthWrap(0, 10, this))

        val initialRemember = savedInstanceState?.getBoolean(STATE_REMEMBER_STYLE) ?: Prefs.rememberLastStyle(this)
        rememberToggle = UiKit.toggleRow(
            this,
            "Remember last Voice & Profile",
            "Reopen Writer with the last style you used",
            initialRemember
        )
        workflowCard.addView(rememberToggle.root, UiKit.fullWidthWrap(0, 8, this))

        val initialAuto = savedInstanceState?.getBoolean(STATE_AUTO_GEN) ?: Prefs.autoGenerateOnSelection(this)
        autoGenerateToggle = UiKit.toggleRow(
            this,
            "Auto-generate on Share / Selection",
            "Start drafting immediately when text or a screenshot arrives",
            initialAuto
        )
        workflowCard.addView(autoGenerateToggle.root)
        root.addView(workflowCard, cardParams(bottomDp = 12))

        // 4. Axel Master Voice Rules Card
        val voiceCard = UiKit.card(this)
        val voiceHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiKit.eyebrow(this@MainActivity, "AXEL VOICE RULES"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(
                UiKit.chip(this@MainActivity, "Reset default", false, UiKit.AMBER) {
                    confirmResetVoiceRules()
                }
            )
        }
        voiceCard.addView(voiceHeader)

        val savedStyle = savedInstanceState?.getString(STATE_STYLE) ?: Prefs.style(this)
        styleField = UiKit.styledInput(this, "Axel's personal voice rules", savedStyle, minLines = 7, textSizeSp = 13.5f)
        UiKit.enableInnerScroll(styleField, 14)
        voiceCard.addView(styleField, UiKit.fullWidthWrap(10, 8, this))
        voiceCard.addView(
            UiKit.body(
                this,
                "Applied whenever Voice is set to Axel. Use Voice Studio to train additional custom voices or export Voice Packs.",
                12f,
                UiKit.TEXT_MUTED
            )
        )
        voiceCard.addView(
            UiKit.secondaryButton(
                this,
                "Open in Voice Studio & Plugin Exporter",
                fillColor = UiKit.VIOLET_TINT,
                textColor = UiKit.VIOLET,
                strokeColor = UiKit.VIOLET,
                heightDp = 44
            ) {
                startActivity(Intent(this, VoiceStudioActivity::class.java))
            },
            UiKit.fullWidthWrap(10, 0, this)
        )
        root.addView(voiceCard, cardParams(bottomDp = 12))

        // Save Settings Primary CTA
        root.addView(
            UiKit.primaryButton(this, "Save settings", heightDp = 52) {
                saveSettings()
            },
            UiKit.fullWidthWrap(2, 14, this)
        )

        // Google Drive & Gemini Skill Sync Card (Settings)
        val settingsCloudWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        settingsCloudContainer = settingsCloudWrap
        renderCloudSyncCardInto(settingsCloudWrap)
        root.addView(settingsCloudWrap, cardParams(bottomDp = 14))

        // 5. App Updates & Licensing Card
        val updates = UiKit.card(this)
        updates.addView(UiKit.eyebrow(this, "APP UPDATES & LICENSING"))
        updates.addView(UiKit.body(this, "Installed version: ${appVersionName()}", 15f, UiKit.TEXT_PRIMARY, true).apply {
            setPadding(0, dp(6), 0, dp(4))
        })
        updates.addView(UiKit.body(this, "Updates preserve your encrypted API key, settings, and trained Voice Packs.", 12f, UiKit.TEXT_SECONDARY))
        val updateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        updateRow.addView(
            UiKit.secondaryButton(this, "Check for updates", heightDp = 44) {
                AppUpdates.check(this)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f).apply { marginEnd = dp(8) }
        )
        updateRow.addView(
            UiKit.secondaryButton(this, "License & EULA", heightDp = 44) {
                showLicensingDialog()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        updates.addView(updateRow)
        root.addView(updates)
    }

    private fun actionCard(
        title: String,
        subtitle: String,
        badgeLabel: String,
        badgeColor: Int,
        badgeTint: Int,
        onClick: () -> Unit
    ): View = UiKit.card(this).apply {
        background = UiKit.rippleBox(this@MainActivity, UiKit.SURFACE, UiKit.BORDER, 18, 1)
        isClickable = true
        isFocusable = true

        val top = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiKit.body(this@MainActivity, title, 18f, UiKit.TEXT_PRIMARY, true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(UiKit.badge(this@MainActivity, badgeLabel, badgeColor, badgeTint, Color.argb(90, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor))))
        }
        addView(top)
        addView(UiKit.body(this@MainActivity, subtitle, 13f, UiKit.TEXT_SECONDARY).apply {
            setPadding(0, dp(6), 0, 0)
        })
        setOnClickListener { onClick() }
    }

    private fun refreshHomeState() {
        if (settingsMode) {
            if (::modelSyncBadge.isInitialized) {
                modelSyncBadge.text = syncBadgeText()
            }
            return
        }
        if (!::usageText.isInitialized) return

        val hasKey = Prefs.apiKey(this).isNotBlank()
        onboardingCard?.visibility = if (hasKey) View.GONE else View.VISIBLE

        heroStatusBadge.text = if (hasKey) "Key ready" else "API key needed"
        heroStatusBadge.setTextColor(if (hasKey) UiKit.EMERALD else UiKit.AMBER)
        heroStatusBadge.background = UiKit.roundedBox(
            this,
            if (hasKey) UiKit.EMERALD_TINT else UiKit.AMBER_TINT,
            if (hasKey) UiKit.EMERALD else UiKit.AMBER,
            99,
            1
        )

        val activeVoiceId = Prefs.resolvedInitialVoice(this)
        heroVoiceBadge.text = "Voice: ${voiceOptionLabel(activeVoiceId)}"

        val customCount = VoiceStore.customVoices(this).size
        val totalVoices = 1 + customCount
        voiceCountBadge.text = if (totalVoices == 1) "1 master" else "$totalVoices voices"

        val usage = Prefs.usage(this)
        val totalTokens = usage.totalTokens
        usageText.text = "${usage.requests} requests  •  ~$totalTokens tokens"
        usageBreakdown.text = "Prompt: ${usage.promptTokens}  ·  Output: ${usage.outputTokens}  ·  Thinking: ${usage.thinkingTokens}"
        usageBar.progress = usage.requests.coerceAtMost(25)

        val textMode = Prefs.textModel(this)
        val synced = Prefs.discoveredModels(this).size
        val modelNote = if (textMode == Prefs.AUTO_MODEL) "Auto routing" else textMode.removePrefix("gemini-")
        val syncNote = if (synced > 0) " · $synced synced" else ""
        routingText.text = "Model: $modelNote$syncNote  ·  Local estimate + Gemini metadata"
    }

    private fun toggleKeyVisibility() {
        keyVisible = !keyVisible
        val selection = apiKeyField.selectionEnd
        if (keyVisible) {
            apiKeyField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            apiKeyField.transformationMethod = null
        } else {
            apiKeyField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            apiKeyField.transformationMethod = PasswordTransformationMethod.getInstance()
        }
        if (selection >= 0) apiKeyField.setSelection(selection.coerceAtMost(apiKeyField.text.length))
        keyToggleChip.text = if (keyVisible) "Hide" else "Show"
        UiKit.updateChip(this, keyToggleChip, keyVisible)
    }

    private fun verifyAndSyncKey() {
        val candidate = apiKeyField.text.toString().trim()
        if (candidate.isBlank()) {
            verifyStatus.visibility = View.VISIBLE
            verifyStatus.setTextColor(UiKit.AMBER)
            verifyStatus.text = "Paste your Gemini API key above first."
            return
        }
        verifyStatus.visibility = View.VISIBLE
        verifyStatus.setTextColor(UiKit.CYAN)
        verifyStatus.text = "Checking key & discovering Gemini models…"

        executor.execute {
            runCatching {
                Api.verifyKeyAndDiscoverModels(candidate)
            }.onSuccess { models ->
                Prefs.saveApiKey(this, candidate)
                Prefs.saveDiscoveredModels(this, models)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    modelSyncBadge.text = syncBadgeText()
                    verifyStatus.setTextColor(UiKit.EMERALD)
                    verifyStatus.text = if (models.isNotEmpty()) {
                        "Verified ✓  •  ${models.size} Gemini models available for your key"
                    } else {
                        "Key accepted, but no generateContent Gemini models were returned."
                    }
                }
            }.onFailure { err ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    verifyStatus.setTextColor(UiKit.CORAL)
                    verifyStatus.text = err.message ?: "Key verification failed."
                }
            }
        }
    }

    private fun confirmResetVoiceRules() {
        AlertDialog.Builder(this)
            .setTitle("Reset Axel Voice Rules?")
            .setMessage("This restores Axel's default VOICE_RULES.md template.")
            .setPositiveButton("Reset") { _, _ ->
                val defaults = Prefs.resetStyle(this)
                styleField.setText(defaults)
                Toast.makeText(this, "Restored default rules", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showLicensingDialog() {
        val eula = runCatching { assets.open("licensing/EULA.md").bufferedReader().use { it.readText() } }
            .getOrDefault("See EULA.md in the repository.")
        val notices = runCatching { assets.open("licensing/THIRD_PARTY_NOTICES.md").bufferedReader().use { it.readText() } }
            .getOrDefault("")
        val full = "$eula\n\n---\n\n$notices".trim()

        val box = ScrollView(this).apply {
            setBackgroundColor(UiKit.SURFACE)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            addView(UiKit.body(this@MainActivity, full, 12.5f, UiKit.TEXT_SECONDARY))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Licensing & Notices")
            .setView(box)
            .setPositiveButton("Close", null)
            .create()
        dialog.show()
        dialog.window?.setBackgroundDrawable(UiKit.roundedBox(this, UiKit.SURFACE, UiKit.BORDER, 18, 1))
    }

    private fun saveSettings() {
        Prefs.save(
            context = this,
            apiKey = apiKeyField.text.toString(),
            textModel = selectedTextModel,
            screenshotModel = selectedScreenshotModel,
            style = styleField.text.toString(),
            defaultVoice = selectedDefaultVoice,
            defaultProfile = selectedDefaultProfile,
            rememberLastStyle = rememberToggle.checked,
            autoGenerateOnSelection = autoGenerateToggle.checked
        )
        Toast.makeText(this, "Settings saved securely", Toast.LENGTH_SHORT).show()
    }

    private fun openSettings() {
        startActivity(Intent(this, MainActivity::class.java).putExtra("settings", true))
    }

    private fun pickScreenshot() {
        @Suppress("DEPRECATION")
        runCatching {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                },
                REQ_PICK_IMAGE
            )
        }.onFailure {
            Toast.makeText(this, "No image picker available on this device.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK && uri != null) {
            startActivity(
                Intent(this, ProcessTextActivity::class.java).apply {
                    action = Intent.ACTION_SEND
                    type = contentResolver.getType(uri) ?: "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            )
            return
        }
        if (requestCode == REQ_EXPORT_SKILL_ZIP && resultCode == RESULT_OK && uri != null) {
            runCatching {
                val files = GeminiSkillSync.buildMatchMyWritingStyleSkill(this)
                val zipBytes = GeminiSkillSync.buildMatchMyWritingStyleZipBytes(files)
                contentResolver.openOutputStream(uri)?.use { it.write(zipBytes) }
                    ?: error("Could not open destination file.")
                cloudSyncNotice = "Exported match-my-writing-style.zip (ready for Windows / Gemini CLI)."
                refreshCloudSyncUi()
                android.widget.Toast.makeText(this, cloudSyncNotice, android.widget.Toast.LENGTH_LONG).show()
            }.onFailure { err ->
                showCloudAlert("Export SKILL .zip", err.message ?: "Failed to export match-my-writing-style.zip.")
            }
            return
        }
        if (requestCode == REQ_IMPORT_SKILL_MD && resultCode == RESULT_OK && uri != null) {
            runCatching {
                val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Could not read selected SKILL.md file.")
                val parsed = GeminiSkillSync.parseMatchMyWritingStyleSkill(raw)
                applyImportedSkill(parsed)
            }.onFailure { err ->
                showCloudAlert("Import SKILL.md", err.message ?: "Could not parse SKILL.md.")
            }
        }
    }

    private fun handleIncomingIntent(incoming: Intent) {
        val uri = incoming.data ?: return
        if (uri.scheme != "axel-writer") return
        when (uri.host) {
            "auth-bridge" -> {
                val result = GoogleAuth.tryCompleteFromBridgeUri(this, uri) ?: return
                if (!result.ok) {
                    cloudSyncNotice = result.error ?: "Google connection via Web Studio failed."
                    refreshCloudSyncUi()
                    showCloudAlert("Web Studio Bridge", cloudSyncNotice)
                    return
                }
                cloudSyncNotice = "Connected as ${result.email ?: "Google account"} via Web Studio. Checking Google Drive…"
                refreshCloudSyncUi()
                triggerPullFromDrive(autoAfterSignIn = true, connectedEmail = result.email)
            }
            "oauth-callback", "oauth-done" -> {
                if (GoogleAuth.hasPendingPkceExchange(this)) {
                    finishPendingOAuthInForeground()
                } else {
                    val st = GoogleAuth.status(this)
                    cloudSyncBusy = false
                    if (st.connected) {
                        cloudSyncNotice = "Connected as ${st.email ?: "Google account"}."
                        refreshCloudSyncUi()
                        if (Prefs.lastDriveSyncedAt(this).isNullOrBlank()) {
                            triggerPullFromDrive(autoAfterSignIn = true, connectedEmail = st.email)
                        }
                    } else {
                        cloudSyncNotice = "Returned from Google sign-in."
                        refreshCloudSyncUi()
                        android.widget.Toast.makeText(this, cloudSyncNotice, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
            "rewrite" -> {
                val initialText = uri.getQueryParameter("text").orEmpty()
                val initialAction = uri.getQueryParameter("action").orEmpty()
                startActivity(
                    Intent(this, ProcessTextActivity::class.java).apply {
                        if (initialText.isNotBlank()) putExtra(ProcessTextActivity.EXTRA_INITIAL_TEXT, initialText)
                        if (initialAction.isNotBlank()) putExtra(ProcessTextActivity.EXTRA_INITIAL_ACTION, initialAction)
                    }
                )
            }
        }
    }

    private fun refreshCloudSyncUi() {
        homeCloudContainer?.let { renderCloudSyncCardInto(it) }
        settingsCloudContainer?.let { renderCloudSyncCardInto(it) }
    }

    private fun renderCloudSyncCardInto(container: LinearLayout) {
        container.removeAllViews()
        val card = UiKit.card(this)
        card.addView(UiKit.eyebrow(this, "GOOGLE DRIVE & GEMINI SKILL SYNC"))

        val status = GoogleAuth.status(this)
        val lastSync = Prefs.lastDriveSyncedAt(this).orEmpty()
        val headline = if (status.connected) {
            val via = if (status.viaWebBridge) "Web Bridge" else "PKCE Loopback"
            "Connected: ${status.email ?: "Google account"} ($via)"
        } else {
            "Cross-device sync offline — connect Google Drive to share voices with Windows & Gemini CLI"
        }
        card.addView(UiKit.body(this, headline, 14f, UiKit.TEXT_PRIMARY, true).apply {
            setPadding(0, dp(6), 0, dp(4))
        })

        val oauthDesc = if (status.oauthConfigured) {
            "OAuth client (${status.oauthSource}): ${status.oauthPreview ?: "configured"}"
        } else {
            "No bundled Desktop OAuth Client ID — use Quick Connect via Web Studio or add a custom Client ID."
        }
        val syncLine = if (lastSync.isNotBlank()) {
            "Last Drive sync: ${formatSyncTimeLabel(lastSync)}  •  $oauthDesc"
        } else {
            "Last Drive sync: Never synced yet  •  $oauthDesc"
        }
        card.addView(UiKit.body(this, syncLine, 12f, UiKit.TEXT_SECONDARY))

        if (cloudSyncNotice.isNotBlank()) {
            card.addView(UiKit.body(this, cloudSyncNotice, 12f, UiKit.TEXT_PRIMARY).apply {
                setPadding(0, dp(6), 0, 0)
            })
        }

        val primaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        if (status.connected) {
            primaryRow.addView(
                UiKit.primaryButton(this, if (cloudSyncBusy) "Syncing…" else "Pull & Merge", heightDp = 44) {
                    if (!cloudSyncBusy) triggerPullFromDrive()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f).apply { marginEnd = dp(8) }
            )
            primaryRow.addView(
                UiKit.secondaryButton(this, "Save to Drive", heightDp = 44) {
                    if (!cloudSyncBusy) confirmPushToDrive()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        } else if (status.oauthConfigured) {
            primaryRow.addView(
                UiKit.primaryButton(this, if (cloudSyncBusy) "Cancel & Retry Sign-In" else "Sign in with Google", heightDp = 44) {
                    if (cloudSyncBusy) {
                        GoogleAuth.cancelPendingPkceSignIn(this)
                        cloudSyncBusy = false
                    }
                    startPkceGoogleSignIn()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f).apply { marginEnd = dp(8) }
            )
            primaryRow.addView(
                UiKit.secondaryButton(this, "Web Studio Bridge", heightDp = 44) {
                    startWebBridgeFlow()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        } else {
            primaryRow.addView(
                UiKit.primaryButton(this, "Quick Connect via Web Studio", heightDp = 44) {
                    startWebBridgeFlow()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f).apply { marginEnd = dp(8) }
            )
            primaryRow.addView(
                UiKit.secondaryButton(this, "Custom OAuth ID", heightDp = 44) {
                    showOAuthBridgeConfigDialog()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        card.addView(primaryRow)

        val skillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        skillRow.addView(
            UiKit.secondaryButton(this, "Export SKILL .zip", heightDp = 42) {
                launchExportSkillZip()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        skillRow.addView(
            UiKit.secondaryButton(this, "Import SKILL.md", heightDp = 42) {
                launchImportSkillMd()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        card.addView(skillRow)

        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        footerRow.addView(
            UiKit.secondaryButton(this, "OAuth & Studio URL", heightDp = 40) {
                showOAuthBridgeConfigDialog()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                if (status.connected) marginEnd = dp(8)
            }
        )
        if (status.connected) {
            footerRow.addView(
                UiKit.secondaryButton(this, "Sign out", heightDp = 40) {
                    confirmGoogleSignOut()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f)
            )
        }
        card.addView(footerRow)

        container.addView(card)
    }

    private fun startWebBridgeFlow() {
        cloudSyncNotice = "Opening Web Studio Quick Connect in your browser…"
        refreshCloudSyncUi()
        GoogleAuth.startWebStudioBridgeSignIn(this)
    }

    private fun startPkceGoogleSignIn() {
        if (cloudSyncBusy) return
        cloudSyncBusy = true
        cloudSyncNotice = "Waiting for Google sign-in in your browser…"
        refreshCloudSyncUi()
        GoogleAuth.startPkceLoopbackSignIn(this, includeGmail = true) { result ->
            handlePkceSignInResult(result)
        }
    }

    private fun finishPendingOAuthInForeground() {
        cloudSyncBusy = true
        cloudSyncNotice = "Finishing Google sign-in…"
        refreshCloudSyncUi()
        GoogleAuth.completePendingPkceExchange(this) { result ->
            handlePkceSignInResult(result)
        }
    }

    private fun handlePkceSignInResult(result: GoogleAuth.SignInResult) {
        cloudSyncBusy = false
        if (!result.ok) {
            cloudSyncNotice = result.error ?: "Google sign-in cancelled or failed."
            refreshCloudSyncUi()
            showCloudAlert("Google Sign-In", cloudSyncNotice)
        } else {
            cloudSyncNotice = "Signed in as ${result.email ?: "Google account"}. Checking Google Drive…"
            refreshCloudSyncUi()
            triggerPullFromDrive(autoAfterSignIn = true, connectedEmail = result.email)
        }
    }

    private fun triggerPullFromDrive(autoAfterSignIn: Boolean = false, connectedEmail: String? = null) {
        if (cloudSyncBusy) return
        cloudSyncBusy = true
        cloudSyncNotice = "Pulling settings & Voice Packs from Google Drive…"
        refreshCloudSyncUi()
        Thread {
            val outcome = runCatching { DriveSync.pullAndMergeFromDrive(applicationContext) }
            runOnUiThread {
                cloudSyncBusy = false
                outcome.onSuccess { res ->
                    selectedTextModel = Prefs.textModel(this)
                    selectedScreenshotModel = Prefs.screenshotModel(this)
                    selectedDefaultVoice = Prefs.defaultVoice(this)
                    selectedDefaultProfile = Prefs.defaultProfile(this)
                    runCatching { refreshHomeState() }

                    cloudSyncNotice = if (!res.found) {
                        val prefix = if (autoAfterSignIn && !connectedEmail.isNullOrBlank()) "Connected as $connectedEmail. " else ""
                        "${prefix}No Drive sync bundle found yet — tap 'Save to Drive' to publish your local setup."
                    } else {
                        val localNote = if (res.hasLocalNewerAdditions) " (kept newer local additions)" else ""
                        val by = res.updatedBy?.let { " from $it" }.orEmpty()
                        "Merged ${res.mergedVoicesCount} Voice Pack(s) and ${res.learnedSamplesCount} sample(s)$by$localNote."
                    }
                    refreshCloudSyncUi()
                    android.widget.Toast.makeText(this, cloudSyncNotice, android.widget.Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    cloudSyncNotice = err.message ?: "Google Drive pull failed."
                    refreshCloudSyncUi()
                    showCloudAlert("Google Drive Sync", cloudSyncNotice)
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun confirmPushToDrive() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Save to Google Drive?")
            .setMessage("Uploads your Axel Style Rules, Custom Voice Packs, learned samples, and updates match-my-writing-style/SKILL.md in Google Drive.")
            .setPositiveButton("Upload") { _, _ ->
                if (cloudSyncBusy) return@setPositiveButton
                cloudSyncBusy = true
                cloudSyncNotice = "Uploading settings & match-my-writing-style to Google Drive…"
                refreshCloudSyncUi()
                Thread {
                    val outcome = runCatching { DriveSync.pushToDrive(applicationContext) }
                    runOnUiThread {
                        cloudSyncBusy = false
                        outcome.onSuccess { res ->
                            cloudSyncNotice = "Saved ${res.voiceCount} custom Voice Pack(s) & match-my-writing-style to Google Drive."
                            refreshCloudSyncUi()
                            android.widget.Toast.makeText(this, cloudSyncNotice, android.widget.Toast.LENGTH_LONG).show()
                        }.onFailure { err ->
                            cloudSyncNotice = err.message ?: "Google Drive upload failed."
                            refreshCloudSyncUi()
                            showCloudAlert("Save to Drive", cloudSyncNotice)
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showOAuthBridgeConfigDialog() {
        val cfg = GoogleAuth.effectiveOAuthConfig(this)
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        wrapper.addView(UiKit.body(this, "Web Studio Bridge URL (used for Quick Connect)", 12f, UiKit.TEXT_SECONDARY, true))
        val studioInput = android.widget.EditText(this).apply {
            setText(Prefs.studioBridgeUrl(this@MainActivity))
            hint = Prefs.DEFAULT_STUDIO_BRIDGE_URL
            setSingleLine(true)
        }
        wrapper.addView(studioInput)

        wrapper.addView(UiKit.body(this, "Custom Google Desktop OAuth Client ID (optional)", 12f, UiKit.TEXT_SECONDARY, true).apply {
            setPadding(0, dp(10), 0, 0)
        })
        val clientIdInput = android.widget.EditText(this).apply {
            if (cfg.source == "custom") setText(cfg.clientId)
            hint = "123456789-abc.apps.googleusercontent.com"
            setSingleLine(true)
        }
        wrapper.addView(clientIdInput)

        wrapper.addView(UiKit.body(this, "Desktop Client Secret (optional)", 12f, UiKit.TEXT_SECONDARY, true).apply {
            setPadding(0, dp(10), 0, 0)
        })
        val clientSecretInput = android.widget.EditText(this).apply {
            hint = "Leave blank if using Web Studio Bridge"
            setSingleLine(true)
        }
        wrapper.addView(clientSecretInput)

        android.app.AlertDialog.Builder(this)
            .setTitle("Google OAuth & Studio Bridge")
            .setView(wrapper)
            .setPositiveButton("Save") { _, _ ->
                val url = studioInput.text.toString().trim().ifBlank { Prefs.DEFAULT_STUDIO_BRIDGE_URL }
                Prefs.saveStudioBridgeUrl(this, url)
                val customId = clientIdInput.text.toString().trim()
                val customSecret = clientSecretInput.text.toString().trim()
                if (customId.isNotBlank()) {
                    runCatching {
                        GoogleAuth.saveCustomOAuthConfig(this, customId, customSecret)
                    }.onFailure { err ->
                        showCloudAlert("Invalid OAuth Client ID", err.message ?: "Check your Client ID format.")
                    }
                }
                cloudSyncNotice = "Updated Web Studio / OAuth configuration."
                refreshCloudSyncUi()
            }
            .setNeutralButton("Reset Custom") { _, _ ->
                GoogleAuth.clearCustomOAuthConfig(this)
                Prefs.saveStudioBridgeUrl(this, Prefs.DEFAULT_STUDIO_BRIDGE_URL)
                cloudSyncNotice = "Reset to default Web Studio URL and bundled OAuth settings."
                refreshCloudSyncUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmGoogleSignOut() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Sign out of Google?")
            .setMessage("Removes your Google Drive & Gmail tokens from this Android device. Your local Voice Packs remain saved.")
            .setPositiveButton("Sign out") { _, _ ->
                GoogleAuth.signOut(this)
                cloudSyncNotice = "Signed out of Google Drive."
                refreshCloudSyncUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Suppress("DEPRECATION")
    private fun launchExportSkillZip() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "match-my-writing-style.zip")
        }
        startActivityForResult(intent, REQ_EXPORT_SKILL_ZIP)
    }

    @Suppress("DEPRECATION")
    private fun launchImportSkillMd() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/markdown", "text/plain", "application/octet-stream"))
        }
        startActivityForResult(intent, REQ_IMPORT_SKILL_MD)
    }

    private fun applyImportedSkill(parsed: GeminiSkillSync.ParsedSkillImport) {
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
        selectedTextModel = Prefs.textModel(this)
        selectedScreenshotModel = Prefs.screenshotModel(this)
        selectedDefaultVoice = Prefs.defaultVoice(this)
        selectedDefaultProfile = Prefs.defaultProfile(this)
        runCatching { refreshHomeState() }
        cloudSyncNotice = "Imported ${parsed.mode} SKILL.md (${merged.customVoices.size} custom Voice Pack(s))."
        refreshCloudSyncUi()
        android.widget.Toast.makeText(this, cloudSyncNotice, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun showCloudAlert(title: String, message: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun formatSyncTimeLabel(iso: String): String {
        val clean = iso.trim()
        return if (clean.length >= 16) clean.substring(0, 16).replace('T', ' ') + " UTC" else clean
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildVoiceOptions(): List<UiKit.SelectOption> {
        val builtIn = listOf(
            UiKit.SelectOption("axel", "Axel", "Your saved personal master voice"),
            UiKit.SelectOption("standard", "Standard", "Neutral, clear human voice"),
            UiKit.SelectOption("gen_x", "Gen X", "Practical, direct, low on hype"),
            UiKit.SelectOption("millennial", "Millennial", "Conversational, warm, clear"),
            UiKit.SelectOption("gen_z", "Gen-Z", "Current, concise, expressive"),
            UiKit.SelectOption("teenager", "Teenager", "Informal, candid, direct")
        )
        val custom = VoiceStore.customVoices(this).map {
            UiKit.SelectOption(it.id, "${it.name} (Trained)", it.roleTag.ifBlank { it.summary.take(56) })
        }
        return listOf(builtIn.first()) + custom + builtIn.drop(1)
    }

    private fun voiceOptionLabel(id: String): String {
        VoiceStore.findCustomVoice(this, id)?.let { return it.name }
        return when (id) {
            "axel" -> "Axel"
            "gen_x" -> "Gen X"
            "millennial" -> "Millennial"
            "gen_z" -> "Gen-Z"
            "teenager" -> "Teenager"
            else -> "Standard"
        }
    }

    private fun profileOptionLabel(id: String): String =
        PROFILE_OPTIONS.firstOrNull { it.id == id }?.title ?: "Natural"

    private fun modelDisplayTitle(options: List<Prefs.ModelOption>, id: String): String {
        val label = options.firstOrNull { it.id == id }?.label ?: "Automatic"
        return label.substringBefore("•").trim()
    }

    private fun modelDisplaySubtitle(options: List<Prefs.ModelOption>, id: String): String {
        val label = options.firstOrNull { it.id == id }?.label ?: return ""
        return if ('•' in label) label.substringAfter("•").trim() else ""
    }

    private fun syncBadgeText(): String {
        val count = Prefs.discoveredModels(this).size
        return if (count > 0) "$count synced" else "Catalog mode"
    }

    private fun cardParams(bottomDp: Int = 10) =
        LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(bottomDp)
        }

    companion object {
        private const val REQ_PICK_IMAGE = 42
        private const val REQ_EXPORT_SKILL_ZIP = 43
        private const val REQ_IMPORT_SKILL_MD = 44
        private const val STATE_API_KEY = "state_api_key"
        private const val STATE_TEXT_MODEL = "state_text_model"
        private const val STATE_SCREENSHOT_MODEL = "state_screenshot_model"
        private const val STATE_DEFAULT_VOICE = "state_default_voice"
        private const val STATE_DEFAULT_PROFILE = "state_default_profile"
        private const val STATE_REMEMBER_STYLE = "state_remember_style"
        private const val STATE_AUTO_GEN = "state_auto_gen"
        private const val STATE_STYLE = "state_style"
        private const val STATE_KEY_VISIBLE = "state_key_visible"

        val PROFILE_OPTIONS = listOf(
            UiKit.SelectOption("natural", "Natural", "Keep the selected voice natural and believable"),
            UiKit.SelectOption("professional", "Professional", "Competent, polished and human"),
            UiKit.SelectOption("polite_firm", "Polite but firm", "Calm, respectful, unmistakable boundary"),
            UiKit.SelectOption("comedian", "Comedian", "Noticeably witty while preserving facts"),
            UiKit.SelectOption("poetical", "Poetical", "Lyrical imagery and rhythm"),
            UiKit.SelectOption("political", "Political", "Persuasive public-statement framing"),
            UiKit.SelectOption("romantic", "Romantic", "Warm, affectionate and intentional"),
            UiKit.SelectOption("in_love", "In love", "Openly loving and sincere"),
            UiKit.SelectOption("hopeless", "Hopeless", "Darkly resigned while keeping facts")
        )
    }
}
