package safeguard.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Gráfico de barras simples: um valor por dia, rótulo embaixo. */
class BarChartView(ctx: Context) : View(ctx) {
    var data: List<Pair<String, Int>> = emptyList()
        set(v) { field = v; invalidate() }

    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.ACCENT }
    private val barToday = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.ACCENT }
    private val barDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x555DFFA0 }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.MUTED
        textAlign = Paint.Align.CENTER
        textSize = context.dp(10).toFloat()
    }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.TEXT
        textAlign = Paint.Align.CENTER
        textSize = context.dp(10).toFloat()
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        if (data.isEmpty()) return
        val labelH = context.dp(18).toFloat()
        val topPad = context.dp(16).toFloat()
        val h = height - labelH - topPad
        val slot = width.toFloat() / data.size
        val barW = slot * 0.6f
        val max = (data.maxOf { it.second }).coerceAtLeast(1)
        val r = context.dp(4).toFloat()
        data.forEachIndexed { i, (name, n) ->
            val cx = slot * i + slot / 2
            val bh = if (n == 0) context.dp(2).toFloat() else h * n / max
            rect.set(cx - barW / 2, topPad + h - bh, cx + barW / 2, topPad + h)
            val p = if (i == data.lastIndex) barToday else if (n == 0) barDim else bar
            canvas.drawRoundRect(rect, r, r, p)
            if (n > 0 && (i == data.lastIndex || n == max)) canvas.drawText(compact(n), cx, rect.top - context.dp(4), value)
            if (data.size <= 7 || i % 2 == data.lastIndex % 2) canvas.drawText(name, cx, height - context.dp(4).toFloat(), label)
        }
    }

    private fun compact(n: Int) = if (n >= 1000) "%.1fk".format(n / 1000f) else n.toString()
}
