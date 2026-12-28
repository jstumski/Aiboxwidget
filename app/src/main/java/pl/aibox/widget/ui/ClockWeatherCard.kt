package pl.aibox.widget.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import pl.aibox.widget.Api
import pl.aibox.widget.WeatherData
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Jeden moduł: godzina + ikona pogody u góry, niżej temperatura (min|max) i data,
 * na dole miasto i opis (przewijane). Wszystko skaluje się z wysokością/szerokością karty.
 * Dotknięcie odświeża pogodę.
 */
class ClockWeatherCard(context: Context) : NeonCard(context, "Zegar i pogoda", Palette.AMBER, false) {

    var onRefresh: (() -> Unit)? = null

    private var temp: Int? = null
    private var code = 3
    private var day = true
    private var hi = 0
    private var lo = 0
    private var city = ""
    private var status: String? = "Ładowanie…"
    private var alt: Double? = null

    fun setAlt(a: Double?) {
        alt = a
        invalidate()
    }

    private val altPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val altPath = android.graphics.Path()
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plateText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF111111.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val plateRect = android.graphics.RectF()

    /** Ikona pogody: większa i przesunięta w stronę zegara/temperatury (a nie przy prawej krawędzi). */
    private fun drawWeatherIcon(c: Canvas, freeLeft: Float, freeW: Float, rowA: Float) {
        val size = minOf(rowA * 1.0f, freeW * 0.95f)
        val cx = freeLeft + size / 2f + (freeW - size) * 0.2f
        WeatherIcons.draw(c, code, day, cx, content.top + rowA * 0.54f, size)
    }

    /** Ikona góry (przy wysokości n.p.m.) o środku w (cx, cy) i szerokości s. */
    private fun drawMountain(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        altPath.reset()
        altPath.moveTo(cx - 0.5f * s, cy + 0.38f * s)
        altPath.lineTo(cx - 0.12f * s, cy - 0.38f * s)
        altPath.lineTo(cx + 0.1f * s, cy + 0.02f * s)
        altPath.lineTo(cx + 0.24f * s, cy - 0.2f * s)
        altPath.lineTo(cx + 0.5f * s, cy + 0.38f * s)
        altPath.close()
        platePaint.style = Paint.Style.FILL
        platePaint.color = color
        c.drawPath(altPath, platePaint)
    }

