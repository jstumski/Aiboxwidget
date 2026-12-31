package pl.aibox.widget.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import pl.aibox.widget.TripDb
import pl.aibox.widget.TripState
import pl.aibox.widget.fmtDur
import pl.aibox.widget.fmtKm
import java.util.Locale

/** Bieżący przejazd (dystans, czas jazdy, średnia, maksimum); dotknięcie otwiera listę tras. */
class TripCard(context: Context) : NeonCard(context, "Trasa", Palette.CYAN, false) {

    var onOpen: (() -> Unit)? = null

    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val status = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.RIGHT
        letterSpacing = 0.08f
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            maybeLoadProfile()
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

    /** Ikony rysowane kodem: 0 = zegar, 1 = prędkościomierz, 2 = strzałka w górę (max). */
    private fun drawIcon(c: Canvas, type: Int, cx: Float, cy: Float, s: Float) {
        stroke.strokeWidth = maxOf(1.5f * dp, s * 0.11f)
        when (type) {
            0 -> {
                c.drawCircle(cx, cy, 0.42f * s, stroke)
                c.drawLine(cx, cy, cx, cy - 0.27f * s, stroke)
                c.drawLine(cx, cy, cx + 0.2f * s, cy + 0.1f * s, stroke)
            }
            1 -> {
                oval.set(cx - 0.46f * s, cy - 0.46f * s, cx + 0.46f * s, cy + 0.46f * s)
                c.drawArc(oval, 150f, 240f, false, stroke)
                c.drawLine(cx, cy + 0.08f * s, cx + 0.26f * s, cy - 0.2f * s, stroke)
            }
            4 -> {
                oval.set(cx - 0.4f * s, cy - 0.32f * s, cx + 0.4f * s, cy + 0.42f * s)
                c.drawRoundRect(oval, 0.1f * s, 0.1f * s, stroke)
                c.drawLine(cx - 0.4f * s, cy - 0.06f * s, cx + 0.4f * s, cy - 0.06f * s, stroke)
                c.drawLine(cx - 0.18f * s, cy - 0.46f * s, cx - 0.18f * s, cy - 0.2f * s, stroke)
                c.drawLine(cx + 0.18f * s, cy - 0.46f * s, cx + 0.18f * s, cy - 0.2f * s, stroke)
            }
            3 -> {
                c.drawLine(cx - 0.3f * s, cy + 0.3f * s, cx + 0.3f * s, cy - 0.3f * s, stroke)
                c.drawCircle(cx - 0.32f * s, cy + 0.32f * s, 0.1f * s, stroke)
                c.drawCircle(cx + 0.32f * s, cy - 0.32f * s, 0.1f * s, stroke)
            }
            else -> {
                c.drawLine(cx, cy + 0.4f * s, cx, cy - 0.4f * s, stroke)
                c.drawLine(cx, cy - 0.4f * s, cx - 0.27f * s, cy - 0.12f * s, stroke)
                c.drawLine(cx, cy - 0.4f * s, cx + 0.27f * s, cy - 0.12f * s, stroke)
            }
        }
    }

    private val altPrefs by lazy { context.getSharedPreferences("cache", Context.MODE_PRIVATE) }
    private var dayLoadT = 0L
    @Volatile private var dayLoading = false

    private fun loadDay() {
        val now = System.currentTimeMillis()
        if (dayLoading || now - dayLoadT < 20_000L) return
        dayLoading = true
        dayLoadT = now
        Thread {
            try {
                val cal = java.util.Calendar.getInstance()
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
                cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
                TripState.dayBase = TripDb(context).dayTotal(cal.timeInMillis, TripState.curId)
            } catch (_: Throwable) {
            } finally { dayLoading = false }
        }.start()
    }

    /** Dystans do pokazania: co 3 s na zmianę dystans trasy i suma dnia (gdy jest większa). */
    private fun distShown(trip: Double, active: Boolean): Pair<Double, Boolean> {
        if (!altPrefs.getBoolean("trip_alt", true)) return trip to false
        loadDay()
        val total = if (active) TripState.dayBase + trip else TripState.dayBase
        if (total < trip + 100.0) return trip to false
        return if ((SystemClock.uptimeMillis() / 3000L) % 2L == 1L) total to true else trip to false
    }

