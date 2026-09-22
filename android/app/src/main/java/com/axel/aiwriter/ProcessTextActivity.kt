package com.axel.aiwriter

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.util.concurrent.Executors

class ProcessTextActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var source: EditText
    private lateinit var result: EditText
    private lateinit var custom: EditText
    private lateinit var status: TextView
    private lateinit var generate: Button
    private var selectedAction = "rewrite_like_me"
    private var readOnly = false
    private var imageBytes: ByteArray? = null
    private var imageMimeType = "image/jpeg"
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(10, 16, 28)
        readOnly = intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        val selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
        val sharedImage = if (intent.action == Intent.ACTION_SEND) intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) else null
        if (sharedImage != null) {
            imageBytes = contentResolver.openInputStream(sharedImage)?.use { it.readBytes() }
            imageMimeType = contentResolver.getType(sharedImage) ?: "image/jpeg"
            selectedAction = "answer"
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(28))
            setBackgroundColor(Color.rgb(10, 16, 28))
        }
        root.addView(TextView(this).apply {
            text = "Axel AI Writer"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        root.addView(TextView(this).apply {
            text = if (imageBytes != null) "Read the screenshot and write the answer I should send." else "Rewrite this text. Then replace it where it came from."
            textSize = 15f
            setTextColor(Color.rgb(170, 185, 205))
            setPadding(0, dp(6), 0, dp(18))
        })

        if (imageBytes != null) {
            root.addView(ImageView(this).apply {
                setImageBitmap(BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes!!.size))
                adjustViewBounds = true
                maxHeight = dp(260)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(0, 0, 0, dp(12))
            }, params())
        }

        root.addView(sectionLabel("SOURCE TEXT"))
        source = editBox(if (selected.isBlank() && imageBytes != null) "Read and answer the comment in the screenshot." else selected, 4)
        root.addView(source, params())

        root.addView(sectionLabel("ACTION"))
        val actions = listOf(
            "Answer selected text" to "answer", "Rewrite like me" to "rewrite_like_me", "Shorter" to "shorter",
            "Professional" to "professional", "Polite but firm" to "polite_firm",
            "Fix English" to "fix_english", "Translate" to "translate", "Custom" to "custom"
        )
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, actions.map { it.first })
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedAction = actions[position].second
                if (::custom.isInitialized) {
                    custom.visibility = if (selectedAction == "custom" || selectedAction == "translate") View.VISIBLE else View.GONE
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        root.addView(spinner, params())

        custom = editBox("For example: Translate to Swedish", 2).apply { visibility = View.GONE }
        root.addView(custom, params())

        generate = Button(this).apply {
            text = "REWRITE WITH GEMINI"
            setTextColor(Color.WHITE)
            setOnClickListener { generate() }
        }
        root.addView(generate, buttonParams())

        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(90, 210, 220))
            setPadding(0, dp(10), 0, dp(8))
        }
        root.addView(status)

        root.addView(sectionLabel("RESULT"))
        result = editBox("Your rewritten text appears here", 5)
        root.addView(result, params())

        root.addView(Button(this).apply {
            text = if (readOnly) "COPY RESULT" else "REPLACE SELECTED TEXT"
            setTextColor(Color.WHITE)
            setOnClickListener {
                val output = result.text.toString().trim()
                if (output.isBlank()) return@setOnClickListener
                if (readOnly) copy(output) else {
                    setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, output))
                    finish()
                }
            }
        }, buttonParams())

        root.addView(Button(this).apply {
            text = "COPY ONLY"
            setOnClickListener { result.text.toString().trim().takeIf { it.isNotBlank() }?.let(::copy) }
        }, buttonParams())

        setContentView(ScrollView(this).apply { setBackgroundColor(Color.rgb(10, 16, 28)); addView(root) })
    }

    private fun generate() {
        val key = Prefs.apiKey(this)
        val text = source.text.toString().trim()
        if (key.isBlank()) { status.text = "Open Settings and add your Gemini API key first."; return }
        if (text.isBlank()) { status.text = "There is no source text."; return }
        generate.isEnabled = false
        val chosenModel = Prefs.resolveModel(this, selectedAction, imageBytes != null)
        status.text = "Using ${chosenModel.removePrefix("gemini-")}…"
        executor.execute {
            try {
                val output = Api.rewrite(key, chosenModel, text, selectedAction, custom.text.toString(), Prefs.style(this), imageBytes, imageMimeType)
                Prefs.recordUsage(this, text.length, output.length)
                runOnUiThread { result.setText(output); status.text = "Ready to replace  •  $chosenModel  •  usage recorded"; generate.isEnabled = true }
            } catch (e: Exception) {
                runOnUiThread { status.text = e.message ?: "Request failed"; generate.isEnabled = true }
            }
        }
    }

    private fun editBox(text: String, lines: Int) = EditText(this).apply {
        setText(if (text.startsWith("For example")) "" else text)
        hint = if (text.startsWith("For example")) text else ""
        minLines = lines
        gravity = Gravity.TOP
        setTextColor(Color.WHITE)
        setHintTextColor(Color.rgb(120, 135, 155))
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }
    private fun sectionLabel(text: String) = TextView(this).apply { this.text = text; textSize = 12f; setTextColor(Color.rgb(90, 210, 220)); setPadding(0, dp(9), 0, dp(6)) }
    private fun params() = ViewGroup.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun buttonParams() = LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) }
    private fun copy(text: String) { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Axel AI Writer", text)); Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show() }
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
}
