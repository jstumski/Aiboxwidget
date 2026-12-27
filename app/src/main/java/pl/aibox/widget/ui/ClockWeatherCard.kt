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
        val th = ph * 0.74f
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
        val gap = 8f * dp
        val rowA = h * 0.50f
        val rowB = h * 0.30f
        val rowC = h - rowA - rowB

        // A: godzina (lewa) + ikona z temperaturą i wysokością (prawa)
        val now = Calendar.getInstance()
        val time = String.format(Locale.US, "%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
        TextFit.singleLine(timePaint, "00:00", w * 0.6f, rowA, rowA)
        val tf = timePaint.fontMetrics
        val timeW = timePaint.measureText("00:00")
        drawText(c, time, content.left, content.top + rowA / 2f - (tf.ascent + tf.descent) / 2f, timePaint)
        val freeW = (w - timeW - gap).coerceAtLeast(1f)
        drawIconWithTemp(c, content.left + timeW + gap, freeW, rowA)

        // B: miejscowość na białej tablicy, całą szerokość do dyspozycji
        val bTop = content.top + rowA
        var hiloW = 0f
        if (temp != null) {
            hiloBig.textSize = rowB * 0.52f
            val f = hiloBig.fontMetrics
            val by = bTop + rowB / 2f - (f.ascent + f.descent) / 2f
            hiloBig.textAlign = Paint.Align.RIGHT
            val minS = "↓$lo°"
            val maxS = "↑$hi°"
            hiloBig.color = 0xFF9AD0FF.toInt()
            drawText(c, minS, content.right, by, hiloBig)
            val minW = hiloBig.measureText(minS)
            hiloBig.color = 0xFFFFC27A.toInt()
            drawText(c, maxS, content.right - minW - 8f * dp, by, hiloBig)
            hiloW = minW + 8f * dp + hiloBig.measureText(maxS)
        }
        drawCityPlate(c, content.left, bTop + rowB / 2f, (w - hiloW - (if (hiloW > 0f) gap else 0f)).coerceAtLeast(1f), rowB * 0.94f, city.ifEmpty { "—" })

        // C: opis + min|max (lewa), dzień i data (prawa)
        val cTop = bTop + rowB
        val dayTxt = dayFmt.format(now.time).trimEnd('.')
        val date = "$dayTxt ${dateFmt.format(now.time)}"
        TextFit.singleLine(datePaint, date, w * 0.4f, rowC * 0.9f, rowC * 0.9f)
        val df = datePaint.fontMetrics
        drawText(c, date, content.right, cTop + rowC / 2f - (df.ascent + df.descent) / 2f, datePaint)
        val dateW = datePaint.measureText(date)
        val cond = status ?: Api.describe(code)
        val lw = (w - dateW - gap).coerceAtLeast(1f)
        TextFit.fitOrScroll(hiloPaint, cond, lw, rowC * 0.9f, rowC * 0.9f, 9f * sp, rowC * 0.9f)
        val hf = hiloPaint.fontMetrics
        condM.draw(c, cond, hiloPaint, content.left, cTop + rowC / 2f - (hf.ascent + hf.descent) / 2f, lw, dp, false, outlineFor(hiloPaint))
        if (condM.active) postInvalidateOnAnimation()
    }

    private val hiloBig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        textAlign = Paint.Align.CENTER
        color = 0xB3FFFFFF.toInt()
    }
    private val tempOnIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = 0xFF14202E.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val pillRect = android.graphics.RectF()

    /** Ikona pogody z temperaturą w środku i wysokością n.p.m. w plakietce pod spodem. */
    private fun drawIconWithTemp(c: Canvas, freeLeft: Float, freeW: Float, rowA: Float) {
        val a = alt
        val ph = if (a != null) maxOf(rowA * 0.17f, 13f * dp) else 0f
        val size = minOf(rowA - ph * 0.55f, freeW * 0.95f).coerceAtLeast(1f)
        val cx = freeLeft + size / 2f + (freeW - size) * 0.35f
        val cy = content.top + size / 2f
        WeatherIcons.draw(c, code, day, cx, cy, size)

        val t = temp?.let { "$it°" } ?: "--°"
        tempOnIcon.textSize = size * 0.34f
        while (tempOnIcon.measureText(t) > size * 0.66f && tempOnIcon.textSize > 8f * dp) tempOnIcon.textSize -= dp
        haloPaint.textSize = tempOnIcon.textSize
        haloPaint.typeface = tempOnIcon.typeface
        haloPaint.strokeWidth = tempOnIcon.textSize * 0.16f
        val tf2 = tempOnIcon.fontMetrics
        val ty = cy + size * 0.1f - (tf2.ascent + tf2.descent) / 2f
        c.drawText(t, cx, ty, haloPaint)
        c.drawText(t, cx, ty, tempOnIcon)

        if (a != null) {
            val txt = "▲ " + Math.round(a) + " m"
            pillText.textSize = ph * 0.62f
            val tw = pillText.measureText(txt)
            val pw = tw + ph * 0.8f
            val py = content.top + rowA - ph
            pillRect.set(cx - pw / 2f, py, cx + pw / 2f, py + ph)
            pillPaint.color = 0xCC101820.toInt()
            c.drawRoundRect(pillRect, ph / 2f, ph / 2f, pillPaint)
            val pf = pillText.fontMetrics
            c.drawText(txt, cx - tw / 2f, py + ph / 2f - (pf.ascent + pf.descent) / 2f, pillText)
        }
    }

    private fun nowParts(): Triple<String, String, Calendar> {
        val now = Calendar.getInstance()
        val time = String.format(Locale.US, "%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
        val date = dayFmt.format(now.time).trimEnd('.') + " " + dateFmt.format(now.time)
        return Triple(time, date, now)
    }

    /** Wariant B: zegar dominuje, jedna linia z pogodą pod spodem. */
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