    private val tileRect = RectF()

    private fun avgKmh(dist: Double, ms: Long) = if (ms > 0) dist / (ms / 1000.0) * 3.6 else 0.0

    private fun drawStatus(c: Canvas, active: Boolean, right: Float, top: Float, maxW: Float, size: Float) {
        val muted = Palette.alpha(Themes.current.text, 0xB0)
        val label = if (active) "NAGRYWA" else "OSTATNIA"
        status.color = muted
        TextFit.singleLine(status, label, maxW, size, size)
        val sf = status.fontMetrics
        val lw = status.measureText(label)
        val sy = top - sf.ascent
        drawText(c, label, right, sy, status)
        val dr = status.textSize * 0.28f
        val pulse = active && (SystemClock.uptimeMillis() / 600L) % 2L == 0L
        dotPaint.color = if (active) (if (pulse) 0xFFFF3B30.toInt() else 0x66FF3B30) else muted
        c.drawCircle(right - lw - dr * 2.2f, sy + (sf.ascent + sf.descent) / 2f, dr, dotPaint)
    }

    private fun tile(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        dotPaint.color = Palette.alpha(Themes.current.text, 0x16)
        tileRect.set(l, t, r, b)
        c.drawRoundRect(tileRect, 8f * dp, 8f * dp, dotPaint)
    }

    /** Wariant A: kafelki. */
    private fun drawTiles(c: Canvas, th: Theme, active: Boolean, dist: Double, ms: Long, mx: Float) {
        val w = content.width()
        val h = content.height()
        val g = 5f * dp
        val topH = h * 0.5f - g / 2f
        val botH = h - topH - g
        val muted = Palette.alpha(th.text, 0xB0)
        tile(c, content.left, content.top, content.right, content.top + topH)
        val pad = 8f * dp
        big.color = th.time
        big.typeface = if (th.bold) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-light", Typeface.NORMAL)
        val num = String.format(Locale("pl", "PL"), "%.1f", dist / 1000.0)
        TextFit.singleLine(big, num, w * 0.45f, topH * 0.9f, topH * 0.9f)
        val bf = big.fontMetrics
        val by = content.top + topH / 2f - (bf.ascent + bf.descent) / 2f
        drawText(c, num, content.left + pad, by, big)
        unit.color = muted
        unit.textSize = big.textSize * 0.42f
        drawText(c, " km", content.left + pad + big.measureText(num), by, unit)
        drawStatus(c, active, content.right - pad, content.top + topH / 2f - h * 0.07f, w * 0.36f, h * 0.14f)

        val half = (w - g) / 2f
        val y0 = content.top + topH + g
        val items = listOf(
            0 to fmtDur(ms),
            1 to String.format(Locale.US, "%.0f / %.0f km/h", avgKmh(dist, ms), mx * 3.6f)
        )
        for ((i, it) in items.withIndex()) {
            val l = content.left + i * (half + g)
            tile(c, l, y0, l + half, y0 + botH)
            small.color = Palette.alpha(th.text, 0xE6)
            stroke.color = th.accent
            val ts0 = botH * 0.5f
            val maxTextW = half - 2f * pad - ts0 - 4f * dp
            TextFit.singleLine(small, it.second, maxTextW, botH * 0.6f, botH * 0.6f)
            val ts = small.textSize.coerceAtMost(ts0)
            val f = small.fontMetrics
            val cy = y0 + botH / 2f
            drawIcon(c, it.first, l + pad + ts / 2f, cy, ts)
            drawText(c, it.second, l + pad + ts + 4f * dp, cy - (f.ascent + f.descent) / 2f, small)
        }
    }

