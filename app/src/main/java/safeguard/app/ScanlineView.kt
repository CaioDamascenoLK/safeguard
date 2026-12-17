package safeguard.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Linhas de varredura de monitor antigo, desenhadas por cima de tudo (efeito CRT opcional). */
class ScanlineView(ctx: Context) : View(ctx) {
    private val line = Paint().apply { color = 0x2E000000 }
    private val step = 3f * resources.displayMetrics.density

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onDraw(canvas: Canvas) {
        var y = 0f
        val h = 1f * resources.displayMetrics.density
        while (y < height) {
            canvas.drawRect(0f, y, width.toFloat(), y + h, line)
            y += step
        }
    }
}
