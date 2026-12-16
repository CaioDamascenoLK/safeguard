package safeguard.app

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Pequenos atalhos pra montar a interface em código, sem bibliotecas. */
object C {
    const val BG = 0xFF0E1116.toInt()
    const val SURFACE = 0xFF171B22.toInt()
    const val SURFACE2 = 0xFF222833.toInt()
    const val ACCENT = 0xFF3DDC97.toInt()
    const val TEXT = 0xFFE8ECF1.toInt()
    const val MUTED = 0xFF8A94A3.toInt()
    const val DANGER = 0xFFFF6B6B.toInt()
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.text(s: CharSequence, size: Float = 15f, color: Int = C.TEXT, bold: Boolean = false) =
    TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

fun Context.vbox(padding: Int = 0) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val p = dp(padding)
    setPadding(p, p, p, p)
}

fun Context.hbox() = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun Context.rounded(color: Int, radiusDp: Int = 14) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
}

fun Context.pillButton(label: String, primary: Boolean = true, onClick: () -> Unit) = text(
    label, 15f, if (primary) C.BG else C.TEXT, bold = true,
).apply {
    gravity = Gravity.CENTER
    background = rounded(if (primary) C.ACCENT else C.SURFACE2, 24)
    setPadding(dp(18), dp(12), dp(18), dp(12))
    setOnClickListener { onClick() }
}

fun View.margins(ctx: Context, top: Int = 0, bottom: Int = 0, start: Int = 0, end: Int = 0): View {
    val lp = (layoutParams as? ViewGroup.MarginLayoutParams)
        ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.setMargins(ctx.dp(start), ctx.dp(top), ctx.dp(end), ctx.dp(bottom))
    layoutParams = lp
    return this
}