    /** Wariant B: prędkość chwilowa na pierwszym planie. */
    private fun drawSpeed(c: Canvas, th: Theme, active: Boolean, dist: Double, ms: Long, mx: Float) {
        val w = content.width()
        val h = content.height()
        val muted = Palette.alpha(th.text, 0xB0)
        big.color = th.time
        big.typeface = if (th.bold) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-light", Typeface.NORMAL)
        val v = String.format(Locale.US, "%.0f", if (active) TripState.speed * 3.6f else 0f)
        val colW = w * 0.40f
        TextFit.singleLine(big, "000", colW, h * 0.68f, h * 0.68f)
        val bf = big.fontMetrics
        val bw = big.measureText(v)
        drawText(c, v, content.left + (colW - bw) / 2f, content.top + h * 0.38f - (bf.ascent + bf.descent) / 2f, big)
        unit.color = muted
        unit.textSize = h * 0.14f
        val u = "km/h"
        val uf = unit.fontMetrics
        drawText(c, u, content.left + (colW - unit.measureText(u)) / 2f, content.bottom - uf.descent - h * 0.04f, unit)

        val lines = listOf(
            0 to (String.format(Locale("pl", "PL"), "%.1f km", dist / 1000.0)),
            1 to fmtDur(ms),
            2 to String.format(Locale.US, "śr %.0f · max %.0f km/h", avgKmh(dist, ms), mx * 3.6f)
        )
        val x0 = content.left + colW + 6f * dp
        val rw = content.right - x0
        val lh = h * 0.22f
        small.color = Palette.alpha(th.text, 0xE6)
        stroke.color = th.accent
        val rowH = h * 0.27f
        val y = content.top + h * 0.02f
        for ((i, it) in lines.withIndex()) {
            val cy = y + rowH * (i + 0.5f) + (if (i == 0) 0f else 0f)
            val ts0 = rowH * 0.8f
            TextFit.singleLine(small, it.second, rw - ts0 - 4f * dp, lh, lh)
            val f = small.fontMetrics
            drawIcon(c, if (it.first == 0) 3 else if (it.first == 1) 0 else 1, x0 + ts0 / 2f, cy, ts0 * 0.9f)
            drawText(c, it.second, x0 + ts0 + 4f * dp, cy - (f.ascent + f.descent) / 2f, small)
        }
        drawStatus(c, active, content.right, content.bottom - h * 0.19f, rw, h * 0.15f)
    }

    private val line = Path()
    private val fill = Path()
    private val chartPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun drawChart(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int) {
        if (b - t < 8f * dp) return
        val hs = TripState.history()
        chartPaint.color = Palette.alpha(color, 0x40)
        chartPaint.strokeWidth = 1f * dp
        c.drawLine(l, b, r, b, chartPaint)
        if (hs.size < 2) return
        val mx = maxOf(hs.max(), 5f)
        val stepX = (r - l) / (hs.size - 1)
        line.reset(); fill.reset()
        for (i in hs.indices) {
            val x = l + i * stepX
            val y = b - (hs[i] / mx).coerceIn(0f, 1f) * (b - t - 2f * dp)
            if (i == 0) { line.moveTo(x, y); fill.moveTo(x, b); fill.lineTo(x, y) } else { line.lineTo(x, y); fill.lineTo(x, y) }
        }
        fill.lineTo(r, b); fill.close()
        fillPaint.color = Palette.alpha(color, 0x30)
        c.drawPath(fill, fillPaint)
        chartPaint.color = color
        chartPaint.strokeWidth = 2f * dp
        c.drawPath(line, chartPaint)
    }

