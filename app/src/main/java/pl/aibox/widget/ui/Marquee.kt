package pl.aibox.widget.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock

/**
 * Tekst w jednej linii. Gdy mieści się w maxW, rysuje go normalnie; gdy nie,
 * przewija go w tę i z powrotem z pauzami na obu końcach. Wymaga textAlign = LEFT.
 */
class Marquee(private val speedDp: Float = 36f, private val pauseMs: Float = 1500f, private val loop: Boolean = false) {
    private var key = ""
    private var t0 = 0L
    var active = false
        private set

    private fun drawOutlined(c: Canvas, text: String, x: Float, y: Float, p: Paint, o: Paint?) {
        if (o != null) {
            o.textSize = p.textSize
            o.typeface = p.typeface
            o.letterSpacing = p.letterSpacing
            o.strokeWidth = p.textSize * 0.11f
            c.drawText(text, x, y, o)
        }
        c.drawText(text, x, y, p)
    }

    fun idle() { active = false }

    fun draw(c: Canvas, text: String, p: Paint, x: Float, baseline: Float, maxW: Float, dp: Float, center: Boolean = false, outline: Paint? = null) {
        if (text != key) {
            key = text
            t0 = SystemClock.uptimeMillis()
        }
        val tw = p.measureText(text)
        if (tw <= maxW) {
            active = false
            val tx = if (center) x + (maxW - tw) / 2f else x
            drawOutlined(c, text, tx, baseline, p, outline)
            return
        }
        active = true
        val fm = p.fontMetrics
        if (loop) {
            // płynny przewijany pasek: tekst jedzie w lewo, za nim wraca jego kopia
            val gap = maxW * 0.3f
            val span = tw + gap
            val run = span / (speedDp * dp) * 1000f
            val cyc = (pauseMs + run).toLong().coerceAtLeast(1L)
            val tt = ((SystemClock.uptimeMillis() - t0) % cyc).toFloat()
            val o = if (tt < pauseMs) 0f else Math.round((tt - pauseMs) / 1000f * speedDp * dp).toFloat()
            c.save()
            c.clipRect(x, baseline + fm.ascent, x + maxW, baseline + fm.descent)
            drawOutlined(c, text, x - o, baseline, p, outline)
            drawOutlined(c, text, x - o + span, baseline, p, outline)
            c.restore()
            return
        }
        val overflow = tw - maxW
        val travel = overflow / (speedDp * dp) * 1000f
        val cycle = 2f * (pauseMs + travel)
        val t = ((SystemClock.uptimeMillis() - t0) % cycle.toLong().coerceAtLeast(1L)).toFloat()
        val off = when {
            t < pauseMs -> 0f
            t < pauseMs + travel -> (t - pauseMs) / travel * overflow
            t < 2f * pauseMs + travel -> overflow
            else -> (1f - (t - 2f * pauseMs - travel) / travel) * overflow
        }
        c.save()
        c.clipRect(x, baseline + fm.ascent, x + maxW, baseline + fm.descent)
        drawOutlined(c, text, x - off, baseline, p, outline)
        c.restore()
    }
}
