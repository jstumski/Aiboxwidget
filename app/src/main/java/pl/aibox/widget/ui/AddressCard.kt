package pl.aibox.widget.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** Jedna linia adresu (ulica + numer albo miejscowość + numer) na niebieskiej tablicy z białą ramką. */
class AddressCard(context: Context) : NeonCard(context, "Lokalizacja", Palette.GREEN, false) {

    private var street = "Szukam lokalizacji…"

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val streetM = Marquee(speedDp = 55f, pauseMs = 1200f, loop = true)

    /** Miejscowość jest teraz tylko w module pogody; parametr zostaje dla zgodności wywołań. */
    @Suppress("UNUSED_PARAMETER")
    fun show(street: String, city: String) {
        val st = street.trim()
        this.street = street
        if (st.isNotEmpty() && st.length <= 8 && st.first().isDigit() && city.isNotBlank()) this.street = "$city $st"
        invalidate()
    }

    @Suppress("UNUSED_PARAMETER")
    fun setBearing(b: Float?) {
    }

    override fun drawContent(c: Canvas) {
        val h = content.height()
        val w = content.width()
        val ph = h * 0.92f
        val top = content.top + (h - ph) / 2f
        val r = (ph * 0.18f).coerceAtMost(12f * dp)
        plate.style = Paint.Style.FILL
        plate.color = 0xFF1C5FB5.toInt()
        rect.set(content.left, top, content.right, top + ph)
        c.drawRoundRect(rect, r, r, plate)
        plate.style = Paint.Style.STROKE
        plate.strokeWidth = (ph * 0.04f).coerceAtLeast(1.5f * dp)
        plate.color = 0xFFFFFFFF.toInt()
        val inset = plate.strokeWidth * 1.6f
        rect.inset(inset, inset)
        c.drawRoundRect(rect, r * 0.7f, r * 0.7f, plate)
        plate.style = Paint.Style.FILL

        val ip = ph * 0.22f
        val iw = (w - 2f * ip).coerceAtLeast(1f)
        val th = ph * 0.62f
        TextFit.fitOrScroll(textPaint, street, iw, th, th, th * 0.6f, th * 0.85f)
        val f = textPaint.fontMetrics
        streetM.draw(c, street, textPaint, content.left + ip, top + ph / 2f - (f.ascent + f.descent) / 2f, iw, dp, false, null)
        if (streetM.active) postInvalidateOnAnimation()
    }
}
