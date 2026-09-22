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
import android.widget.*

class MainActivity : Activity() {
    private val bg = Color.rgb(8, 13, 24)
    private val panel = Color.rgb(18, 27, 43)
    private val panelSoft = Color.rgb(22, 34, 53)
    private val cyan = Color.rgb(92, 220, 226)
    private val muted = Color.rgb(158, 177, 200)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private lateinit var usageText: TextView
    private lateinit var usageBar: ProgressBar
    private lateinit var apiKey: EditText
    private lateinit var model: Spinner
    private lateinit var style: EditText

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); window.statusBarColor = bg; window.navigationBarColor = Color.rgb(5, 9, 17); setContentView(buildScreen()) }
    override fun onResume() { super.onResume(); refreshUsage() }

    private fun buildScreen(): View {
        val scroll = ScrollView(this).apply { setBackgroundColor(bg) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(22), dp(20), dp(34)) }
        root.addView(text("PERSONAL WRITING TOOL", 11f, cyan, true).apply { letterSpacing = .14f })
        root.addView(text("Axel AI Writer", 32f, Color.WHITE, true).apply { setPadding(0, dp(5), 0, 0) })
        root.addView(text("Write it like me.\nAnswer it clearly. Put it back where it came from.", 17f, muted, false).apply { setPadding(0, dp(8), 0, dp(20)); setLineSpacing(0f, 1.08f) })

        val meter = card()
        meter.addView(text("TODAY'S USAGE", 11f, cyan, true))
        usageText = text("", 16f, Color.WHITE, true).apply { setPadding(0, dp(7), 0, dp(8)) }
        meter.addView(usageText)
        usageBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 20; progress = 0; progressTintList = ColorStateList.valueOf(cyan) }
        meter.addView(usageBar, LinearLayout.LayoutParams(-1, dp(6)))
        meter.addView(text("Local estimate only. Google controls the real quota.", 12f, muted, false).apply { setPadding(0, dp(7), 0, 0) })
        meter.addView(smallButton("CHECK GOOGLE QUOTA") { openUrl("https://ai.dev/rate-limit") }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(12) })
        root.addView(meter, cardParams())

        root.addView(text("START HERE", 11f, cyan, true).apply { setPadding(0, dp(24), 0, dp(8)) })
        root.addView(actionCard("Answer selected text", "Write the reply I should send", "Select text in another app → Axel AI Writer"))
        root.addView(actionCard("Answer a screenshot", "Read a comment and draft the answer", "Choose an image from your phone"))

        root.addView(text("SETTINGS", 11f, cyan, true).apply { setPadding(0, dp(26), 0, dp(8)) })
        val settings = card()
        settings.addView(label("GEMINI API KEY"))
        apiKey = field("Paste a new key from Google AI Studio", true, Prefs.apiKey(this)); settings.addView(apiKey, fieldParams())
        settings.addView(text("Kept on this phone. Sent directly to Gemini.", 12f, muted, false).apply { setPadding(0, dp(6), 0, dp(14)) })
        settings.addView(label("MODEL"))
        model = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, Prefs.MODEL_OPTIONS.map { it.label })
            setSelection(Prefs.MODEL_OPTIONS.indexOfFirst { it.id == Prefs.model(this@MainActivity) }.coerceAtLeast(0))
        }
        settings.addView(model, fieldParams())
        settings.addView(text("Automatic uses Flash-Lite for normal work and a stronger model for custom instructions. All listed models support this app's text workflow.", 12f, muted, false).apply { setPadding(0, dp(6), 0, dp(14)) })
        settings.addView(label("YOUR VOICE RULES"))
        style = field("Your voice rules", false, Prefs.style(this), 9); settings.addView(style, fieldParams())
        settings.addView(smallButton("SAVE SETTINGS") { saveSettings() }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(14) })
        root.addView(settings, cardParams())
        root.addView(text("Select text in any app and choose Axel AI Writer. Axel will return the result to the original field when that app supports replacement. Otherwise use Copy.", 13f, muted, false).apply { setPadding(dp(2), dp(18), dp(2), 0); setLineSpacing(0f, 1.08f) })
        scroll.addView(root); return scroll
    }

    private fun actionCard(title: String, subtitle: String, hint: String): View {
        val box = card(); box.addView(text(title, 18f, Color.WHITE, true)); box.addView(text(subtitle, 14f, muted, false).apply { setPadding(0, dp(4), 0, dp(10)) }); box.addView(text(hint, 12f, cyan, false))
        box.setOnClickListener { if (title.startsWith("Answer a")) pickScreenshot() else Toast.makeText(this, "Select text in another app, then choose Axel AI Writer", Toast.LENGTH_LONG).show() }
        return box.apply { isClickable = true }
    }
    private fun pickScreenshot() { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }, 42) }
    private fun refreshUsage() { if (!::usageText.isInitialized) return; val u = Prefs.usage(this); val estimated = ((u.inputChars + u.outputChars) / 4).coerceAtLeast(0); usageText.text = "${u.requests} requests today  •  ~${estimated} tokens sent"; usageBar.progress = u.requests.coerceAtMost(20) }
    private fun saveSettings() { Prefs.save(this, apiKey.text.toString(), Prefs.MODEL_OPTIONS[model.selectedItemPosition].id, style.text.toString()); Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show(); refreshUsage() }
    private fun openUrl(url: String) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    private fun text(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply { text = value; textSize = size; setTextColor(color); typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
    private fun label(value: String) = text(value, 11f, cyan, true).apply { setPadding(0, dp(9), 0, dp(6)) }
    private fun field(hintValue: String, secret: Boolean, value: String, lines: Int = 1) = EditText(this).apply { hint = hintValue; setText(value); setTextColor(Color.WHITE); setHintTextColor(Color.rgb(112, 133, 158)); minLines = lines; gravity = Gravity.TOP; setPadding(dp(13), dp(12), dp(13), dp(12)); background = rounded(panelSoft, 12); if (lines == 1) setSingleLine(true); if (secret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
    private fun card() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)); background = rounded(panel, 18) }
    private fun smallButton(value: String, action: () -> Unit) = Button(this).apply { text = value; textSize = 12f; setTextColor(Color.WHITE); setOnClickListener { action() }; background = rounded(Color.rgb(39, 71, 82), 12) }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun cardParams() = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
    private fun fieldParams() = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) { super.onActivityResult(requestCode, resultCode, data); if (requestCode == 42 && resultCode == RESULT_OK && data?.data != null) startActivity(Intent(this, ProcessTextActivity::class.java).apply { action = Intent.ACTION_SEND; type = contentResolver.getType(data.data!!) ?: "image/jpeg"; putExtra(Intent.EXTRA_STREAM, data.data); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }) }
}