    override fun drawContent(c: Canvas) {
        val th = Themes.current
        val active = TripState.active
        val dist = if (active) TripState.dist else TripState.lastDist
        val ms = if (active) TripState.movingMs else TripState.lastMs
        val mx = if (active) TripState.maxs else TripState.lastMax
        val w = content.width()
        val h = content.height()
        val muted = Palette.alpha(th.text, 0xB0)

        if (!active && dist <= 0.0) {
            small.color = Palette.alpha(th.text, 0xD0)
            val t = "Czeka na ruch"
            val r = h * 0.07f
            TextFit.singleLine(small, t, w - r * 4f, h * 0.4f, h * 0.4f)
            val f = small.fontMetrics
            dotPaint.color = muted
            c.drawCircle(content.left + r, content.centerY(), r, dotPaint)
            drawText(c, t, content.left + r * 3f, content.centerY() - (f.ascent + f.descent) / 2f, small)
            return
        }

        val variant = context.getSharedPreferences("cache", Context.MODE_PRIVATE).getInt("trip_variant", 2)
        if (variant == 0) { drawTiles(c, th, active, dist, ms, mx); return }
        if (variant == 1) { drawSpeed(c, th, active, dist, ms, mx); return }
        if (variant == 4) { drawPlates(c, th, active, dist, ms, mx); return }

        // kompakt (karta ok. 19% wysokości): u góry dystans, prędkość i szczegóły, pod spodem słupki 30 min
        val topH = h * 0.44f
        big.color = th.time
        big.typeface = if (th.bold) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-light", Typeface.NORMAL)
        val (shown, isDay) = distShown(dist, active)
        val num = String.format(Locale("pl", "PL"), "%.1f", shown / 1000.0)
        val xo = 5f * dp
        if (isDay) {
            tileRect.set(content.left, content.top + topH * 0.04f, content.left + w * 0.37f, content.top + topH * 0.96f)
            dotPaint.color = 0xFF3A2563.toInt()
            c.drawRoundRect(tileRect, 8f * dp, 8f * dp, dotPaint)
            chartPaint.color = 0xFFA97BFF.toInt()
            chartPaint.strokeWidth = 1.2f * dp
            c.drawRoundRect(tileRect, 8f * dp, 8f * dp, chartPaint)
        }
        TextFit.singleLine(big, num, w * 0.26f - xo, topH * 0.9f, topH * 0.9f)
        val bf = big.fontMetrics
        val by = content.top + topH / 2f - (bf.ascent + bf.descent) / 2f
        drawText(c, num, content.left + xo, by, big)
        unit.color = if (isDay) 0xFFC9ADFF.toInt() else muted
        unit.textSize = big.textSize * 0.45f
        drawText(c, if (isDay) " dziś" else " km", content.left + xo + big.measureText(num), by, unit)

        val avg = if (ms > 0) dist / (ms / 1000.0) * 3.6 else 0.0
        val px0 = content.left + w * 0.38f
        val px1 = content.right - 10f * dp
        val gp = 5f * dp
        val pw = (px1 - px0 - 2f * gp) / 3f
        val py0 = content.top + topH * 0.06f
        val py1 = content.top + topH * 0.94f
        val labels = listOf(fmtDur(ms), String.format(Locale.US, "%.0f", avg), String.format(Locale.US, "%.0f", mx * 3.6f))
        val cols = intArrayOf(0xFF4F8FE0.toInt(), 0xFFFFC93C.toInt(), 0xFFFF9A3C.toInt())
        for (i in 0 until 3) {
            val l = px0 + i * (pw + gp)
            tileRect.set(l, py0, l + pw, py1)
            dotPaint.color = Palette.alpha(cols[i], 0x30)
            c.drawRoundRect(tileRect, 8f * dp, 8f * dp, dotPaint)
            chartPaint.color = Palette.alpha(cols[i], 0xB0)
            chartPaint.strokeWidth = 1.2f * dp
            c.drawRoundRect(tileRect, 8f * dp, 8f * dp, chartPaint)
            small.color = th.time
            val tH = (py1 - py0) * 0.6f
            val isz = (py1 - py0) * 0.5f
            val tw0 = pw - isz - 12f * dp
            TextFit.singleLine(small, labels[i], tw0, tH, tH)
            val sf = small.fontMetrics
            val cy0 = (py0 + py1) / 2f
            stroke.color = cols[i]
            drawIcon(c, i, l + 5f * dp + isz / 2f, cy0, isz)
            small.textAlign = Paint.Align.CENTER
            drawText(c, labels[i], l + 7f * dp + isz + tw0 / 2f, cy0 - (sf.ascent + sf.descent) / 2f, small)
            small.textAlign = Paint.Align.LEFT
        }
        val pulse = active && (SystemClock.uptimeMillis() / 600L) % 2L == 0L
        dotPaint.color = if (active) (if (pulse) 0xFFFF3B30.toInt() else 0x66FF3B30) else muted
        c.drawCircle(content.right - 3f * dp, content.top + 4f * dp, 3f * dp, dotPaint)

        if (variant == 3) drawProfile(c, content.left, content.top + topH + 3f * dp, content.right, content.bottom, th, active)
        else drawBars(c, content.left, content.top + topH + 3f * dp, content.right, content.bottom, th)
    }

