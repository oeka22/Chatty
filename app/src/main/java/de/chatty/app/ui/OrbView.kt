package de.chatty.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import de.chatty.app.State
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Der leuchtende Kreis in der Mitte. Zeigt per Farbe und Bewegung, was Chatty gerade tut. */
class OrbView(ctx: Context) : View(ctx) {

    var state: State = State.LOADING
        set(v) {
            field = v; invalidate()
        }

    private var level = 0f
    private var smooth = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arc = RectF()
    private val start = SystemClock.uptimeMillis()

    fun setLevel(l: Float) {
        level = l
    }

    private fun colors(): Pair<Int, Int> = when (state) {
        State.LISTENING -> Pair(Color.parseColor("#7C5CFF"), Color.parseColor("#3B2C99"))
        State.HEARING -> Pair(Color.parseColor("#22D3EE"), Color.parseColor("#2563EB"))
        State.TRANSCRIBING, State.THINKING -> Pair(Color.parseColor("#E879F9"), Color.parseColor("#7C3AED"))
        State.SPEAKING -> Pair(Color.parseColor("#34D399"), Color.parseColor("#0EA5E9"))
        State.PAUSED, State.OFF -> Pair(Color.parseColor("#6B7280"), Color.parseColor("#374151"))
        State.ERROR -> Pair(Color.parseColor("#FF5C7A"), Color.parseColor("#9F1239"))
        State.NEED_MODEL, State.LOADING -> Pair(Color.parseColor("#FBBF24"), Color.parseColor("#B45309"))
    }

    override fun onDraw(canvas: Canvas) {
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        val cx = width / 2f
        val cy = height / 2f
        val maxR = min(width, height) / 2f
        smooth += (level - smooth) * 0.25f
        val (c1, c2) = colors()

        val base = maxR * 0.52f
        val r = when (state) {
            State.LISTENING -> base * (1f + 0.03f * sin(t * 1.6f))
            State.HEARING -> base * (1f + 0.25f * smooth + 0.02f * sin(t * 6f))
            State.SPEAKING -> base * (1f + 0.06f * sin(t * 7f) + 0.04f * sin(t * 11f))
            State.THINKING, State.TRANSCRIBING -> base * (1f + 0.04f * sin(t * 3f))
            else -> base
        }

        // Äußeres Leuchten
        val glowR = min(maxR, r * 1.9f)
        paint.shader = RadialGradient(cx, cy, glowR, intArrayOf(withAlpha(c1, 110), withAlpha(c2, 40), Color.TRANSPARENT), floatArrayOf(0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, glowR, paint)

        // Ringe beim Zuhören / Sprechen
        if (state == State.LISTENING || state == State.HEARING || state == State.SPEAKING) {
            ring.strokeWidth = maxR * 0.012f
            for (i in 0 until 3) {
                val phase = ((t * (if (state == State.LISTENING) 0.35f else 0.8f)) + i / 3f) % 1f
                val rr = r + (maxR - r) * phase
                ring.color = withAlpha(c1, ((1f - phase) * 120).toInt())
                canvas.drawCircle(cx, cy, rr, ring)
            }
        }

        // Kern
        paint.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.4f, intArrayOf(lighten(c1), c1, c2), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // Denken: rotierende Bögen
        if (state == State.THINKING || state == State.TRANSCRIBING || state == State.LOADING) {
            ring.strokeWidth = maxR * 0.03f
            ring.strokeCap = Paint.Cap.ROUND
            val rr = r * 1.18f
            arc.set(cx - rr, cy - rr, cx + rr, cy + rr)
            ring.color = withAlpha(Color.WHITE, 200)
            canvas.drawArc(arc, (t * 240f) % 360f, 70f, false, ring)
            ring.color = withAlpha(c1, 200)
            canvas.drawArc(arc, (t * 240f + 180f) % 360f, 70f, false, ring)
        }

        // Sprechen: Klangbalken
        if (state == State.SPEAKING || state == State.HEARING) {
            paint.color = withAlpha(Color.WHITE, 230)
            val bars = 5
            val bw = r * 0.12f
            val gap = r * 0.08f
            val total = bars * bw + (bars - 1) * gap
            for (i in 0 until bars) {
                val amp = if (state == State.SPEAKING) 0.35f + 0.65f * ((sin(t * 9f + i * 1.3f) + 1f) / 2f)
                else 0.15f + 0.85f * smooth * (0.6f + 0.4f * ((sin(t * 12f + i) + 1f) / 2f))
                val h = max(bw, r * 0.9f * amp)
                val x = cx - total / 2f + i * (bw + gap)
                arc.set(x, cy - h / 2f, x + bw, cy + h / 2f)
                canvas.drawRoundRect(arc, bw / 2f, bw / 2f, paint)
            }
        }

        if (isShown) postInvalidateOnAnimation()
    }

    private fun withAlpha(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    private fun lighten(c: Int) = Color.rgb(
        min(255, Color.red(c) + 70), min(255, Color.green(c) + 70), min(255, Color.blue(c) + 70)
    )

    @Suppress("unused")
    private val twoPi = 2 * PI
}
