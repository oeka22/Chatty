package de.chatty.app.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Farben und kleine Bausteine für die Oberfläche (ohne externe Bibliotheken). */
object C {
    val BG = Color.parseColor("#0E1020")
    val BG2 = Color.parseColor("#151838")
    val SURFACE = Color.parseColor("#1A1D3A")
    val SURFACE2 = Color.parseColor("#252A52")
    val PRIMARY = Color.parseColor("#7C5CFF")
    val ACCENT = Color.parseColor("#22D3EE")
    val TEXT = Color.parseColor("#F2F3FF")
    val MUTED = Color.parseColor("#A3A8C9")
    val DANGER = Color.parseColor("#FF5C7A")
    val SUCCESS = Color.parseColor("#34D399")
    val WARN = Color.parseColor("#FBBF24")
}

fun Context.dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
fun Context.dpf(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

fun Context.ripple(bg: GradientDrawable): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), bg, null)

fun Context.text(s: String, sizeSp: Float = 15f, color: Int = C.TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }

fun Context.button(label: String, color: Int = C.PRIMARY, textColor: Int = Color.WHITE, onClick: () -> Unit): Button =
    Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = ripple(rounded(color, dpf(12f)))
        stateListAnimator = null
        minHeight = dp(42); minimumHeight = dp(42)
        setPadding(dp(16), 0, dp(16), 0)
        setOnClickListener { onClick() }
    }

fun Context.iconButton(glyph: String, desc: String, size: Int = 44, onClick: () -> Unit): TextView =
    TextView(this).apply {
        text = glyph
        contentDescription = desc
        gravity = Gravity.CENTER
        setTextColor(C.TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        background = ripple(rounded(C.SURFACE2, dpf(size / 2f)))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginStart = dp(8) }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

fun Context.input(value: String, hint: String, multiline: Boolean = false, password: Boolean = false): EditText =
    EditText(this).apply {
        setText(value)
        this.hint = hint
        setTextColor(C.TEXT)
        setHintTextColor(Color.argb(140, 163, 168, 201))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = rounded(C.SURFACE2, dpf(10f))
        setPadding(dp(12), dp(10), dp(12), dp(10))
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        inputType = when {
            password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            else -> InputType.TYPE_CLASS_TEXT
        }
        if (multiline) {
            minLines = 3; maxLines = 8; gravity = Gravity.TOP or Gravity.START
        } else {
            setSingleLine(true)
        }
    }

fun vertical(ctx: Context): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
fun horizontal(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
    LinearLayout.LayoutParams(w, h, weight)

fun LinearLayout.LayoutParams.margins(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = apply { setMargins(l, t, r, b) }

fun Activity.toast(msg: String) = android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()

val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