    /** Wariant E: cztery duże plakietki 2x2 (dystans, czas, średnia, max), bez wykresu. */
    private fun drawPlates(c: Canvas, th: Theme, active: Boolean, dist: Double, ms: Long, mx: Float) {
        val w = content.width()
        val h = content.height()
        val g = 4f * dp
        val tw = (w - g) / 2f
        val th2 = (h - g) / 2f
        val avg = if (ms > 0) dist / (ms / 1000.0) * 3.6 else 0.0
        val (shown, isDay) = distShown(dist, active)
        val vals = listOf(
            String.format(Locale("pl", "PL"), "%.1f", shown / 1000.0), fmtDur(ms),
            String.format(Locale.US, "%.0f", avg), String.format(Locale.US, "%.0f", mx * 3.6f)
        )
        val units = listOf(if (isDay) "dziś" else "km", "h", "km/h", "km/h")
        val cols = intArrayOf(0xFF3DDC84.toInt(), 0xFF5EA8FF.toInt(), 0xFFFFC93C.toInt(), 0xFFFF7A3C.toInt())
        val icons = intArrayOf(if (isDay) 4 else 3, 0, 1, 2)
        val pad = 6f * dp
        val isz = th2 * 0.46f
        unit.textSize = th2 * 0.27f
        val uw = units.maxOf { unit.measureText(it) }
        val numX = 3f * dp + pad + isz + pad
        val avail = tw - numX - uw - pad * 2f
        big.typeface = if (th.bold) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var sz = th2 * 0.74f
        for (v in vals) { sz = minOf(sz, TextFit.singleLine(big, v, avail, th2 * 0.74f, th2 * 0.74f)) }
        big.textSize = sz
        val bf = big.fontMetrics
        val uf = unit.fontMetrics
        for (i in 0 until 4) {
            val l = content.left + (i % 2) * (tw + g)
            val t = content.top + (i / 2) * (th2 + g)
            tileRect.set(l, t, l + tw, t + th2)
            val dayTile = i == 0 && isDay
            dotPaint.color = if (dayTile) 0xFF3A2563.toInt() else Palette.alpha(th.text, 0x1C)
            c.drawRoundRect(tileRect, 8f * dp, 8f * dp, dotPaint)
            if (dayTile) {
                chartPaint.color = 0xFFA97BFF.toInt()
                chartPaint.strokeWidth = 1.2f * dp
                c.drawRoundRect(tileRect, 8f * dp, 8f * dp, chartPaint)
            }
            tileRect.set(l, t + th2 * 0.16f, l + 3f * dp, t + th2 * 0.84f)
            dotPaint.color = if (dayTile) 0xFFA97BFF.toInt() else cols[i]
            c.drawRoundRect(tileRect, 1.5f * dp, 1.5f * dp, dotPaint)
            val cy = t + th2 / 2f
            stroke.color = if (dayTile) 0xFFC9ADFF.toInt() else cols[i]
            drawIcon(c, icons[i], l + 3f * dp + pad + isz / 2f, cy, isz)
            big.color = th.time
            big.textAlign = Paint.Align.LEFT
            drawText(c, vals[i], l + numX, cy - (bf.ascent + bf.descent) / 2f, big)
            unit.color = if (dayTile) 0xFFC9ADFF.toInt() else cols[i]
            unit.textAlign = Paint.Align.RIGHT
            drawText(c, units[i], l + tw - pad, cy - (uf.ascent + uf.descent) / 2f, unit)
            unit.textAlign = Paint.Align.LEFT
        }
        val pulse = active && (SystemClock.uptimeMillis() / 600L) % 2L == 0L
        dotPaint.color = if (active) (if (pulse) 0xFFFF3B30.toInt() else 0x66FF3B30) else Palette.alpha(th.text, 0xB0)
        c.drawCircle(content.right - 3f * dp, content.top - 1f * dp, 2.5f * dp, dotPaint)
    }

    private fun speedColor(kmh: Float): Int = when {
        kmh < 40f -> 0xFF3DDC84.toInt()
        kmh < 70f -> 0xFFB6DC3A.toInt()
        kmh < 100f -> 0xFFFFC93C.toInt()
        kmh < 130f -> 0xFFFF9A3C.toInt()
        else -> 0xFFFF5B5B.toInt()
    }

    private class Profile(val v: FloatArray, val avg: Float, val max: Float, val maxIdx: Int, val stops: List<Float>)

