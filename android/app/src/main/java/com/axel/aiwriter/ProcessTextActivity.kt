package com.axel.aiwriter

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.Html
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class ProcessTextActivity : Activity() {
    private data class Choice(val label: String, val id: String)

    private val executor = Executors.newSingleThreadExecutor()
    private val actions = listOf(
        Choice("Rewrite", "rewrite"),
        Choice("Answer", "answer"),
        Choice("Make shorter", "shorter"),
        Choice("Fix English", "fix_english"),
        Choice("Translate", "translate"),
        Choice("Custom", "custom")
    )
    private val voices = listOf(
        Choice("Axel", "axel"),
        Choice("Standard", "standard"),
        Choice("Gen X", "gen_x"),
        Choice("Millennial", "millennial"),
        Choice("Gen-Z", "gen_z"),
        Choice("Teenager", "teenager")
    )
    private val profiles = listOf(
        Choice("Natural", "natural"),
        Choice("Professional", "professional"),
        Choice("Polite but firm", "polite_firm"),
        Choice("Comedian", "comedian"),
        Choice("Poetical", "poetical"),
        Choice("Political", "political"),
        Choice("Romantic", "romantic"),
        Choice("In love", "in_love"),
        Choice("Hopeless", "hopeless")
    )

    private lateinit var source: EditText
    private lateinit var result: EditText
    private lateinit var instructions: EditText
    private lateinit var styleContainer: LinearLayout
    private lateinit var styleSummary: TextView
    private lateinit var outputPanel: LinearLayout
    private lateinit var screenScroll: ScrollView
    private lateinit var status: TextView
    private lateinit var generate: Button
    private lateinit var actionSpinner: Spinner
    private lateinit var voiceSpinner: Spinner
    private lateinit var profileSpinner: Spinner

    private var selectedAction = "rewrite"
    private var selectedVoice = "axel"
    private var selectedProfile = "natural"
    private var readOnly = false
    private var canReplace = false
    private var imageBytes: ByteArray? = null
    private var imageMimeType = "image/jpeg"

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(11, 16, 24)
        window.navigationBarColor = Color.rgb(5, 9, 17)

        readOnly = intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        canReplace = intent.action == Intent.ACTION_PROCESS_TEXT && !readOnly

        val selectedText = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
        val sharedText = if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                ?: intent.getStringExtra(Intent.EXTRA_HTML_TEXT)?.let { Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString() }
                ?: ""
        } else ""

        val sharedImage = if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: intent.clipData?.getItemAt(0)?.uri
        } else null
        if (sharedImage != null) {
            imageBytes = contentResolver.openInputStream(sharedImage)?.use { it.readBytes() }
            imageMimeType = contentResolver.getType(sharedImage) ?: intent.type ?: "image/jpeg"
            selectedAction = "answer"
        }

        val sourceText = selectedText.ifBlank { sharedText }
        setContentView(buildScreen(sourceText))
        updateInstructionHint()
    }

    private fun buildScreen(sourceText: String): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(28))
            setBackgroundColor(Color.rgb(11, 16, 24))
        }

        root.addView(Button(this).apply {
            text = "‹ Home & settings"
            isAllCaps = false
            setOnClickListener { startActivity(Intent(this@ProcessTextActivity, MainActivity::class.java)) }
        }, buttonParams())
        root.addView(TextView(this).apply {
            text = "Axel AI Writer"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        root.addView(TextView(this).apply {
            text = if (imageBytes != null) "Read the screenshot and write the answer I should send." else "Your words. Your voice."
            textSize = 15f
            setTextColor(Color.rgb(170, 185, 205))
            setPadding(0, dp(6), 0, dp(18))
        })

        imageBytes?.let { bytes ->
            root.addView(ImageView(this).apply {
                setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                adjustViewBounds = true
                maxHeight = dp(260)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(0, 0, 0, dp(12))
            }, params())
        }

        root.addView(sectionLabel(if (imageBytes != null) "OPTIONAL CONTEXT" else "SOURCE TEXT"))
        source = editBox(sourceText, if (imageBytes != null) "Add context if needed" else "Text to transform", 4)
        root.addView(source, params())

        root.addView(sectionLabel("ACTION  •  WHAT TO DO"))
        actionSpinner = choiceSpinner(actions, selectedAction) { selectedAction = it; updateInstructionHint() }
        root.addView(actionSpinner, params())

        root.addView(sectionLabel("EXTRA INSTRUCTIONS  •  OPTIONAL"))
        instructions = editBox("", "Add a constraint, target, or special request", 2)
        root.addView(instructions, params())

        styleSummary = TextView(this).apply {
            text = styleSummaryText()
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(90, 210, 220))
            minHeight = dp(56)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = rounded(Color.rgb(24, 33, 46))
            setOnClickListener {
                val expanded = styleContainer.visibility != View.VISIBLE
                styleContainer.visibility = if (expanded) View.VISIBLE else View.GONE
                text = styleSummaryText()
            }
        }
        root.addView(styleSummary, buttonParams())

        styleContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        styleContainer.addView(sectionLabel("VOICE  •  WHO IS WRITING"))
        voiceSpinner = choiceSpinner(voices, selectedVoice) { selectedVoice = it; styleSummary.text = styleSummaryText() }
        styleContainer.addView(voiceSpinner, params())
        styleContainer.addView(sectionLabel("PROFILE  •  HOW IT SHOULD SOUND"))
        profileSpinner = choiceSpinner(profiles, selectedProfile) { selectedProfile = it; styleSummary.text = styleSummaryText() }
        styleContainer.addView(profileSpinner, params())
        root.addView(styleContainer, params())

        generate = Button(this).apply {
            text = "Generate text"
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(92, 220, 226))
            setTextColor(Color.rgb(11, 16, 24))
            setOnClickListener { generate() }
        }
        root.addView(generate, buttonParams())

        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(90, 210, 220))
            setPadding(0, dp(10), 0, dp(8))
        }
        root.addView(status)

        outputPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        outputPanel.addView(sectionLabel("YOUR FINISHED TEXT"))
        result = editBox("", "Your finished text appears here", 5)
        outputPanel.addView(result, params())
        outputPanel.addView(Button(this).apply {
            text = if (canReplace) "Replace selected text" else "Copy & close"
            isAllCaps = false
            setOnClickListener {
                val output = result.text.toString().trim()
                if (output.isNotBlank()) {
                    if (canReplace) setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, output))
                    else copy(output)
                    finish()
                }
            }
        }, buttonParams())
        outputPanel.addView(Button(this).apply {
            text = "Copy text"
            isAllCaps = false
            setOnClickListener { result.text.toString().trim().takeIf { it.isNotBlank() }?.let(::copy) }
        }, buttonParams())
        outputPanel.addView(Button(this).apply {
            text = "Regenerate"
            isAllCaps = false
            setOnClickListener { if (generate.isEnabled) generate() }
        }, buttonParams())
        root.addView(outputPanel, params())

        screenScroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(11, 16, 24))
            addView(root)
        }
        return screenScroll
    }

    private fun choiceSpinner(choices: List<Choice>, selectedId: String, onSelected: (String) -> Unit) =
        Spinner(this).apply {
            adapter = ArrayAdapter(this@ProcessTextActivity, android.R.layout.simple_spinner_dropdown_item, choices.map { it.label })
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    onSelected(choices[position].id)
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
            setSelection(choices.indexOfFirst { it.id == selectedId }.coerceAtLeast(0))
        }

    private fun updateInstructionHint() {
        if (!::instructions.isInitialized) return
        instructions.hint = when (selectedAction) {
            "translate" -> "For example: Translate to Swedish"
            "custom" -> "Tell Axel exactly what to do"
            "answer" -> "For example: Keep it under two sentences and do not sound defensive"
            else -> "For example: Keep the meaning, but make it warmer and more direct"
        }
    }

    private fun generate() {
        val key = Prefs.apiKey(this)
        val sourceText = source.text.toString().trim()
        if (key.isBlank()) {
            status.text = "Open Settings and add your Gemini API key first."
            return
        }
        if (sourceText.isBlank() && imageBytes == null) {
            status.text = "There is no source text or screenshot."
            return
        }
        if ((selectedAction == "translate" || selectedAction == "custom") && instructions.text.toString().isBlank()) {
            status.text = "Add the translation target or custom instruction."
            return
        }

        generate.isEnabled = false
        val modelCandidates = Prefs.modelsForRequest(this, selectedAction, imageBytes != null)
        status.text = "Trying ${modelCandidates.first().removePrefix("gemini-")}…"
        val action = selectedAction
        val voice = selectedVoice
        val profile = selectedProfile
        val extra = instructions.text.toString().trim()
        val voiceRules = Prefs.style(this)
        executor.execute {
            var output: String? = null
            var usedModel = ""
            var lastError: Exception? = null

            for ((index, model) in modelCandidates.withIndex()) {
                if (index > 0) {
                    runOnUiThread {
                        status.text = "Trying ${model.removePrefix("gemini-")}…"
                    }
                }
                try {
                    output = Api.rewrite(
                        key,
                        model,
                        sourceText,
                        action,
                        voice,
                        profile,
                        extra,
                        voiceRules,
                        imageBytes,
                        imageMimeType
                    )
                    usedModel = model
                    break
                } catch (error: GeminiException) {
                    lastError = error
                    if (!error.canTryNextModel) break
                } catch (error: Exception) {
                    lastError = error
                    break
                }
            }

            if (output != null) {
                val finishedText = output!!
                Prefs.recordUsage(this, sourceText.length, finishedText.length)
                runOnUiThread {
                    result.setText(finishedText)
                    outputPanel.visibility = View.VISIBLE
                    screenScroll.post { screenScroll.smoothScrollTo(0, outputPanel.top) }
                    val fallbackNote = if (usedModel != modelCandidates.first()) "  •  fallback used" else ""
                    status.text = "Ready  •  ${usedModel.removePrefix("gemini-")}$fallbackNote  •  usage recorded"
                    generate.isEnabled = true
                }
            } else {
                runOnUiThread {
                    val incomplete = lastError as? IncompleteGeneration
                    if (incomplete != null && incomplete.partialText.isNotBlank()) {
                        result.setText(incomplete.partialText)
                        outputPanel.visibility = View.VISIBLE
                    }
                    status.text = lastError?.message ?: "Request failed"
                    generate.isEnabled = true
                }
            }
        }
    }

    private fun editBox(value: String, hintValue: String, lines: Int) = EditText(this).apply {
        setText(value)
        hint = hintValue
        minLines = lines
        gravity = Gravity.TOP
        textSize = 17f
        background = rounded(Color.rgb(24, 33, 46))
        setTextColor(Color.WHITE)
        setHintTextColor(Color.rgb(120, 135, 155))
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(16).toFloat()
        setStroke(dp(1), Color.rgb(42, 55, 70))
    }

    private fun styleSummaryText(): String {
        val voice = voices.first { it.id == selectedVoice }.label
        val profile = profiles.first { it.id == selectedProfile }.label
        val arrow = if (::styleContainer.isInitialized && styleContainer.visibility == View.VISIBLE) "▴" else "▾"
        return "$voice  ·  $profile     $arrow"
    }

    private fun sectionLabel(value: String) = TextView(this).apply {
        text = value
        textSize = 12f
        setTextColor(Color.rgb(90, 210, 220))
        setPadding(0, dp(9), 0, dp(6))
    }

    private fun params() = ViewGroup.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun buttonParams() = LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) }

    private fun copy(value: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Axel AI Writer", value))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}

