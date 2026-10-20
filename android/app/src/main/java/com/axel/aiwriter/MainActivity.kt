package com.axel.aiwriter

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val bg = Color.rgb(11, 16, 24)
    private val panel = Color.rgb(18, 27, 43)
    private val panelSoft = Color.rgb(22, 34, 53)
    private val cyan = Color.rgb(92, 220, 226)
    private val muted = Color.rgb(158, 177, 200)

    private lateinit var usageText: TextView
    private lateinit var usageBar: ProgressBar
    private lateinit var apiKey: EditText
    private lateinit var textModel: Spinner
    private lateinit var screenshotModel: Spinner
    private lateinit var style: EditText
    private val settingsMode get() = intent.getBooleanExtra("settings", false)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = Color.rgb(5, 9, 17)
        setContentView(buildScreen())
    }

    override fun onResume() {
        super.onResume()
        refreshUsage()
    }

    private fun buildScreen(): View {
        val scroll = ScrollView(this).apply { setBackgroundColor(bg) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(34))
        }

        root.addView(text("YOUR WORDS. YOUR VOICE.", 11f, cyan, true).apply { letterSpacing = .12f })
        root.addView(text("Axel AI Writer", 32f, Color.WHITE, true).apply { setPadding(0, dp(5), 0, 0) })
        root.addView(
            text(if (settingsMode) "Models, personal voice, and app updates." else "Write with intention. Sound like yourself.", 17f, muted, false).apply {
                setPadding(0, dp(8), 0, dp(20))
                setLineSpacing(0f, 1.08f)
            }
        )

        if (!settingsMode) {
        val meter = card()
        meter.addView(text("TODAY'S USAGE", 11f, cyan, true))
        usageText = text("", 16f, Color.WHITE, true).apply { setPadding(0, dp(7), 0, dp(8)) }
        meter.addView(usageText)
        usageBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 20
            progressTintList = ColorStateList.valueOf(cyan)
        }
        meter.addView(usageBar, LinearLayout.LayoutParams(-1, dp(6)))
        meter.addView(text("Local estimate only. Google controls the real quota.", 12f, muted, false).apply { setPadding(0, dp(7), 0, 0) })
        meter.addView(smallButton("CHECK GOOGLE QUOTA") { openUrl("https://ai.dev/rate-limit") }, buttonLayout(48, 12))
        root.addView(meter, cardParams())

        root.addView(text("START HERE", 11f, cyan, true).apply { setPadding(0, dp(24), 0, dp(8)) })
        root.addView(actionCard("Write or rewrite", "Paste text, or share it from another app", "Defaults to Rewrite + Axel + Natural"))
        root.addView(actionCard("Answer a screenshot", "Read a message or comment and draft the reply", "Defaults to Answer + Axel + Natural"))

        root.addView(smallButton("Settings & updates") {
            startActivity(Intent(this, MainActivity::class.java).putExtra("settings", true))
        }, buttonLayout(52, 16))
        }

        if (settingsMode) {
        root.addView(text("SETTINGS", 11f, cyan, true).apply { setPadding(0, dp(26), 0, dp(8)) })
        val settings = card()
        settings.addView(label("GEMINI API KEY"))
        apiKey = field("Paste a key from Google AI Studio", true, Prefs.apiKey(this))
        settings.addView(apiKey, fieldParams())
        settings.addView(text("Stored on this phone and sent directly to Gemini.", 12f, muted, false).apply { setPadding(0, dp(6), 0, dp(14)) })

        settings.addView(label("TEXT MODEL"))
        textModel = modelSpinner(Prefs.TEXT_MODEL_OPTIONS, Prefs.textModel(this))
        settings.addView(textModel, fieldParams())
        settings.addView(label("SCREENSHOT MODEL"))
        screenshotModel = modelSpinner(Prefs.IMAGE_MODEL_OPTIONS, Prefs.screenshotModel(this))
        settings.addView(screenshotModel, fieldParams())
        settings.addView(
            text("Automatic tries the latest compatible model first, then falls back through the full compatible catalog when a model is unavailable or quota-limited.", 12f, muted, false).apply {
                setPadding(0, dp(6), 0, dp(14))
            }
        )

        settings.addView(label("AXEL VOICE RULES"))
        style = field("Axel's personal voice rules", false, Prefs.style(this), 9)
        settings.addView(style, fieldParams())
        settings.addView(text("These rules apply only when Voice is set to Axel.", 12f, muted, false).apply { setPadding(0, dp(6), 0, 0) })
        settings.addView(smallButton("SAVE SETTINGS") { saveSettings() }, buttonLayout(52, 14))
        root.addView(settings, cardParams())
        val updates = card()
        val info = packageManager.getPackageInfo(packageName, 0)
        updates.addView(label("APP UPDATES"))
        updates.addView(text("Installed: ${info.versionName}", 16f, Color.WHITE, true))
        updates.addView(smallButton("CHECK FOR UPDATES") { AppUpdates.check(this) }, buttonLayout(52, 12))
        updates.addView(text("Updates keep your saved settings. Android asks before installation.", 13f, muted, false))
        root.addView(updates, cardParams())
        }

        root.addView(
            text("If an app cannot replace selected text, share it to Axel instead. The result can always be copied back.", 13f, muted, false).apply {
                setPadding(dp(2), dp(18), dp(2), 0)
                setLineSpacing(0f, 1.08f)
            }
        )
        scroll.addView(root)
        return scroll
    }

    private fun actionCard(title: String, subtitle: String, hint: String): View {
        val box = card()
        box.addView(text(title, 18f, Color.WHITE, true))
        box.addView(text(subtitle, 14f, muted, false).apply { setPadding(0, dp(4), 0, dp(10)) })
        box.addView(text(hint, 12f, cyan, false))
        box.setOnClickListener {
            if (title.startsWith("Answer")) pickScreenshot()
            else startActivity(Intent(this, ProcessTextActivity::class.java))
        }
        return box.apply { isClickable = true }
    }

    private fun pickScreenshot() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            },
            42
        )
    }

    private fun modelSpinner(options: List<Prefs.ModelOption>, selectedId: String) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, options.map { it.label })
        setSelection(options.indexOfFirst { it.id == selectedId }.coerceAtLeast(0))
    }

    private fun refreshUsage() {
        if (!::usageText.isInitialized) return
        val usage = Prefs.usage(this)
        val estimatedTokens = ((usage.inputChars + usage.outputChars) / 4).coerceAtLeast(0)
        usageText.text = "${usage.requests} requests today  •  ~$estimatedTokens tokens"
        usageBar.progress = usage.requests.coerceAtMost(20)
    }

    private fun saveSettings() {
        Prefs.save(
            this,
            apiKey.text.toString(),
            Prefs.TEXT_MODEL_OPTIONS[textModel.selectedItemPosition].id,
            Prefs.IMAGE_MODEL_OPTIONS[screenshotModel.selectedItemPosition].id,
            style.text.toString()
        )
        Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
        refreshUsage()
    }

    private fun openUrl(url: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun text(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun label(value: String) = text(value, 11f, cyan, true).apply { setPadding(0, dp(9), 0, dp(6)) }

    private fun field(hintValue: String, secret: Boolean, value: String, lines: Int = 1) = EditText(this).apply {
        hint = hintValue
        setText(value)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.rgb(112, 133, 158))
        minLines = lines
        gravity = Gravity.TOP
        setPadding(dp(13), dp(12), dp(13), dp(12))
        background = rounded(panelSoft, 12)
        if (lines == 1) setSingleLine(true)
        if (secret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(panel, 18)
    }

    private fun smallButton(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        textSize = 12f
        setTextColor(Color.WHITE)
        setOnClickListener { action() }
        background = rounded(Color.rgb(39, 71, 82), 12)
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun cardParams() = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
    private fun fieldParams() = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun buttonLayout(height: Int, margin: Int) = LinearLayout.LayoutParams(-1, dp(height)).apply { topMargin = dp(margin) }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == 42 && resultCode == RESULT_OK && uri != null) {
            startActivity(
                Intent(this, ProcessTextActivity::class.java).apply {
                    action = Intent.ACTION_SEND
                    type = contentResolver.getType(uri) ?: "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            )
        }
    }
}