    @Volatile private var profile: Profile? = null
    @Volatile private var profLoading = false
    private var profAt = 0L
    private val profIo = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val tripDb by lazy { TripDb(context) }

    private fun maybeLoadProfile() {
        val variant = context.getSharedPreferences("cache", Context.MODE_PRIVATE).getInt("trip_variant", 2)
        if (variant != 3 || profLoading) return
        val now = SystemClock.uptimeMillis()
        val every = if (TripState.active) 20_000L else 120_000L
        if (profAt != 0L && now - profAt < every) return
        profAt = now
        profLoading = true
        profIo.execute {
            try { profile = buildProfile() } catch (_: Throwable) {} finally { profLoading = false }
            postInvalidate()
        }
    }

    private fun buildProfile(): Profile? {
        val t = tripDb.trips().firstOrNull() ?: return null
        val pts = tripDb.points(t.id)
        if (pts.size < 3) return null
        val cum = DoubleArray(pts.size)
        val r = FloatArray(1)
        for (i in 1 until pts.size) {
            android.location.Location.distanceBetween(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon, r)
            cum[i] = cum[i - 1] + (if (r[0] < 300f) r[0] else 0f)
        }
        val total = cum.last()
        if (total < 100.0) return null
        val n = 100
        val sum = FloatArray(n)
        val cnt = IntArray(n)
        val stops = ArrayList<Float>()
        for (i in pts.indices) {
            val b = ((cum[i] / total) * n).toInt().coerceIn(0, n - 1)
            if (pts[i].spd > 0.6f) { sum[b] += pts[i].spd * 3.6f; cnt[b]++ }
            if (i > 0 && pts[i].t - pts[i - 1].t > 90_000L) stops += (cum[i] / total).toFloat()
        }
        val v = FloatArray(n)
        var last = 0f
        var mx = 0f
        var mi = 0
        for (i in 0 until n) {
            if (cnt[i] > 0) last = sum[i] / cnt[i]
            v[i] = last
            if (v[i] > mx) { mx = v[i]; mi = i }
        }
        val avg = if (t.moving > 0) (t.dist / (t.moving / 1000.0) * 3.6).toFloat() else 0f
        return Profile(v, avg, mx, mi, stops)
    }

    private val profFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val profLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val profPath = Path()
    private val profArea = Path()

    /** Profil prędkości całej trasy od startu: oś pozioma = przejechany dystans. */
    private fun drawProfile(c: Canvas, l: Float, t: Float, r: Float, b: Float, th: Theme, active: Boolean) {
        if (b - t < 10f * dp) return
        chartPaint.color = Palette.alpha(th.text, 0x30)
        chartPaint.strokeWidth = 1f * dp
        c.drawLine(l, b - 0.5f * dp, r, b - 0.5f * dp, chartPaint)
        val p = profile ?: return
        val n = p.v.size
        val top = t + 4f * dp
        val ch = b - top - 2f * dp
        val scale = maxOf(p.max * 1.1f, 60f)
        val sw = (r - l) / n
        profArea.reset(); profPath.reset()
        profArea.moveTo(l, b)
        for (i in 0 until n) {
            val x = l + (i + 0.5f) * sw
            val y = b - (p.v[i] / scale).coerceIn(0f, 1f) * ch
            if (i == 0) { profArea.lineTo(l, y); profPath.moveTo(l, y) }
            profArea.lineTo(x, y); profPath.lineTo(x, y)
        }
        val lastY = b - (p.v[n - 1] / scale).coerceIn(0f, 1f) * ch
        profArea.lineTo(r, lastY); profPath.lineTo(r, lastY)
        profArea.lineTo(r, b); profArea.close()
        val stopsKmh = floatArrayOf(0f, 40f, 70f, 100f, 130f)
        val cols = intArrayOf(0xFF3DDC84.toInt(), 0xFFB6DC3A.toInt(), 0xFFFFC93C.toInt(), 0xFFFF9A3C.toInt(), 0xFFFF5B5B.toInt())
        val pos = ArrayList<Float>()
        val cl = ArrayList<Int>()
        for (i in stopsKmh.indices) {
            val q = stopsKmh[i] / scale
            if (q <= 1f) { pos += q; cl += cols[i] }
        }
        if (pos.size < 2) { pos += 1f; cl += cl.last() }
        profFill.shader = LinearGradient(0f, b, 0f, top, cl.toIntArray(), pos.toFloatArray(), Shader.TileMode.CLAMP)
        profFill.alpha = 0xD0
        c.drawPath(profArea, profFill)
        profLine.color = Palette.alpha(th.text, 0xC0)
        profLine.strokeWidth = 1.6f * dp
        c.drawPath(profPath, profLine)
        // średnia
        if (p.avg > 0f) {
            val ay = b - (p.avg / scale).coerceIn(0f, 1f) * ch
            profLine.color = 0xFF4F8FE0.toInt()
            profLine.strokeWidth = 1.5f * dp
            profLine.pathEffect = DashPathEffect(floatArrayOf(6f * dp, 4f * dp), 0f)
            c.drawLine(l, ay, r, ay, profLine)
            profLine.pathEffect = null
        }
        // maksimum: flaga
        val mx = l + (p.maxIdx + 0.5f) * sw
        val my = b - (p.max / scale).coerceIn(0f, 1f) * ch
        dotPaint.color = 0xFFFF9A3C.toInt()
        c.drawCircle(mx, my, 3.5f * dp, dotPaint)
        // postoje
        dotPaint.color = Palette.alpha(th.text, 0x70)
        for (sp in p.stops) c.drawRect(l + sp * (r - l) - 1f * dp, b - 6f * dp, l + sp * (r - l) + 1f * dp, b, dotPaint)
        // bieżąca pozycja
        if (active) {
            val pulse = (SystemClock.uptimeMillis() / 500L) % 2L == 0L
            dotPaint.color = if (pulse) 0xFFFFFFFF.toInt() else 0xFFCCCCCC.toInt()
            c.drawCircle(r - 3f * dp, lastY, 4.5f * dp, dotPaint)
        }
    }

