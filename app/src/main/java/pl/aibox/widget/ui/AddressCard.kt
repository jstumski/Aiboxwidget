package pl.aibox.widget.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

/** Pin i miejscowość u góry; pod spodem ulica: mieści się albo przewija się jak biegnąca linia. */
class AddressCard(context: Context) : NeonCard(context, "Lokalizacja", Palette.GREEN, false) {

    private var street = "Szukam lokalizacji…"
    private var city = ""

    private val streetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.TEXT
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val cityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.LIME
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.LIME }
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.CARD }
    private val tri = Path()
    private val streetM = Marquee()
    private val cityM = Marquee()

    private var alt: Double? = null
    private var used = 0
    private var total = 0
    private val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }

    /** Wysokość n.p.m. (z GPS) i liczba satelitów (użyte/widoczne) w prawym górnym rogu. */
    fun setGnss(alt: Double?, used: Int, total: Int) {
        this.alt = alt
        this.used = used
        this.total = total
        invalidate()
    }

    /** Pozycje informacji: 0 = wysokość, 1 = satelity. */
    private fun items(): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        alt?.let { out += 0 to (Math.round(it).toString() + " m") }
        if (total > 0) out += 1 to "$used/$total"
        return out
    }

    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPath = Path()

    private fun drawInfoIcon(c: Canvas, type: Int, cx: Float, cy: Float, s: Float) {
        if (type == 0) {
            iconPath.reset()
            iconPath.moveTo(cx - 0.5f * s, cy + 0.38f * s)
            iconPath.lineTo(cx - 0.12f * s, cy - 0.38f * s)
            iconPath.lineTo(cx + 0.1f * s, cy + 0.02f * s)
            iconPath.lineTo(cx + 0.24f * s, cy - 0.2f * s)
            iconPath.lineTo(cx + 0.5f * s, cy + 0.38f * s)
            iconPath.close()
            c.drawPath(iconPath, iconPaint)
        } else {
            c.save()
            c.rotate(-45f, cx, cy)
            c.drawRect(cx - 0.13f * s, cy - 0.13f * s, cx + 0.13f * s, cy + 0.13f * s, iconPaint)
            c.drawRect(cx - 0.5f * s, cy - 0.1f * s, cx - 0.2f * s, cy + 0.1f * s, iconPaint)
            c.drawRect(cx + 0.2f * s, cy - 0.1f * s, cx + 0.5f * s, cy + 0.1f * s, iconPaint)
            c.restore()
        }
    }

    fun show(street: String, city: String) {
        this.street = street
        this.city = city
        invalidate()
    }

    private var bearing: Float? = null

    fun setBearing(b: Float?) {
        bearing = b
        invalidate()
    }

    private fun dirLetter(b: Float): String =
        listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((b % 360f) + 360f) % 360f / 45f + 0.5f).toInt() % 8]

    private val boxRect = RectF()
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Wiersz: pin + miejscowość (przewijana) po lewej, wysokość i satelity po prawej. */
    private fun drawCityInfo(c: Canvas, th: Theme, top: Float, rh: Float, pills: Boolean) {
        val pinS = rh * 0.95f
        val its = items()
        var isz = rh * 0.8f
        var infoW = 0f
        val maxInfo = content.width() * 0.5f
        val padX = if (pills) 6f * dp else 0f
        if (its.isNotEmpty()) {
            infoPaint.color = Palette.alpha(th.text, 0xC8)
            iconPaint.color = infoPaint.color
            for (pass in 0..3) {
                infoPaint.textSize = isz * 0.9f
                infoW = 0f
                for (it in its) infoW += isz + 3f * dp + infoPaint.measureText(it.second) + 2f * padX + 6f * dp
                if (infoW <= maxInfo) break
                isz = (isz * maxInfo / infoW).coerceAtLeast(rh * 0.45f)
            }
        }
        drawPin(c, content.left + pinS * 0.45f, top + rh / 2f, pinS)
        if (city.isEmpty()) cityM.idle()
        if (city.isNotEmpty()) {
            val tx = content.left + pinS + 8f * dp
            val cw = (content.right - tx - infoW).coerceAtLeast(1f)
            TextFit.fitOrScroll(cityPaint, city, cw, rh * 0.92f, rh * 0.92f, 11f * sp, rh * 0.92f)
            val fm = cityPaint.fontMetrics
            cityM.draw(c, city, cityPaint, tx, top + rh / 2f - (fm.ascent + fm.descent) / 2f, cw, dp, false, outlineFor(cityPaint))
        }
        if (its.isNotEmpty()) {
            val f = infoPaint.fontMetrics
            val cy = top + rh / 2f
            var x = content.right
            for (it in its.asReversed()) {
                val tw = infoPaint.measureText(it.second)
                if (pills) {
                    val pw = isz + 3f * dp + tw + 2f * padX
                    boxPaint.color = Palette.alpha(th.text, 0x22)
                    boxRect.set(x - pw, cy - rh * 0.5f, x, cy + rh * 0.5f)
                    c.drawRoundRect(boxRect, rh * 0.5f, rh * 0.5f, boxPaint)
                    x -= padX
                }
                drawText(c, it.second, x, cy - (f.ascent + f.descent) / 2f, infoPaint)
                x -= tw + 3f * dp
                drawInfoIcon(c, it.first, x - isz / 2f, cy, isz * 0.9f)
                x -= isz + padX + 6f * dp
            }
        }
    }

    private fun drawArrow(c: Canvas, cx: Float, cy: Float, s: Float, deg: Float, color: Int) {
        boxPaint.color = color
        c.save()
        c.rotate(deg, cx, cy)
        tri.reset()
        tri.moveTo(cx, cy - 0.5f * s)
        tri.lineTo(cx + 0.38f * s, cy + 0.45f * s)
        tri.lineTo(cx, cy + 0.2f * s)
        tri.lineTo(cx - 0.38f * s, cy + 0.45f * s)
        tri.close()
        c.drawPath(tri, boxPaint)
        c.restore()
    }

    private fun drawVariant(c: Canvas, th: Theme, v: Int) {
        val h = content.height()
        val w = content.width()
        val gap = 4f * dp
        when (v) {
            1 -> { // plakietki: miejscowość i plakietki u góry, ulica pod spodem
                val rh = h * 0.30f
                drawCityInfo(c, th, content.top + h * 0.04f, rh, true)
                val top = content.top + h * 0.04f + rh + gap
                val ah = content.bottom - top
                TextFit.fitOrScroll(streetPaint, street, w, ah, ah * 0.92f, 14f * sp, ah * 0.92f)
                val sf = streetPaint.fontMetrics
                streetM.draw(c, street, streetPaint, content.left, top + ah / 2f - (sf.ascent + sf.descent) / 2f, w, dp, false, outlineFor(streetPaint))
            }
            2 -> { // znak drogowy
                val rh = h * 0.28f
                val signH = h - rh - gap
                boxPaint.style = Paint.Style.FILL
                boxPaint.color = 0xFF1C5FB5.toInt()
                boxRect.set(content.left, content.top, content.right, content.top + signH)
                c.drawRoundRect(boxRect, 8f * dp, 8f * dp, boxPaint)
                boxPaint.style = Paint.Style.STROKE
                boxPaint.strokeWidth = 2f * dp
                boxPaint.color = 0xFFFFFFFF.toInt()
                boxRect.inset(2.5f * dp, 2.5f * dp)
                c.drawRoundRect(boxRect, 6f * dp, 6f * dp, boxPaint)
                boxPaint.style = Paint.Style.FILL
                val ip = 10f * dp
                val iw = w - 2f * ip
                val saved = streetPaint.color
                streetPaint.color = 0xFFFFFFFF.toInt()
                TextFit.fitOrScroll(streetPaint, street, iw, signH * 0.7f, signH * 0.7f, 14f * sp, signH * 0.7f)
                val sf = streetPaint.fontMetrics
                streetM.draw(c, street, streetPaint, content.left + ip, content.top + signH / 2f - (sf.ascent + sf.descent) / 2f, iw, dp, false, null)
                streetPaint.color = saved
                drawCityInfo(c, th, content.top + signH + gap, rh, false)
            }
            else -> { // kierunek jazdy
                val rh = h * 0.30f
                val topH = h - rh - gap
                val cw = topH * 0.9f
                val sw = (w - cw - 8f * dp).coerceAtLeast(1f)
                TextFit.fitOrScroll(streetPaint, street, sw, topH * 0.9f, topH * 0.9f, 14f * sp, topH * 0.9f)
                val sf = streetPaint.fontMetrics
                streetM.draw(c, street, streetPaint, content.left, content.top + topH / 2f - (sf.ascent + sf.descent) / 2f, sw, dp, false, outlineFor(streetPaint))
                val b = bearing
                val cx = content.right - cw / 2f
                val cy = content.top + topH * 0.4f
                drawArrow(c, cx, cy, topH * 0.55f, b ?: 0f, if (b != null) th.accent else Palette.alpha(th.text, 0x55))
                infoPaint.textSize = topH * 0.24f
                infoPaint.textAlign = Paint.Align.CENTER
                infoPaint.color = Palette.alpha(th.text, 0xC8)
                val inf = infoPaint.fontMetrics
                drawText(c, if (b != null) dirLetter(b) else "—", cx, content.top + topH - inf.descent, infoPaint)
                infoPaint.textAlign = Paint.Align.RIGHT
                drawCityInfo(c, th, content.top + topH + gap, rh, false)
            }
        }
        if (streetM.active || cityM.active) postInvalidateOnAnimation()
    }

    private fun rowH() = content.height() * 0.34f
    private fun gap() = 1f * dp

    override fun drawContent(c: Canvas) {
        val th = Themes.current
        val soft = th.style == 5
        streetPaint.color = th.text
        streetPaint.letterSpacing = if (soft) 0.01f else 0f
        cityPaint.color = th.accent
        cityPaint.letterSpacing = if (soft) 0.02f else 0f
        pinPaint.color = th.accent
        holePaint.color = th.hole
        val v = context.getSharedPreferences("cache", Context.MODE_PRIVATE).getInt("addr_variant", 0)
        if (v != 0) { drawVariant(c, th, v); return }
        val h = content.height()
        val rh = rowH()
        val areaH = (h - rh - gap()).coerceAtLeast(1f)

        TextFit.fitOrScroll(streetPaint, street, content.width(), areaH, h * 0.5f, 16f * sp, 24f * sp)
        val sf = streetPaint.fontMetrics
        val lineH = sf.descent - sf.ascent

        // cały blok (miejscowość + ulica) wyśrodkowany w pionie, bez dodatkowego odstępu między nimi
        val block = rh + gap() + lineH
        val top0 = content.top + ((h - block) / 2f).coerceAtLeast(0f)

        val pinS = rh * 0.95f
        val its = items()
        var isz = rh * 0.85f
        var infoW = 0f
        val maxInfo = content.width() * 0.36f
        if (its.isNotEmpty()) {
            infoPaint.color = Palette.alpha(th.text, 0xB0)
            iconPaint.color = infoPaint.color
            for (pass in 0..3) {
                infoPaint.textSize = isz
                infoW = 0f
                for (it in its) infoW += isz + 3f * dp + infoPaint.measureText(it.second) + 8f * dp
                if (infoW <= maxInfo) break
                isz = (isz * maxInfo / infoW).coerceAtLeast(rh * 0.5f)
            }
        }
        drawPin(c, content.left + pinS * 0.45f, top0 + rh / 2f, pinS)
        if (city.isEmpty()) cityM.idle()
        if (city.isNotEmpty()) {
            val tx = content.left + pinS + 8f * dp
            val cw = content.right - tx - infoW
            TextFit.fitOrScroll(cityPaint, city, cw, rh * 0.92f, rh * 0.92f, 12f * sp, rh * 0.92f)
            val fm = cityPaint.fontMetrics
            cityM.draw(c, city, cityPaint, tx, top0 + rh / 2f - (fm.ascent + fm.descent) / 2f, cw, dp, false, outlineFor(cityPaint))
        }
        if (its.isNotEmpty()) {
            val f = infoPaint.fontMetrics
            val cy = top0 + rh / 2f
            var x = content.right
            for (it in its.asReversed()) {
                drawText(c, it.second, x, cy - (f.ascent + f.descent) / 2f, infoPaint)
                x -= infoPaint.measureText(it.second) + 3f * dp
                drawInfoIcon(c, it.first, x - isz / 2f, cy, isz)
                x -= isz + 8f * dp
            }
        }
        TextFit.fitOrScroll(streetPaint, street, content.width(), areaH, h * 0.5f, 16f * sp, 24f * sp)
        streetM.draw(c, street, streetPaint, content.left, top0 + rh + gap() - sf.ascent, content.width(), dp, false, outlineFor(streetPaint))
        if (streetM.active || cityM.active) postInvalidateOnAnimation()
    }

    private fun drawPin(c: Canvas, cx: Float, cy: Float, s: Float) {
        val r = s * 0.3f
        val py = cy - s * 0.14f
        tri.reset()
        tri.moveTo(cx - r * 0.88f, py + r * 0.48f)
        tri.lineTo(cx, cy + s * 0.5f)
        tri.lineTo(cx + r * 0.88f, py + r * 0.48f)
        tri.close()
        c.drawPath(tri, pinPaint)
        c.drawCircle(cx, py, r, pinPaint)
        c.drawCircle(cx, py, r * 0.42f, holePaint)
    }
}
