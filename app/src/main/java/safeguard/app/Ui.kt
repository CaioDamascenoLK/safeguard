package safeguard.app

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Paleta do tema terminal. */
object C {
    const val BG = 0xFF050806.toInt()
    const val SURFACE = 0xFF0A110C.toInt()
    const val SURFACE2 = 0xFF102017.toInt()
    const val TITLE_BAR = 0xFF123B21.toInt()
    const val BORDER = 0xFF1F5C33.toInt()
    const val ACCENT = 0xFF3BFF7A.toInt()
    const val TITLE_TEXT = 0xFF7DFFAA.toInt()
    const val TEXT = 0xFFC8F5D6.toInt()
    const val MUTED = 0xFF2E9A55.toInt()
    const val DANGER = 0xFFFF5F5F.toInt()
}

val MONO: Typeface = Typeface.MONOSPACE
val MONO_BOLD: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.text(s: CharSequence, size: Float = 14f, color: Int = C.TEXT, bold: Boolean = false) =
    TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = if (bold) MONO_BOLD else MONO
    }

/** Linha de "comando" usada como subtítulo das telas. */
fun Context.prompt(cmd: String) = text("root@safeguard:~$ $cmd", 12f, C.MUTED)

fun Context.vbox(padding: Int = 0) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val p = dp(padding)
    setPadding(p, p, p, p)
}

fun Context.hbox() = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

/** Painel quadrado com borda verde fina (o "radiusDp" foi mantido só por compatibilidade). */
fun Context.rounded(color: Int, @Suppress("UNUSED_PARAMETER") radiusDp: Int = 0) = GradientDrawable().apply {
    setColor(color)
    setStroke(dp(1), C.BORDER)
}

/** Botão no estilo "> comando". */
fun Context.pillButton(label: String, primary: Boolean = true, onClick: () -> Unit) = text(
    "> $label", 13f, if (primary) C.ACCENT else C.MUTED, bold = primary,
).apply {
    gravity = Gravity.CENTER
    background = GradientDrawable().apply {
        setColor(if (primary) 0x143BFF7A else C.SURFACE)
        setStroke(dp(1), if (primary) C.ACCENT else C.BORDER)
    }
    setPadding(dp(14), dp(10), dp(14), dp(10))
    setOnClickListener { onClick() }
}

/** Janela de "sistema antigo": barra de título com nome do arquivo e os botõezinhos _ □ x. */
fun Context.window(title: String, content: View): LinearLayout {
    val w = vbox().apply {
        background = GradientDrawable().apply { setColor(C.SURFACE); setStroke(dp(1), C.BORDER) }
        setPadding(dp(1), dp(1), dp(1), dp(1))
    }
    val bar = hbox().apply {
        setBackgroundColor(C.TITLE_BAR)
        setPadding(dp(10), dp(5), dp(10), dp(5))
    }
    bar.addView(text(title, 12f, C.TITLE_TEXT), LinearLayout.LayoutParams(0, -2, 1f))
    bar.addView(text("_ □ x", 12f, C.TITLE_TEXT))
    w.addView(bar, LinearLayout.LayoutParams(-1, -2))
    w.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
    return w
}

fun View.margins(ctx: Context, top: Int = 0, bottom: Int = 0, start: Int = 0, end: Int = 0): View {
    val lp = (layoutParams as? ViewGroup.MarginLayoutParams)
        ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.setMargins(ctx.dp(start), ctx.dp(top), ctx.dp(end), ctx.dp(bottom))
    layoutParams = lp
    return this
}