    private val altPath = Path()
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** 60 słupków po 30 s (30 min), kolor wg prędkości; w tle profil wysokości. */
    private fun drawBars(c: Canvas, l: Float, t: Float, r: Float, b: Float, th: Theme) {
        if (b - t < 8f * dp) return
        val hs = TripState.history()
        val al = TripState.historyAlt()
        chartPaint.color = Palette.alpha(th.text, 0x30)
        chartPaint.strokeWidth = 1f * dp
        c.drawLine(l, b - 0.5f * dp, r, b - 0.5f * dp, chartPaint)
        if (hs.isEmpty()) return
        // słupki rosną od lewej i od razu zajmują min. 24 miejsca (6 min), potem zagęszczają się do 30 min
        val slots = maxOf(hs.size, 24)
        val slotW = (r - l) / slots
        val x0 = l
        val top = t + 1f * dp
        val ch = b - top - 1f * dp
        // wysokość
        var mn = Double.MAX_VALUE
        var mxa = -Double.MAX_VALUE
        for (a in al) { if (a < mn) mn = a; if (a > mxa) mxa = a }
        val range = maxOf(mxa - mn, 15.0)
        if (al.size >= 2) {
            altPath.reset()
            for (i in al.indices) {
                val x = x0 + (i + 0.5f) * slotW
                val y = b - (0.12f + 0.55f * ((al[i] - mn) / range).toFloat()) * ch
                if (i == 0) { altPath.moveTo(x, b); altPath.lineTo(x, y) } else altPath.lineTo(x, y)
            }
            altPath.lineTo(x0 + (al.size - 0.5f) * slotW, b)
            altPath.close()
            fillPaint.color = Palette.alpha(th.text, 0x26)
            c.drawPath(altPath, fillPaint)
        }
        // słupki
        val scale = maxOf(hs.max() * 3.6f, 60f)
        val bw = slotW * 0.78f
        for (i in hs.indices) {
            val kmh = hs[i] * 3.6f
            val bh = ((kmh / scale).coerceIn(0f, 1f) * ch).coerceAtLeast(1.5f * dp)
            barPaint.color = Palette.alpha(speedColor(kmh), 0xE6)
            val x = x0 + i * slotW + (slotW - bw) / 2f
            c.drawRect(x, b - bh, x + bw, b, barPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                onOpen?.invoke()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()
}
