package safeguard.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Desenho em matriz de pontos, estilo painel de LED.
 * - [Kind.SHIELD]: o escudo do Safeguard; respira quando ligado, fica cinza desligado, pisca devagar pausado.
 * - [Kind.SKULL]: a caveira do Registro; dá risada (mandíbula, olhos apertados, balanço) quando [laugh] é chamado.
 * Cada ponto acende e apaga com transição suave.
 */
class DotMatrixView(ctx: Context, private val kind: Kind, cellDp: Float) : View(ctx) {
    enum class Kind { SHIELD, SKULL }
    enum class State { ON, OFF, PAUSED }

    var state = State.ON
        set(v) { field = v; invalidate() }

    private val cell = cellDp * resources.displayMetrics.density
    private val sub = 3 // pixels da máscara por ponto
    private var cols = 0
    private var rows = 0
    private var mask: Bitmap? = null
    private var maskCanvas: Canvas? = null
    private var buffer: java.nio.ByteBuffer? = null
    private var alpha = FloatArray(0)
    private var rim = BooleanArray(0)
    private var staticOn = BooleanArray(0)

    private var laughLevel = 0f
    private var lastFrame = 0L

    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }

    /** Faz a caveira rir (repetir enquanto ri só estende a risada). */
    fun laugh() {
        laughLevel = 1.6f
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cols = max(1, (w / cell).toInt())
        rows = max(1, (h / cell).toInt())
        val bm = Bitmap.createBitmap(cols * sub, rows * sub, Bitmap.Config.ALPHA_8)
        mask = bm
        maskCanvas = Canvas(bm)
        buffer = null
        alpha = FloatArray(cols * rows)
        if (kind == Kind.SHIELD) buildShield()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) invalidate()
    }

    // ---------- Máscaras ----------

    private fun sample(): BooleanArray {
        val bm = mask!!
        val out = BooleanArray(cols * rows)
        // ALPHA_8: um byte por pixel; lê só o centro de cada ponto.
        val buf = buffer ?: java.nio.ByteBuffer.allocate(bm.byteCount).also { buffer = it }
        buf.rewind()
        bm.copyPixelsToBuffer(buf)
        val stride = bm.rowBytes
        for (r in 0 until rows) for (c in 0 until cols) {
            val px = c * sub + sub / 2
            val py = r * sub + sub / 2
            out[r * cols + c] = (buf.get(py * stride + px).toInt() and 0xFF) > 128
        }
        return out
    }

    private fun buildShield() {
        val cv = maskCanvas!!
        val bm = mask!!
        cv.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val s = min(bm.width / 18f, bm.height / 22f)
        cv.save()
        cv.translate(bm.width / 2f - 12f * s, bm.height / 2f - 12.2f * s)
        cv.scale(s, s)
        val p = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            moveTo(12f, 2f); lineTo(4f, 5f); lineTo(4f, 11f)
            cubicTo(4f, 16.25f, 7.4f, 21.15f, 12f, 22.35f)
            cubicTo(16.6f, 21.15f, 20f, 16.25f, 20f, 11f)
            lineTo(20f, 5f); close()
            // o "check" vira buraco
            moveTo(10.6f, 16.2f); lineTo(6.8f, 12.4f); lineTo(8.2f, 11f); lineTo(10.6f, 13.4f)
            lineTo(15.8f, 8.2f); lineTo(17.2f, 9.6f); close()
        }
        cv.drawPath(p, fill)
        cv.restore()
        staticOn = sample()
        rim = BooleanArray(cols * rows)
        for (r in 0 until rows) for (c in 0 until cols) {
            if (!staticOn[r * cols + c]) continue
            var edge = false
            for (dr in -1..1) for (dc in -1..1) {
                val rr = r + dr; val cc = c + dc
                if (rr !in 0 until rows || cc !in 0 until cols || !staticOn[rr * cols + cc]) edge = true
            }
            rim[r * cols + c] = edge
        }
    }

    private val tmpRect = RectF()

    private fun buildSkull(e: Float, t: Float): BooleanArray {
        val cv = maskCanvas!!
        val bm = mask!!
        cv.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val jaw = e * 9f * (0.5f + 0.5f * sin(t / 95f))
        val bob = e * 2.2f * sin(t / 95f + 0.8f)
        val tiltDeg = Math.toDegrees((e * 0.05f * sin(t / 190f)).toDouble()).toFloat()
        val eh = 12f * (1f - e * 0.7f)
        val s = min(bm.width / 104f, bm.height / 128f)
        cv.save()
        cv.translate(bm.width / 2f, bm.height / 2f)
        cv.scale(s, s)
        cv.translate(0f, bob)
        cv.rotate(tiltDeg)
        cv.translate(-50f, -60f)
        // crânio, maçãs do rosto e mandíbula
        tmpRect.set(9f, 3f, 91f, 85f); cv.drawOval(tmpRect, fill)
        cv.drawPath(Path().apply {
            moveTo(14f, 52f); quadTo(12f, 76f, 24f, 90f); lineTo(76f, 90f); quadTo(88f, 76f, 86f, 52f); close()
        }, fill)
        tmpRect.set(27f, 95f + jaw, 73f, 112f + jaw); cv.drawRoundRect(tmpRect, 6f, 6f, fill)
        // olhos (apertam na risada), nariz e dentes
        cv.drawPath(Path().apply {
            moveTo(19f, 58f); lineTo(45f, 64f); lineTo(43f, 64f + eh); quadTo(30f, 66f + eh, 21f, 60f + eh * 0.7f); close()
            moveTo(81f, 58f); lineTo(55f, 64f); lineTo(57f, 64f + eh); quadTo(70f, 66f + eh, 79f, 60f + eh * 0.7f); close()
            moveTo(50f, 77f); lineTo(44.5f, 86f); lineTo(55.5f, 86f); close()
        }, clear)
        for (x in floatArrayOf(38f, 46f, 54f, 62f)) {
            cv.drawRect(x - 1.2f, 84f, x + 1.2f, 91f, clear)
            cv.drawRect(x - 1.2f, 95f + jaw, x + 1.2f, 101f + jaw, clear)
        }
        cv.restore()
        return sample()
    }

    // ---------- Desenho ----------

    override fun onDraw(canvas: Canvas) {
        if (mask == null) return
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0.016f else min(0.05f, (now - lastFrame) / 1000f)
        lastFrame = now
        val t = (now % 1_000_000L).toFloat()

        val on: BooleanArray
        var r0 = 93f; var g0 = 255f; var b0 = 160f
        if (kind == Kind.SKULL) {
            laughLevel = max(0f, laughLevel - dt * 0.55f)
            val k = if (laughLevel > 0f) min(1f, laughLevel * 1.6f) else 0f
            val e = k * k * (3f - 2f * k)
            on = buildSkull(e, t)
            r0 = lerp(93f, 255f, e); g0 = lerp(255f, 107f, e); b0 = lerp(160f, 107f, e)
        } else {
            on = staticOn
            if (state == State.OFF) { r0 = 140f; g0 = 150f; b0 = 145f }
        }

        val radius = cell * 0.34f
        for (r in 0 until rows) for (c in 0 until cols) {
            val i = r * cols + c
            val breathe = 0.82f + 0.18f * sin(t / 700f + (r + c) * 0.35f)
            val target = if (!on[i]) 0f else when {
                kind == Kind.SKULL -> breathe
                state == State.OFF -> if (rim[i]) 0.45f else 0.18f
                state == State.PAUSED -> (if (rim[i]) 0.9f else 0.4f) * (0.55f + 0.45f * sin(t / 600f))
                else -> if (rim[i]) 1f else 0.55f * breathe
            }
            alpha[i] = lerp(alpha[i], target, 0.28f)
            if (alpha[i] < 0.03f) continue
            dot.color = Color.argb((alpha[i] * 255).toInt().coerceIn(0, 255), r0.toInt(), g0.toInt(), b0.toInt())
            canvas.drawCircle(c * cell + cell / 2, r * cell + cell / 2, radius * (0.85f + 0.15f * alpha[i]), dot)
        }
        if (isShown) postInvalidateOnAnimation()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
