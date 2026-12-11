package com.axel.aiwriter

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

object UiKit {
    val BG = Color.rgb(7, 11, 18)
    val NAV_BG = Color.rgb(5, 8, 14)
    val SURFACE = Color.rgb(15, 23, 38)
    val SURFACE_ELEVATED = Color.rgb(21, 33, 54)
    val SURFACE_INPUT = Color.rgb(11, 18, 32)
    val BORDER = Color.rgb(34, 51, 77)
    val BORDER_ACTIVE = Color.rgb(92, 220, 226)

    val CYAN = Color.rgb(92, 220, 226)
    val CYAN_DARK = Color.rgb(8, 19, 26)
    val CYAN_TINT = Color.argb(34, 92, 220, 226)
    val VIOLET = Color.rgb(155, 140, 255)
    val VIOLET_TINT = Color.argb(36, 155, 140, 255)
    val EMERALD = Color.rgb(61, 220, 151)
    val EMERALD_TINT = Color.argb(34, 61, 220, 151)
    val AMBER = Color.rgb(255, 181, 71)
    val AMBER_TINT = Color.argb(34, 255, 181, 71)
    val CORAL = Color.rgb(255, 107, 122)
    val CORAL_TINT = Color.argb(34, 255, 107, 122)

    val TEXT_PRIMARY = Color.rgb(245, 248, 252)
    val TEXT_SECONDARY = Color.rgb(165, 184, 208)
    val TEXT_MUTED = Color.rgb(110, 132, 163)

    data class SelectOption(val id: String, val title: String, val subtitle: String = "")

