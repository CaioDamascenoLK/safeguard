package safeguard.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.NumberFormat

/** Paleta: escuro moderno com o verde do Safeguard. */
object C {
    const val BG = 0xFF0B0F0D.toInt()
    const val SURFACE = 0xFF131A16.toInt()
    const val SURFACE2 = 0xFF1A231E.toInt()
    const val BORDER = 0xFF1F2A24.toInt()
    const val ACCENT = 0xFF5DFFA0.toInt()
    const val ACCENT_BG = 0xFF173826.toInt()
    const val TEXT = 0xFFE9F3EC.toInt()
    const val MUTED = 0xFF8AA596.toInt()
    const val WARN = 0xFFFFD166.toInt()
    const val WARN_BG = 0xFF3A3112.toInt()
    const val INFO = 0xFF7CC4FF.toInt()
    const val INFO_BG = 0xFF152A3D.toInt()
    const val DANGER = 0xFFFF6B6B.toInt()
    const val DANGER_BG = 0xFF3A1717.toInt()
}

val MONO: Typeface = Typeface.MONOSPACE
val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.text(s: CharSequence, size: Float = 15f, color: Int = C.TEXT, bold: Boolean = false) =
    TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = if (bold) MEDIUM else Typeface.DEFAULT
        includeFontPadding = false
        setLineSpacing(dp(3).toFloat(), 1f)
    }

fun Context.mono(s: CharSequence, size: Float = 13f, color: Int = C.TEXT) =
    text(s, size, color).apply { typeface = MONO; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }

fun Context.vbox(padding: Int = 0) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val p = dp(padding)
    setPadding(p, p, p, p)
}

fun Context.hbox() = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun Context.shape(color: Int, radiusDp: Int = 16, stroke: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
    if (stroke != 0) setStroke(dp(1), stroke)
}

/** Fundo com efeito de toque (ondinha) do Android. */
fun Context.touchable(color: Int, radiusDp: Int = 16, stroke: Int = 0) =
    RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), shape(color, radiusDp, stroke), shape(0xFFFFFFFF.toInt(), radiusDp))

@Deprecated("use shape/touchable") fun Context.rounded(color: Int, radiusDp: Int = 16) = shape(color, radiusDp)

/** Card arredondado padrão. */
fun Context.card(padding: Int = 16) = vbox(padding).apply { background = shape(C.SURFACE, 18) }

/** Etiqueta colorida pequena. */
fun Context.chip(label: String, fg: Int, bg: Int) = text(label, 11f, fg, bold = true).apply {
    background = shape(bg, 999)
    setPadding(dp(9), dp(4), dp(9), dp(4))
}

/** Botão em pílula. primary = verde cheio; senão, cinza. */
fun Context.button(label: String, primary: Boolean = false, fg: Int? = null, bg: Int? = null, onClick: () -> Unit) =
    text(label, 13f, fg ?: if (primary) C.BG else C.TEXT, bold = true).apply {
        gravity = Gravity.CENTER
        background = touchable(bg ?: if (primary) C.ACCENT else C.SURFACE2, 999)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        setOnClickListener { onClick() }
        pressable()
    }

fun Context.icon(res: Int, color: Int, sizeDp: Int = 22) = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(color)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

fun Context.sectionTitle(t: String) = text(t, 13f, C.MUTED, bold = true).apply { letterSpacing = 0.04f }

/** Encolhe de leve ao tocar e volta com um "pulinho". */
fun View.pressable(): View {
    setOnTouchListener { v, e ->
        when (e.action) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start()
        }
        false
    }
    return this
}

/** Entrada suave: sobe um pouquinho e aparece. */
fun View.enter(delayMs: Long = 0) {
    alpha = 0f
    translationY = 12 * resources.displayMetrics.density
    animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(320)
        .setInterpolator(DecelerateInterpolator(2f)).start()
}

/** Número que conta até o valor novo. */
fun TextView.animateNumber(from: Int, to: Int, suffix: String = "") {
    val nf = NumberFormat.getIntegerInstance()
    if (from == to) { text = nf.format(to) + suffix; return }
    ValueAnimator.ofInt(from, to).apply {
        duration = if (to - from in 1..3) 250 else 900
        interpolator = DecelerateInterpolator(2f)
        addUpdateListener { text = nf.format(it.animatedValue as Int) + suffix }
        start()
    }
}

/** Troca de cor de texto com transição. */
fun TextView.animateTextColor(to: Int) {
    val from = currentTextColor
    if (from == to) return
    ValueAnimator.ofObject(ArgbEvaluator(), from, to).apply {
        duration = 300
        addUpdateListener { setTextColor(it.animatedValue as Int) }
        start()
    }
}

fun View.margins(ctx: Context, top: Int = 0, bottom: Int = 0, start: Int = 0, end: Int = 0): View {
    val lp = (layoutParams as? ViewGroup.MarginLayoutParams)
        ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.setMargins(ctx.dp(start), ctx.dp(top), ctx.dp(end), ctx.dp(bottom))
    layoutParams = lp
    return this
}