    /** Miejscowość jako biała tablica z czarnym napisem i ramką. */
    private fun drawCityPlate(c: Canvas, left: Float, cy: Float, maxW: Float, ph: Float, text: String) {
        val r = (ph * 0.16f).coerceAtMost(8f * dp)
        val pad = ph * 0.24f
        val th = ph * 0.84f
        TextFit.fitOrScroll(plateText, text, (maxW - 2f * pad).coerceAtLeast(1f), th, th, 11f * sp, th)
        val tw = plateText.measureText(text)
        val pw = minOf(maxW, tw + 2f * pad)
        plateRect.set(left, cy - ph / 2f, left + pw, cy + ph / 2f)
        platePaint.style = Paint.Style.FILL
        platePaint.color = 0xFFFFFFFF.toInt()
        c.drawRoundRect(plateRect, r, r, platePaint)
        platePaint.style = Paint.Style.STROKE
        platePaint.strokeWidth = (ph * 0.05f).coerceAtLeast(1.5f * dp)
        platePaint.color = 0xFF111111.toInt()
        plateRect.inset(platePaint.strokeWidth * 1.4f, platePaint.strokeWidth * 1.4f)
        c.drawRoundRect(plateRect, r * 0.7f, r * 0.7f, platePaint)
        platePaint.style = Paint.Style.FILL
        val f = plateText.fontMetrics
        infoM.draw(c, text, plateText, left + pad, cy - (f.ascent + f.descent) / 2f, pw - 2f * pad, dp, false, null)
        if (infoM.active) postInvalidateOnAnimation()
    }

    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = light }
    private val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = light }
    private val hiloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = medium }
    private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = medium
        textAlign = Paint.Align.RIGHT
    }
    private val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = medium }
    private val skyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val infoM = Marquee()
    private val condM = Marquee()
    private val pl = Locale("pl", "PL")
    private val dayFmt = SimpleDateFormat("EEE", pl)
    private val dateFmt = SimpleDateFormat("dd/MM", pl)
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            invalidate()
            ticker.postDelayed(this, 1000L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ticker.post(tick)
    }

    override fun onDetachedFromWindow() {
        ticker.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    fun show(w: WeatherData) {
        temp = w.temp; code = w.code; day = w.isDay
        hi = w.hi; lo = w.lo; status = null
        updateSky()
        invalidate()
    }

    fun setCity(c: String) {
        city = c
        invalidate()
    }

    fun showError(msg: String) {
        if (temp == null) {
            status = msg
            invalidate()
        }
    }

    private fun p(a: Long, b: Long) = a.toInt() to b.toInt()

    private fun skyColors(): Pair<Int, Int> = when {
        temp == null -> p(0xFF2A3647, 0xFF161E29)
        !day -> p(0xFF1B2A4E, 0xFF0A1226)
        code in 71..77 || code in 85..86 -> p(0xFF8FA6BD, 0xFF5F7690)
        code in 95..99 -> p(0xFF3A3F52, 0xFF1B1E2B)
        code in 51..67 || code in 80..82 -> p(0xFF566B82, 0xFF2F4054)
        code in 45..48 -> p(0xFF8E9BA6, 0xFF5E6A75)
        code in 2..3 -> p(0xFF7C93AB, 0xFF4A627A)
        else -> p(0xFF4A9BE8, 0xFF1F6FC4)
    }

    private var skyTheme: Theme? = null

    override fun borderColor(t: Theme): Int = t.weatherBorder

    private fun updateSky() {
        if (card.height() <= 0f) return
        skyTheme = Themes.current
        val (a, b) = Themes.current.weatherBg ?: skyColors()
        skyPaint.shader = LinearGradient(0f, card.top, 0f, card.bottom, a, b, Shader.TileMode.CLAMP)
    }

    override fun onContentLayout() = updateSky()

    override fun drawBackdrop(c: Canvas) {
        if (skyPaint.shader == null || skyTheme !== Themes.current) updateSky()
        c.drawRoundRect(card, radius, radius, skyPaint)
    }

    override fun drawContent(c: Canvas) {
        val th = Themes.current
        val wt = th.weatherText
        val bold = th.bold
        val soft = th.style == 5
        val face = if (bold) Typeface.DEFAULT_BOLD else medium
        val faceSec = if (bold) Typeface.DEFAULT_BOLD else medium
        timePaint.color = wt; timePaint.typeface = face
        timePaint.fontFeatureSettings = "tnum"
        // Lekki tracking na dużym zegarze (bardziej nowoczesny wygląd)
        timePaint.letterSpacing = if (soft) 0.06f else 0.02f
        tempPaint.color = wt; tempPaint.typeface = face
        tempPaint.letterSpacing = if (soft) 0.03f else 0f
        hiloPaint.color = Palette.alpha(wt, 0xFF); hiloPaint.typeface = faceSec
        datePaint.color = Palette.alpha(wt, 0xFF); datePaint.typeface = faceSec
        infoPaint.color = wt; infoPaint.typeface = faceSec
        infoPaint.letterSpacing = 0f
        hiloPaint.letterSpacing = 0f
        datePaint.letterSpacing = 0f

        val w = content.width()
        val h = content.height()
        val variant = context.getSharedPreferences("cache", Context.MODE_PRIVATE).getInt("cw_variant", 0)
        if (variant == 1) { drawClockFirst(c, w, h); return }
        if (variant == 2) { drawWeatherFirst(c, w, h); return }
        if (variant == 3) { drawBands(c, w, h); return }
        val gap = 8f * dp
        val now = Calendar.getInstance()
        val time = String.format(Locale.US, "%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
        val leftW = w * 0.60f
        val rightX = content.left + leftW + gap
        val rightW = (content.right - rightX).coerceAtLeast(1f)
        val rcx = rightX + rightW / 2f

        // lewa kolumna: zegar, tablica miejscowości, opis i data
        val clockH = h * 0.50f
        val plateH = h * 0.28f
        val textH = h - clockH - plateH
        TextFit.singleLine(timePaint, "00:00", leftW, clockH, clockH)
        val tf = timePaint.fontMetrics
        timePaint.textAlign = Paint.Align.LEFT
        drawText(c, time, content.left, content.top + clockH / 2f - (tf.ascent + tf.descent) / 2f, timePaint)
        drawCityPlate(c, content.left, content.top + clockH + plateH / 2f, leftW, plateH * 0.94f, city.ifEmpty { "—" })
        // prawa kolumna: ikona, temperatura, min/max, wysokość
        val iconH = h * 0.46f
        val tempH = h * 0.32f
        val hiloH = 0f
        val altH = h - iconH - tempH - hiloH
        WeatherIcons.draw(c, code, day, rcx, content.top + iconH / 2f, minOf(iconH * 1.1f, rightW))
        val tempText = temp?.let { "$it°C" } ?: "--°"
        TextFit.singleLine(tempPaint, "-00°C", rightW, tempH, tempH)
        tempPaint.textAlign = Paint.Align.CENTER
        val tpf = tempPaint.fontMetrics
        drawText(c, tempText, rcx, content.top + iconH + tempH / 2f - (tpf.ascent + tpf.descent) / 2f, tempPaint)
        tempPaint.textAlign = Paint.Align.LEFT
        val line = status ?: Api.describe(code)
        val dh = h - iconH - tempH
        TextFit.fitOrScroll(hiloPaint, line, rightW, dh * 0.8f, dh * 0.8f, 9f * sp, dh * 0.8f)
        val hf = hiloPaint.fontMetrics
        hiloPaint.textAlign = Paint.Align.LEFT
        condM.draw(c, line, hiloPaint, rightX, content.top + iconH + tempH + dh / 2f - (hf.ascent + hf.descent) / 2f, rightW, dp, false, outlineFor(hiloPaint))
        if (condM.active) postInvalidateOnAnimation()

        val a = alt
        if (a != null) {
            val txt = Math.round(a).toString() + " m"
            hiloBig.color = Palette.alpha(th.weatherText, 0xFF)
            hiloBig.textSize = (textH * 0.7f).coerceAtLeast(10f * sp)
            hiloBig.textAlign = Paint.Align.LEFT
            val ms = hiloBig.textSize * 1.05f
            val ay = content.top + clockH + plateH + textH / 2f
            drawMountain(c, content.left + ms * 0.5f, ay, ms, hiloBig.color)
            val f = hiloBig.fontMetrics
            drawText(c, txt, content.left + ms * 1.15f, ay - (f.ascent + f.descent) / 2f, hiloBig)
        }
    }

    private val hiloBig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun nowParts(): Triple<String, String, Calendar> {
        val now = Calendar.getInstance()
        val time = String.format(Locale.US, "%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
        val date = dayFmt.format(now.time).trimEnd('.') + " " + dateFmt.format(now.time)
        return Triple(time, date, now)
    }

    /** Wariant B: zegar dominuje, jedna linia z pogodą pod spodem. */
    private fun split2(t: String): Pair<String, String>? {
        val idx = t.indices.filter { t[it] == ' ' || t[it] == '-' }.filter { it > 0 && it < t.length - 1 }
        if (idx.isEmpty()) return null
        val best = idx.minByOrNull { Math.abs(it - (t.length - it - 1)) } ?: return null
        return if (t[best] == '-') t.substring(0, best + 1) to t.substring(best + 1).trim()
        else t.substring(0, best) to t.substring(best + 1).trim()
    }

    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Wariant D: trzy pasy. Góra: zegar + opis | ikona + temperatura; środek: wysokość; dół: tablica miejscowości. */
    private fun drawBands(c: Canvas, w: Float, h: Float) {
        val th = Themes.current
        val topH = h * 0.56f
        val gap = 4f * dp
        val now = Calendar.getInstance()
        val time = String.format(Locale.US, "%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))

        // zegar
        val clockH = topH * 0.80f
        TextFit.singleLine(timePaint, "00:00", w * 0.50f, clockH, clockH)
        val tf = timePaint.fontMetrics
        timePaint.textAlign = Paint.Align.LEFT
        val axisY = content.top + topH * 0.40f
        drawText(c, time, content.left, axisY - (tf.ascent + tf.descent) / 2f, timePaint)
        val clockW = timePaint.measureText(time)

        val right = content.right - 2f * dp
        val baseY = content.top + topH - 3f * dp

        // temperatura po prawej, tuż przed nią ikona; wszystko na jednej osi z zegarem
        val tempText = temp?.let { "$it°C" } ?: "--°"
        TextFit.singleLine(tempPaint, "-00°C", w * 0.34f, topH * 0.62f, topH * 0.62f)
        tempPaint.textAlign = Paint.Align.RIGHT
        val tpf = tempPaint.fontMetrics
        val tw0 = tempPaint.measureText(tempText)
        drawText(c, tempText, right, axisY - (tpf.ascent + tpf.descent) / 2f, tempPaint)
        tempPaint.textAlign = Paint.Align.LEFT
        val ext = WeatherIcons.rightExtent(code, day)
        val gapI = 10f * dp
        val iconRight = right - tw0 - gapI
        val availW = iconRight - (content.left + clockW + gapI)
        val iconS = minOf(topH * 1.0f, availW / (ext + 0.42f)).coerceAtLeast(10f * dp)
        WeatherIcons.draw(c, code, day, iconRight - ext * iconS, axisY, iconS)

        // dolna linia pasa: opis pogody po lewej, wysokość po prawej
        val a = alt
        val desc = status ?: Api.describe(code)
        val dw = w * 0.56f
        val maxS = topH * 0.27f
        val maxS2 = topH * 0.21f
        var lines = listOf(desc)
        var ds = TextFit.singleLine(hiloPaint, desc, dw, maxS, maxS)
        if (ds < topH * 0.19f) {
            split2(desc)?.let { (x, y) ->
                val s2 = minOf(TextFit.singleLine(hiloPaint, x, dw, maxS2, maxS2), TextFit.singleLine(hiloPaint, y, dw, maxS2, maxS2))
                if (s2 > ds) { ds = s2; lines = listOf(x, y) }
            }
        }
        hiloPaint.textSize = ds
        hiloPaint.textAlign = Paint.Align.LEFT
        val hf = hiloPaint.fontMetrics
        val lh = (hf.descent - hf.ascent) * 1.02f
        for ((i, ln) in lines.withIndex()) {
            val y = baseY - hf.descent - (lines.size - 1 - i) * lh
            drawText(c, ln, content.left, y, hiloPaint)
        }
        if (a != null) {
            val txt = Math.round(a).toString() + " m"
            hiloBig.color = Palette.alpha(th.weatherText, 0xFF)
            hiloBig.textSize = maxOf(ds, 10f * sp)
            hiloBig.textAlign = Paint.Align.RIGHT
            val f = hiloBig.fontMetrics
            val tw = hiloBig.measureText(txt)
            val ms = hiloBig.textSize * 1.05f
            drawText(c, txt, right, baseY - f.descent, hiloBig)
            drawMountain(c, right - tw - ms * 0.75f, baseY - f.descent - (f.descent - f.ascent) * 0.33f, ms, hiloBig.color)
            hiloBig.textAlign = Paint.Align.LEFT
        }

        // linia podziału
        bandPaint.style = Paint.Style.STROKE
        bandPaint.strokeWidth = 1f * dp
        bandPaint.color = Palette.alpha(th.weatherText, 0x50)
        c.drawLine(content.left, content.top + topH, content.right, content.top + topH, bandPaint)

        // pas dolny: tablica miejscowości na całą szerokość, dwie linie dla długich nazw
        val pt = content.top + topH + gap
        val pb = content.bottom
        val ph = pb - pt
        if (ph < 12f * dp) return
        val rr = (ph * 0.12f).coerceAtMost(10f * dp)
        plateRect.set(content.left, pt, content.right, pb)
        platePaint.style = Paint.Style.FILL
        platePaint.color = 0xFFFFFFFF.toInt()
        c.drawRoundRect(plateRect, rr, rr, platePaint)
        platePaint.style = Paint.Style.STROKE
        platePaint.strokeWidth = (ph * 0.045f).coerceAtLeast(1.5f * dp)
        platePaint.color = 0xFF111111.toInt()
        plateRect.inset(platePaint.strokeWidth * 1.4f, platePaint.strokeWidth * 1.4f)
        c.drawRoundRect(plateRect, rr * 0.7f, rr * 0.7f, platePaint)
        platePaint.style = Paint.Style.FILL
        val name = city.ifEmpty { "—" }
        val aw = w - 2f * (ph * 0.14f)
        var one = TextFit.singleLine(plateText, name, aw, ph * 0.66f, ph * 0.66f)
        var plines = listOf(name)
        var ps = one
        if (one < ph * 0.40f) {
            split2(name)?.let { (x, y) ->
                val s2 = minOf(TextFit.singleLine(plateText, x, aw, ph * 0.36f, ph * 0.36f), TextFit.singleLine(plateText, y, aw, ph * 0.36f, ph * 0.36f))
                if (s2 > one) { ps = s2; plines = listOf(x, y) }
            }
        }
        plateText.textSize = ps
        plateText.textAlign = Paint.Align.CENTER
        val pf = plateText.fontMetrics
        val pcx = content.centerX()
        if (plines.size == 2) {
            val l2 = (pf.descent - pf.ascent) * 1.0f
            val cy0 = pt + ph / 2f - l2 / 2f
            drawText(c, plines[0], pcx, cy0 - (pf.ascent + pf.descent) / 2f, plateText)
            drawText(c, plines[1], pcx, cy0 + l2 - (pf.ascent + pf.descent) / 2f, plateText)
        } else if (plateText.measureText(name) <= aw + 1f) {
            drawText(c, name, pcx, pt + ph / 2f - (pf.ascent + pf.descent) / 2f, plateText)
        } else {
            plateText.textAlign = Paint.Align.LEFT
            TextFit.singleLine(plateText, name, aw * 100f, ph * 0.5f, ph * 0.5f)
            val f2 = plateText.fontMetrics
            infoM.draw(c, name, plateText, content.left + ph * 0.14f, pt + ph / 2f - (f2.ascent + f2.descent) / 2f, aw, dp, false, null)
            if (infoM.active) postInvalidateOnAnimation()
        }
        plateText.textAlign = Paint.Align.LEFT
    }

    private fun drawClockFirst(c: Canvas, w: Float, h: Float) {
        val (time, date, _) = nowParts()
        val rowA = h * 0.68f
        TextFit.singleLine(timePaint, "00:00", w, rowA, rowA)
        val tf = timePaint.fontMetrics
        val tw = timePaint.measureText(time)
        drawText(c, time, content.left + (w - tw) / 2f, content.top + rowA / 2f - (tf.ascent + tf.descent) / 2f, timePaint)
        val lh = h - rowA
        val cond = status ?: Api.describe(code)
        val t = temp?.let { "$it°C" } ?: "--°"
        val txt = listOf(t, city, cond, alt?.let { Math.round(it).toString() + " m n.p.m." } ?: "", date).filter { it.isNotBlank() }.joinToString(" · ")
        val iw = lh * 0.9f
        WeatherIcons.draw(c, code, day, content.left + iw / 2f, content.top + rowA + lh / 2f, iw)
        val aw = w - iw - 6f * dp
        TextFit.fitOrScroll(infoPaint, txt, aw, lh * 0.8f, lh * 0.8f, 9f * sp, lh * 0.8f)
        val inf = infoPaint.fontMetrics
        infoM.draw(c, txt, infoPaint, content.left + iw + 6f * dp, content.top + rowA + lh / 2f - (inf.ascent + inf.descent) / 2f, aw, dp, false, outlineFor(infoPaint))
        if (infoM.active) postInvalidateOnAnimation()
    }

    /** Wariant C: pogoda dominuje, godzina mała. */
    private fun drawWeatherFirst(c: Canvas, w: Float, h: Float) {
        val (time, date, _) = nowParts()
        val gap = 8f * dp
        val rowA = h * 0.52f
        val rowB = h * 0.29f
        val rowC = h - rowA - rowB
        val tempText = temp?.let { "$it°C" } ?: "--°"
        TextFit.singleLine(tempPaint, "-00°C", w * 0.6f, rowA, rowA)
        val tpf = tempPaint.fontMetrics
        val tW = tempPaint.measureText(tempText)
        drawText(c, tempText, content.left, content.top + rowA / 2f - (tpf.ascent + tpf.descent) / 2f, tempPaint)
        val freeW = (w - tW - gap).coerceAtLeast(1f)
        drawWeatherIcon(c, content.left + tW + gap, freeW, rowA)

        val bTop = content.top + rowA
        TextFit.singleLine(timePaint, "00:00", w * 0.3f, rowB, rowB)
        timePaint.textAlign = Paint.Align.RIGHT
        val bf = timePaint.fontMetrics
        drawText(c, time, content.right, bTop + rowB / 2f - (bf.ascent + bf.descent) / 2f, timePaint)
        val timeW = timePaint.measureText(time)
        timePaint.textAlign = Paint.Align.LEFT
        val lw = (w - timeW - gap).coerceAtLeast(1f)
        drawCityPlate(c, content.left, bTop + rowB / 2f, lw, rowB * 0.94f, city.ifEmpty { "—" })

        val cTop = bTop + rowB
        val low = (status ?: Api.describe(code)) + (if (temp != null) " · $hi°|$lo°" else "") +
            (alt?.let { " · " + Math.round(it) + " m" } ?: "") + " · " + date
        TextFit.fitOrScroll(hiloPaint, low, w, rowC * 0.9f, rowC * 0.9f, 9f * sp, rowC * 0.9f)
        val hf = hiloPaint.fontMetrics
        condM.draw(c, low, hiloPaint, content.left, cTop + rowC / 2f - (hf.ascent + hf.descent) / 2f, w, dp, false, outlineFor(hiloPaint))
        if (condM.active) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                onRefresh?.invoke()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()
}
