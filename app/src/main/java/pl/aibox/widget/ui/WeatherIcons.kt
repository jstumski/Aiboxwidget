package pl.aibox.widget.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/** Wektorowe ikony pogody rysowane na Canvas (bez emoji i bez zależności od czcionek). */
object WeatherIcons {

    private val SUN = 0xFFFFD95A.toInt()
    private val MOON = 0xFFFFE9A8.toInt()
    private val CLOUD = 0xFFE3EBF4.toInt()
    private val CLOUD_DARK = 0xFFA9BAD0.toInt()
    private val RAIN = 0xFF4FB3FF.toInt()
    private val SNOW = 0xFFFFFFFF.toInt()
    private val FOG = 0xFFC9D6E3.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    /** s = bok kwadratu, w którym mieści się ikona; (cx, cy) = środek. */
    fun draw(c: Canvas, code: Int, day: Boolean, cx: Float, cy: Float, s: Float) {
        when (code) {
            0, 1 -> if (day) sun(c, cx, cy, s * 0.26f) else moon(c, cx, cy, s * 0.34f)
            2 -> {
                val y = cy + 0.08f * s
                if (day) sun(c, cx + 0.2f * s, y - 0.2f * s, s * 0.17f)
                else moon(c, cx + 0.2f * s, y - 0.2f * s, s * 0.2f)
                cloud(c, cx - 0.04f * s, y + 0.1f * s, 0.8f * s, CLOUD)
            }
            3 -> cloud(c, cx, cy + 0.03f * s, 0.95f * s, CLOUD)
            45, 48 -> fog(c, cx, cy, s)
            in 51..67, in 80..82 -> {
                val w = 0.9f * s
                val y = cy - 0.08f * w
                cloud(c, cx, y, w, CLOUD_DARK)
                drops(c, cx, y + 0.30f * w, w)
            }
            71, 73, 75, 77, 85, 86 -> {
                val w = 0.9f * s
                val y = cy - 0.08f * w
                cloud(c, cx, y, w, CLOUD)
                flakes(c, cx, y + 0.30f * w, w)
            }
            95, 96, 99 -> {
                val w = 0.9f * s
                val y = cy - 0.12f * w
                cloud(c, cx, y, w, CLOUD_DARK)
                bolt(c, cx, y + 0.30f * w, w)
            }
            else -> cloud(c, cx, cy + 0.03f * s, 0.95f * s, CLOUD)
        }
    }

    /** Odległość prawej krawędzi rysunku od środka (cx), w jednostkach s: do wyrównania ikony do prawej krawędzi. */
    fun rightExtent(code: Int, day: Boolean): Float = when (code) {
        0, 1 -> if (day) 0.47f else 0.30f
        2 -> if (day) 0.51f else 0.40f
        45, 48 -> 0.42f
        in 51..67, in 80..82, 71, 73, 75, 77, 85, 86, 95, 96, 99 -> 0.38f
        else -> 0.40f
    }

    private fun sun(c: Canvas, cx: Float, cy: Float, r: Float) {
        fill.color = SUN
        c.drawCircle(cx, cy, r, fill)
        stroke.color = SUN
        stroke.strokeWidth = r * 0.34f
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val ca = cos(a).toFloat()
            val sa = sin(a).toFloat()
            c.drawLine(cx + ca * r * 1.4f, cy + sa * r * 1.4f, cx + ca * r * 1.8f, cy + sa * r * 1.8f, stroke)
        }
    }

    private fun moon(c: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.addCircle(cx, cy, r, Path.Direction.CW)
        val cut = Path()
        cut.addCircle(cx + r * 0.5f, cy - r * 0.35f, r * 0.85f, Path.Direction.CW)
        path.op(cut, Path.Op.DIFFERENCE)
        fill.color = MOON
        c.drawPath(path, fill)
    }

    /** Chmura: góra ok. cy - 0.36w, podstawa cy + 0.30w. */
    private fun cloud(c: Canvas, cx: Float, cy: Float, w: Float, color: Int) {
        val d = 0.035f * w
        cloudShape(c, cx + d, cy + d, w, shade(color))
        cloudShape(c, cx, cy, w, color)
    }

    private fun shade(col: Int): Int {
        val r = (android.graphics.Color.red(col) * 0.72f).toInt()
        val g = (android.graphics.Color.green(col) * 0.72f).toInt()
        val b = (android.graphics.Color.blue(col) * 0.75f).toInt()
        return android.graphics.Color.rgb(r, g, b)
    }

    private fun cloudShape(c: Canvas, cx: Float, cy: Float, w: Float, color: Int) {
        fill.color = color
        c.drawCircle(cx - 0.22f * w, cy + 0.02f * w, 0.18f * w, fill)
        c.drawCircle(cx + 0.02f * w, cy - 0.10f * w, 0.26f * w, fill)
        c.drawCircle(cx + 0.26f * w, cy + 0.06f * w, 0.16f * w, fill)
        rect.set(cx - 0.40f * w, cy + 0.02f * w, cx + 0.42f * w, cy + 0.30f * w)
        c.drawRoundRect(rect, 0.14f * w, 0.14f * w, fill)
    }

    private fun drops(c: Canvas, cx: Float, base: Float, w: Float) {
        stroke.color = RAIN
        stroke.strokeWidth = 0.055f * w
        for (dx in floatArrayOf(-0.2f, 0f, 0.2f)) {
            val x = cx + dx * w
            c.drawLine(x + 0.03f * w, base + 0.07f * w, x - 0.03f * w, base + 0.20f * w, stroke)
        }
    }

    private fun flakes(c: Canvas, cx: Float, base: Float, w: Float) {
        fill.color = SNOW
        c.drawCircle(cx - 0.2f * w, base + 0.10f * w, 0.045f * w, fill)
        c.drawCircle(cx, base + 0.20f * w, 0.045f * w, fill)
        c.drawCircle(cx + 0.2f * w, base + 0.10f * w, 0.045f * w, fill)
    }

    private fun bolt(c: Canvas, cx: Float, base: Float, w: Float) {
        path.reset()
        path.moveTo(cx + 0.06f * w, base - 0.02f * w)
        path.lineTo(cx - 0.08f * w, base + 0.15f * w)
        path.lineTo(cx + 0.00f * w, base + 0.15f * w)
        path.lineTo(cx - 0.06f * w, base + 0.30f * w)
        path.lineTo(cx + 0.12f * w, base + 0.10f * w)
        path.lineTo(cx + 0.03f * w, base + 0.10f * w)
        path.close()
        fill.color = SUN
        c.drawPath(path, fill)
    }

    private fun fog(c: Canvas, cx: Float, cy: Float, s: Float) {
        stroke.color = FOG
        stroke.strokeWidth = 0.07f * s
        val halves = floatArrayOf(0.42f, 0.34f, 0.42f, 0.28f)
        for (i in 0 until 4) {
            val y = cy - 0.24f * s + i * 0.16f * s
            val off = if (i % 2 == 1) 0.06f * s else 0f
            c.drawLine(cx - halves[i] * s + off, y, cx + halves[i] * s + off, y, stroke)
        }
    }
}