    class SelectorHandle(
        val root: LinearLayout,
        val titleView: TextView,
        val subtitleView: TextView
    )

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun applyEdgeToEdge(
        activity: Activity,
        rootView: View,
        paddedContainer: View,
        baseHorizontalDp: Int = 18,
        baseTopDp: Int = 16,
        baseBottomDp: Int = 28
    ) {
        val baseH = dp(activity, baseHorizontalDp)
        val baseTop = dp(activity, baseTopDp)
        val baseBottom = dp(activity, baseBottomDp)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            rootView.post {
                runCatching {
                    if (Build.VERSION.SDK_INT < 35) {
                        @Suppress("DEPRECATION")
                        activity.window.setDecorFitsSystemWindows(false)
                    }
                    activity.window.insetsController?.setSystemBarsAppearance(
                        0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    )
                }
            }
            rootView.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                paddedContainer.setPadding(
                    baseH + bars.left,
                    baseTop + bars.top,
                    baseH + bars.right,
                    baseBottom + bars.bottom
                )
                WindowInsets.CONSUMED
            }
        } else {
            @Suppress("DEPRECATION")
            run {
                activity.window.statusBarColor = BG
                activity.window.navigationBarColor = NAV_BG
            }
            rootView.setOnApplyWindowInsetsListener { _, insets ->
                @Suppress("DEPRECATION")
                val top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                val bottom = insets.systemWindowInsetBottom
                @Suppress("DEPRECATION")
                val left = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                val right = insets.systemWindowInsetRight
                paddedContainer.setPadding(
                    baseH + left,
                    baseTop + top,
                    baseH + right,
                    baseBottom + bottom
                )
                insets
            }
        }
        rootView.requestApplyInsets()
    }

    fun roundedBox(
        context: Context,
        fillColor: Int,
        strokeColor: Int = BORDER,
        radiusDp: Int = 16,
        strokeDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = dp(context, radiusDp).toFloat()
        if (strokeDp > 0) {
            setStroke(dp(context, strokeDp), strokeColor)
        }
    }

    fun rippleBox(
        context: Context,
        fillColor: Int,
        strokeColor: Int = BORDER,
        radiusDp: Int = 16,
        strokeDp: Int = 1,
        rippleColor: Int = Color.argb(46, 92, 220, 226)
    ): Drawable {
        val content = roundedBox(context, fillColor, strokeColor, radiusDp, strokeDp)
        val mask = roundedBox(context, Color.WHITE, Color.WHITE, radiusDp, 0)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }

    fun card(
        context: Context,
        paddingDp: Int = 16,
        fillColor: Int = SURFACE,
        strokeColor: Int = BORDER,
        radiusDp: Int = 18
    ): LinearLayout {
        val p = dp(context, paddingDp)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, p, p, p)
            background = roundedBox(context, fillColor, strokeColor, radiusDp, 1)
        }
    }

    fun gradientCard(
        context: Context,
        startColor: Int = SURFACE_ELEVATED,
        endColor: Int = SURFACE,
        strokeColor: Int = Color.argb(95, 155, 140, 255),
        radiusDp: Int = 18,
        paddingDp: Int = 16
    ): LinearLayout {
        val p = dp(context, paddingDp)
        val bg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(startColor, endColor)
        ).apply {
            cornerRadius = dp(context, radiusDp).toFloat()
            setStroke(dp(context, 1), strokeColor)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, p, p, p)
            background = bg
        }
    }

    fun eyebrow(context: Context, value: String, color: Int = CYAN): TextView =
        TextView(context).apply {
            text = value
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.11f
            setTextColor(color)
        }

    fun heading(context: Context, value: String, sizeSp: Float = 24f): TextView =
        TextView(context).apply {
            text = value
            textSize = sizeSp
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(TEXT_PRIMARY)
        }

    fun body(
        context: Context,
        value: String,
        sizeSp: Float = 14f,
        color: Int = TEXT_SECONDARY,
        bold: Boolean = false
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setTextColor(color)
        setLineSpacing(0f, 1.15f)
    }

    fun badge(
        context: Context,
        label: String,
        textColor: Int = CYAN,
        bgColor: Int = CYAN_TINT,
        strokeColor: Int = Color.argb(80, 92, 220, 226)
    ): TextView = TextView(context).apply {
        text = label
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(textColor)
        setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
        background = roundedBox(context, bgColor, strokeColor, 99, 1)
    }

    fun primaryButton(
        context: Context,
        label: String,
        fillColor: Int = CYAN,
        textColor: Int = CYAN_DARK,
        heightDp: Int = 50,
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        stateListAnimator = null
        setTextColor(textColor)
        minimumHeight = dp(context, heightDp)
        setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10))
        background = rippleBox(
            context,
            fillColor = fillColor,
            strokeColor = fillColor,
            radiusDp = 14,
            strokeDp = 0,
            rippleColor = Color.argb(56, 255, 255, 255)
        )
        setOnClickListener { onClick() }
    }

    fun secondaryButton(
        context: Context,
        label: String,
        fillColor: Int = SURFACE_ELEVATED,
        textColor: Int = TEXT_PRIMARY,
        strokeColor: Int = BORDER,
        heightDp: Int = 46,
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        stateListAnimator = null
        setTextColor(textColor)
        minimumHeight = dp(context, heightDp)
        setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
        background = rippleBox(context, fillColor, strokeColor, 14, 1)
        setOnClickListener { onClick() }
    }

    fun chip(
        context: Context,
        label: String,
        selected: Boolean = false,
        accentColor: Int = CYAN,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(context, 14), dp(context, 9), dp(context, 14), dp(context, 9))
        updateChip(context, this, selected, accentColor)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun updateChip(
        context: Context,
        chip: TextView,
        selected: Boolean,
        accentColor: Int = CYAN
    ) {
        if (selected) {
            chip.setTextColor(CYAN_DARK)
            chip.typeface = Typeface.DEFAULT_BOLD
            chip.background = rippleBox(context, accentColor, accentColor, 99, 1)
        } else {
            chip.setTextColor(TEXT_SECONDARY)
            chip.typeface = Typeface.DEFAULT
            chip.background = rippleBox(context, SURFACE_ELEVATED, BORDER, 99, 1)
        }
    }

    fun selectorRow(
        context: Context,
        labelText: String,
        initialTitle: String,
        initialSubtitle: String = "",
        onClick: () -> Unit
    ): SelectorHandle {
        lateinit var titleView: TextView
        lateinit var subtitleView: TextView
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
            background = rippleBox(context, SURFACE_INPUT, BORDER, 14, 1)
            isClickable = true
            isFocusable = true

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(eyebrow(context, labelText, TEXT_MUTED))
                titleView = body(context, initialTitle, 15f, TEXT_PRIMARY, true).apply {
                    setPadding(0, dp(context, 3), 0, 0)
                }
                addView(titleView)
                subtitleView = body(context, initialSubtitle, 12f, TEXT_SECONDARY).apply {
                    visibility = if (initialSubtitle.isBlank()) View.GONE else View.VISIBLE
                    setPadding(0, dp(context, 2), 0, 0)
                }
                addView(subtitleView)
            }
            addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                body(context, "▾", 16f, CYAN, true).apply {
                    setPadding(dp(context, 10), 0, dp(context, 2), 0)
                }
            )
            setOnClickListener { onClick() }
        }
        return SelectorHandle(container, titleView, subtitleView)
    }

    fun showChoiceDialog(
        context: Context,
        title: String,
        options: List<SelectOption>,
        selectedId: String,
        extraActionLabel: String? = null,
        onExtraAction: (() -> Unit)? = null,
        onSelect: (SelectOption) -> Unit
    ) {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(SURFACE)
            setPadding(dp(context, 18), dp(context, 18), dp(context, 18), dp(context, 12))
        }
        wrapper.addView(heading(context, title, 18f).apply { setPadding(0, 0, 0, dp(context, 12)) })

        val listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            addView(listContainer)
        }
        wrapper.addView(
            scroll,
            LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                weight = 1f
            }
        )

        lateinit var dialog: AlertDialog
        options.forEach { option ->
            val active = option.id == selectedId
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                background = rippleBox(
                    context,
                    fillColor = if (active) CYAN_TINT else SURFACE_ELEVATED,
                    strokeColor = if (active) CYAN else BORDER,
                    radiusDp = 12,
                    strokeDp = 1
                )
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(body(context, option.title, 15f, if (active) CYAN else TEXT_PRIMARY, true))
                    if (option.subtitle.isNotBlank()) {
                        addView(body(context, option.subtitle, 12f, TEXT_SECONDARY).apply {
                            setPadding(0, dp(context, 2), 0, 0)
                        })
                    }
                }
                addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (active) {
                    addView(body(context, "✓", 15f, CYAN, true).apply {
                        setPadding(dp(context, 10), 0, 0, 0)
                    })
                }
                setOnClickListener {
                    dialog.dismiss()
                    onSelect(option)
                }
            }
            listContainer.addView(
                item,
                LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(context, 8)
                }
            )
        }

        if (!extraActionLabel.isNullOrBlank() && onExtraAction != null) {
            wrapper.addView(
                secondaryButton(
                    context,
                    extraActionLabel,
                    fillColor = VIOLET_TINT,
                    textColor = VIOLET,
                    strokeColor = VIOLET
                ) {
                    dialog.dismiss()
                    onExtraAction()
                },
                LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 6)
                }
            )
        }

        dialog = AlertDialog.Builder(context)
            .setView(wrapper)
            .setNegativeButton("Close", null)
            .create()
        dialog.show()
        dialog.window?.setBackgroundDrawable(roundedBox(context, SURFACE, BORDER, 18, 1))
    }

    fun styledInput(
        context: Context,
        hintValue: String,
        value: String = "",
        minLines: Int = 1,
        secret: Boolean = false,
        textSizeSp: Float = 15f
    ): EditText = EditText(context).apply {
        hint = hintValue
        setText(value)
        setTextColor(TEXT_PRIMARY)
        setHintTextColor(TEXT_MUTED)
        textSize = textSizeSp
        this.minLines = minLines
        gravity = if (minLines > 1) Gravity.TOP or Gravity.START else Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
        background = roundedBox(context, SURFACE_INPUT, BORDER, 14, 1)
        if (minLines == 1) setSingleLine(true)
        if (secret) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        setOnFocusChangeListener { _, hasFocus ->
            background = roundedBox(context, SURFACE_INPUT, if (hasFocus) BORDER_ACTIVE else BORDER, 14, 1)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun enableInnerScroll(editText: EditText, maxLinesCount: Int = 10) {
        editText.maxLines = maxLinesCount
        editText.isVerticalScrollBarEnabled = true
        editText.setOnTouchListener { v, event ->
            if (v.hasFocus()) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                if ((event.action and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_UP) {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            false
        }
    }

    class ToggleHandle(
        val root: LinearLayout,
        var checked: Boolean,
        private val pill: TextView
    ) {
        fun setChecked(context: Context, value: Boolean) {
            checked = value
            if (value) {
                pill.text = "ON"
                pill.setTextColor(CYAN_DARK)
                pill.background = roundedBox(context, CYAN, CYAN, 99, 1)
            } else {
                pill.text = "OFF"
                pill.setTextColor(TEXT_MUTED)
                pill.background = roundedBox(context, SURFACE_INPUT, BORDER, 99, 1)
            }
        }
    }

    fun toggleRow(
        context: Context,
        title: String,
        subtitle: String,
        initialValue: Boolean,
        onChanged: (Boolean) -> Unit = {}
    ): ToggleHandle {
        val pill = TextView(context).apply {
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
        }
        lateinit var handle: ToggleHandle
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
            background = rippleBox(context, SURFACE_INPUT, BORDER, 14, 1)
            isClickable = true
            isFocusable = true

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(body(context, title, 14f, TEXT_PRIMARY, true))
                addView(body(context, subtitle, 12f, TEXT_SECONDARY).apply {
                    setPadding(0, dp(context, 2), 0, 0)
                })
            }
            addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(context, 12)
            })
            addView(pill)
        }
        handle = ToggleHandle(row, initialValue, pill)
        handle.setChecked(context, initialValue)
        row.setOnClickListener {
            val next = !handle.checked
            handle.setChecked(context, next)
            onChanged(next)
        }
        return handle
    }

    fun wordCount(value: String): Int =
        value.trim().split(Regex("\\s+")).count { it.isNotBlank() }

    fun fullWidthWrap(topDp: Int = 0, bottomDp: Int = 0, context: Context? = null): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (context != null) {
                topMargin = dp(context, topDp)
                bottomMargin = dp(context, bottomDp)
            }
        }
}

fun Context.appVersionName(): String = runCatching {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0)
    }
    info.versionName ?: "2.0.0"
}.getOrDefault("2.0.0")

fun Intent.parcelableUri(key: String): Uri? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(key, Uri::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(key)
    }

fun Context.safeOpenUrl(url: String) {
    runCatching {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }.onFailure {
        Toast.makeText(this, "No browser app found to open link.", Toast.LENGTH_LONG).show()
    }
}

fun Context.copyToClipboard(label: String, text: String, toastMessage: String = "Copied") {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(this, toastMessage, Toast.LENGTH_SHORT).show()
}
