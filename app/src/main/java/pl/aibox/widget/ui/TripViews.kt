package pl.aibox.widget.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import pl.aibox.widget.Pt
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** Trasa na podkładzie z kafelków OpenStreetMap; kolor linii zależy od prędkości. Zoom, przesuwanie, dotknięcie punktu. */
class TrackView(ctx: Context) : View(ctx) {
    var pts: List<Pt> = emptyList()
        set(v) {
            field = v
            cum = DoubleArray(v.size)
            val r = FloatArray(1)
            var mx = 0f
            for (i in v.indices) {
                if (i > 0) {
                    android.location.Location.distanceBetween(v[i - 1].lat, v[i - 1].lon, v[i].lat, v[i].lon, r)
                    cum[i] = cum[i - 1] + r[0]
                }
                if (v[i].spd > mx) mx = v[i].spd
            }
            speedMax = max(30f, kotlin.math.ceil(mx * 3.6f / 10f) * 10f)
            zoom = 1.0; panU = 0.0; panV = 0.0; sel = -1
            invalidate()
        }

    /** Wywoływane po dotknięciu przycisku pełnego ekranu. */
    var onFullscreen: (() -> Unit)? = null
    var full = false
        set(v) { field = v; invalidate() }

    private var cum = DoubleArray(0)
    private var speedMax = 110f
    private var zoom = 1.0
    private var panU = 0.0
    private var panV = 0.0
    private var sel = -1
    private var lastS = 1.0
    private var lastUc = 0.0
    private var lastVc = 0.0

    private companion object {
        val mem = android.util.LruCache<String, Bitmap>(48)
        val io: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newFixedThreadPool(3)
        val pending: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    }

    private val dp = resources.displayMetrics.density
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 6f * dp
        color = 0xCCFFFFFF.toInt()
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.5f * dp
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val attr = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10f * dp
        color = 0xFF333333.toInt()
        textAlign = Paint.Align.RIGHT
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13f * dp
        color = 0xFFFFFFFF.toInt()
    }
    private val btnBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6101820.toInt() }
    private val btnFg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6101820.toInt() }
    private val dst = RectF()
    private val bR = 20f * dp
    private val bPlus = RectF()
    private val bMinus = RectF()
    private val bFull = RectF()

    private fun ux(lon: Double) = (lon + 180.0) / 360.0

    private fun uy(lat: Double): Double {
        val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0
    }

    private fun tile(z: Int, x: Int, y: Int): Bitmap? {
        val key = "$z/$x/$y"
        mem.get(key)?.let { return it }
        val f = File(context.cacheDir, "tiles/$key.png")
        if (f.exists()) {
            val b = BitmapFactory.decodeFile(f.path)
            if (b != null) { mem.put(key, b); return b }
        }
        if (pending.add(key)) {
            io.execute {
                try {
                    val c = URL("https://tile.openstreetmap.org/$key.png").openConnection() as HttpURLConnection
                    c.connectTimeout = 8_000
                    c.readTimeout = 8_000
                    c.setRequestProperty("User-Agent", "AiboxWidget/1.0 (Android)")
                    try {
                        if (c.responseCode == 200) {
                            val bytes = c.inputStream.readBytes()
                            f.parentFile?.mkdirs()
                            f.writeBytes(bytes)
                        }
                    } finally {
                        c.disconnect()
                    }
                } catch (_: Exception) {
                }
                pending.remove(key)
                postInvalidate()
            }
        }
        return null
    }

    private fun layoutButtons() {
        val m = 10f * dp
        val cx = width - m - bR
        bFull.set(cx - bR, m, cx + bR, m + 2 * bR)
        bPlus.set(cx - bR, m + 2 * bR + m, cx + bR, m + 4 * bR + m)
        bMinus.set(cx - bR, m + 4 * bR + 2 * m, cx + bR, m + 6 * bR + 2 * m)
    }

    private fun drawBtn(c: Canvas, r: RectF) = c.drawCircle(r.centerX(), r.centerY(), bR, btnBg)

    override fun onDraw(c: Canvas) {
        val n = pts.size
        c.drawColor(0xFFDDE3EA.toInt())
        if (n < 2) return
        var minU = 2.0; var maxU = -1.0; var minV = 2.0; var maxV = -1.0
        for (p in pts) {
            val u = ux(p.lon)
            val v = uy(p.lat)
            minU = min(minU, u); maxU = max(maxU, u)
            minV = min(minV, v); maxV = max(maxV, v)
        }
        val pad = 16f * dp
        val S0 = min((width - 2 * pad) / max(maxU - minU, 1e-9), (height - 2 * pad) / max(maxV - minV, 1e-9))
        val S = S0 * zoom
        val uc = (minU + maxU) / 2.0 + panU
        val vc = (minV + maxV) / 2.0 + panV
        lastS = S; lastUc = uc; lastVc = vc
        fun x(u: Double) = (width / 2.0 + (u - uc) * S).toFloat()
        fun y(v: Double) = (height / 2.0 + (v - vc) * S).toFloat()

        val z = floor(ln(S / 256.0) / ln(2.0)).toInt().coerceIn(2, 19)
        val tiles = 1 shl z
        val tx0 = floor((uc - width / 2.0 / S) * tiles).toInt().coerceAtLeast(0)
        val tx1 = floor((uc + width / 2.0 / S) * tiles).toInt().coerceAtMost(tiles - 1)
        val ty0 = floor((vc - height / 2.0 / S) * tiles).toInt().coerceAtLeast(0)
        val ty1 = floor((vc + height / 2.0 / S) * tiles).toInt().coerceAtMost(tiles - 1)
        if ((tx1 - tx0 + 1) * (ty1 - ty0 + 1) <= 36) {
            for (tx in tx0..tx1) for (ty in ty0..ty1) {
                val b = tile(z, tx, ty) ?: continue
                dst.set(x(tx.toDouble() / tiles), y(ty.toDouble() / tiles), x((tx + 1.0) / tiles), y((ty + 1.0) / tiles))
                c.drawBitmap(b, null, dst, tilePaint)
            }
        }

        val step = max(1, n / 1500)
        var i = 0
        while (i < n - 1) {
            val j = min(i + step, n - 1)
            c.drawLine(x(ux(pts[i].lon)), y(uy(pts[i].lat)), x(ux(pts[j].lon)), y(uy(pts[j].lat)), halo)
            i = j
        }
        i = 0
        while (i < n - 1) {
            val j = min(i + step, n - 1)
            val frac = (pts[j].spd * 3.6f / speedMax).coerceIn(0f, 1f)
            line.color = Color.HSVToColor(floatArrayOf(120f * (1f - frac), 0.85f, 0.85f))
            c.drawLine(x(ux(pts[i].lon)), y(uy(pts[i].lat)), x(ux(pts[j].lon)), y(uy(pts[j].lat)), line)
            i = j
        }
        dot.color = 0xFF2ECC71.toInt()
        c.drawCircle(x(ux(pts.first().lon)), y(uy(pts.first().lat)), 6f * dp, dot)
        dot.color = 0xFFE74C3C.toInt()
        c.drawCircle(x(ux(pts.last().lon)), y(uy(pts.last().lat)), 6f * dp, dot)

        // wybrany punkt
        if (sel in 0 until n) {
            val p = pts[sel]
            val sx = x(ux(p.lon)); val sy = y(uy(p.lat))
            dot.color = 0xFFFFFFFF.toInt()
            c.drawCircle(sx, sy, 9f * dp, dot)
            dot.color = 0xFF1565C0.toInt()
            c.drawCircle(sx, sy, 6f * dp, dot)
            val tf = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
            val l1 = tf.format(java.util.Date(p.t)) + " · " + String.format(java.util.Locale.US, "%.0f", p.spd * 3.6f) + " km/h"
            val l2 = String.format(java.util.Locale.US, "%.0f m n.p.m. · %.1f km od startu", p.alt, cum[sel] / 1000.0)
            val w = max(txt.measureText(l1), txt.measureText(l2)) + 16f * dp
            val h = txt.textSize * 2f + 22f * dp
            val bx = 10f * dp
            val by = 10f * dp
            c.drawRoundRect(bx, by, bx + w, by + h, 8f * dp, 8f * dp, box)
            c.drawText(l1, bx + 8f * dp, by + 8f * dp + txt.textSize, txt)
            c.drawText(l2, bx + 8f * dp, by + 14f * dp + txt.textSize * 2f, txt)
        }

        // legenda prędkości
        val lw = 120f * dp
        val lh = 8f * dp
        val lx = 10f * dp
        val ly = height - 30f * dp
        val seg = 24
        for (k in 0 until seg) {
            val fr = k / (seg - 1f)
            dot.color = Color.HSVToColor(floatArrayOf(120f * (1f - fr), 0.85f, 0.85f))
            c.drawRect(lx + lw * k / seg, ly, lx + lw * (k + 1) / seg, ly + lh, dot)
        }
        val lp = Paint(txt).apply { color = 0xFF111111.toInt(); textSize = 11f * dp }
        c.drawText("0", lx, ly - 3f * dp, lp)
        lp.textAlign = Paint.Align.RIGHT
        c.drawText(speedMax.toInt().toString() + " km/h", lx + lw, ly - 3f * dp, lp)

        c.drawText("© OpenStreetMap", width - 4f * dp, height - 4f * dp, attr)

        // przyciski
        layoutButtons()
        drawBtn(c, bFull); drawBtn(c, bPlus); drawBtn(c, bMinus)
        val k = 7f * dp
        // pełny ekran: ramka lub krzyżyk
        if (full) {
            c.drawLine(bFull.centerX() - k, bFull.centerY() - k, bFull.centerX() + k, bFull.centerY() + k, btnFg)
            c.drawLine(bFull.centerX() + k, bFull.centerY() - k, bFull.centerX() - k, bFull.centerY() + k, btnFg)
        } else {
            c.drawRoundRect(bFull.centerX() - k, bFull.centerY() - k, bFull.centerX() + k, bFull.centerY() + k, 2f * dp, 2f * dp, btnFg)
        }
        c.drawLine(bPlus.centerX() - k, bPlus.centerY(), bPlus.centerX() + k, bPlus.centerY(), btnFg)
        c.drawLine(bPlus.centerX(), bPlus.centerY() - k, bPlus.centerX(), bPlus.centerY() + k, btnFg)
        c.drawLine(bMinus.centerX() - k, bMinus.centerY(), bMinus.centerX() + k, bMinus.centerY(), btnFg)
    }

    private fun zoomBy(f: Double) {
        zoom = (zoom * f).coerceIn(1.0, 8192.0)
        invalidate()
    }

    private fun pick(px: Float, py: Float) {
        var best = -1
        var bd = Float.MAX_VALUE
        for (i in pts.indices) {
            val sx = (width / 2.0 + (ux(pts[i].lon) - lastUc) * lastS).toFloat()
            val sy = (height / 2.0 + (uy(pts[i].lat) - lastVc) * lastS).toFloat()
            val d = (sx - px) * (sx - px) + (sy - py) * (sy - py)
            if (d < bd) { bd = d; best = i }
        }
        sel = if (best >= 0 && bd < (40f * dp) * (40f * dp)) best else -1
        invalidate()
    }

    private val scaleDet = android.view.ScaleGestureDetector(ctx, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
            zoomBy(d.scaleFactor.toDouble())
            return true
        }
    })
    private val tapDet = android.view.GestureDetector(ctx, object : android.view.GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: android.view.MotionEvent) = true
        override fun onSingleTapUp(e: android.view.MotionEvent): Boolean {
            when {
                bFull.contains(e.x, e.y) -> onFullscreen?.invoke()
                bPlus.contains(e.x, e.y) -> zoomBy(2.0)
                bMinus.contains(e.x, e.y) -> zoomBy(0.5)
                else -> pick(e.x, e.y)
            }
            return true
        }
        override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
            if (!bFull.contains(e.x, e.y) && !bPlus.contains(e.x, e.y) && !bMinus.contains(e.x, e.y)) zoomBy(2.0)
            return true
        }
        override fun onScroll(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaleDet.isInProgress) return true
            panU += dx / lastS
            panV += dy / lastS
            invalidate()
            return true
        }
    })

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        scaleDet.onTouchEvent(e)
        tapDet.onTouchEvent(e)
        return true
    }
}

/** Wykres prędkości w czasie. */
class SpeedChartView(ctx: Context) : View(ctx) {
    var pts: List<Pt> = emptyList()
        set(v) { field = v; invalidate() }

    private val dp = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3300E5FF }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * dp
        color = 0xFF00E5FF.toInt()
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        textSize = 12f * dp
    }
    private val path = Path()
    private val area = Path()

    override fun onDraw(c: Canvas) {
        val n = pts.size
        if (n < 2) return
        var mx = 1f
        for (p in pts) mx = max(mx, p.spd * 3.6f)
        val pad = 8f * dp
        val m = min(n, 400)
        val w = width - 2 * pad
        val h = height - 2 * pad
        path.reset()
        area.reset()
        for (k in 0 until m) {
            val idx = k * (n - 1) / (m - 1)
            val px = pad + w * k / (m - 1)
            val py = pad + h - h * (pts[idx].spd * 3.6f / mx)
            if (k == 0) { path.moveTo(px, py); area.moveTo(px, pad + h); area.lineTo(px, py) }
            else { path.lineTo(px, py); area.lineTo(px, py) }
        }
        area.lineTo(pad + w, pad + h)
        area.close()
        c.drawPath(area, fill)
        c.drawPath(path, stroke)
        c.drawText("max " + mx.toInt() + " km/h", pad + 4f * dp, pad + text.textSize, text)
    }
}

/** Wykres wysokości w czasie. */
class AltChartView(ctx: Context) : View(ctx) {
    var pts: List<Pt> = emptyList()
        set(v) { field = v; invalidate() }

    private val dp = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFB300 }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * dp
        color = 0xFFFFB300.toInt()
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        textSize = 12f * dp
    }
    private val path = Path()
    private val area = Path()

    override fun onDraw(c: Canvas) {
        val n = pts.size
        if (n < 2 || pts.none { it.alt != 0.0 }) return
        var lo = Double.MAX_VALUE
        var hi = -Double.MAX_VALUE
        for (p in pts) { lo = min(lo, p.alt); hi = max(hi, p.alt) }
        val range = max(hi - lo, 10.0)
        val pad = 8f * dp
        val m = min(n, 400)
        val w = width - 2 * pad
        val h = height - 2 * pad
        path.reset()
        area.reset()
        for (k in 0 until m) {
            val idx = k * (n - 1) / (m - 1)
            val px = pad + w * k / (m - 1)
            val py = (pad + h - h * ((pts[idx].alt - lo) / range)).toFloat()
            if (k == 0) { path.moveTo(px, py); area.moveTo(px, pad + h); area.lineTo(px, py) }
            else { path.lineTo(px, py); area.lineTo(px, py) }
        }
        area.lineTo(pad + w, pad + h)
        area.close()
        c.drawPath(area, fill)
        c.drawPath(path, stroke)
        c.drawText(lo.toInt().toString() + "–" + hi.toInt() + " m n.p.m.", pad + 4f * dp, pad + text.textSize, text)
    }
}

/** Miniatura trasy do listy: linia w kolorach prędkości na ciemnym tle. */
class MiniRouteView(ctx: Context) : View(ctx) {
    var pts: List<Pt> = emptyList()
        set(v) { field = v; invalidate() }

    private val dp = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.5f * dp
    }

    override fun onDraw(c: Canvas) {
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 8f * dp, 8f * dp, bg)
        val n = pts.size
        if (n < 2) return
        var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
        val xs = DoubleArray(n)
        val ys = DoubleArray(n)
        for (i in 0 until n) {
            xs[i] = (pts[i].lon + 180.0) / 360.0
            val r = Math.toRadians(pts[i].lat.coerceIn(-85.0, 85.0))
            ys[i] = (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0
            minX = min(minX, xs[i]); maxX = max(maxX, xs[i]); minY = min(minY, ys[i]); maxY = max(maxY, ys[i])
        }
        val pad = 6f * dp
        val sc = min((width - 2 * pad) / max(maxX - minX, 1e-9), (height - 2 * pad) / max(maxY - minY, 1e-9))
        val ox = (width - (maxX - minX) * sc) / 2.0
        val oy = (height - (maxY - minY) * sc) / 2.0
        var mx = 1f
        for (p in pts) mx = max(mx, p.spd)
        for (i in 0 until n - 1) {
            val frac = (pts[i + 1].spd / mx).coerceIn(0f, 1f)
            line.color = Color.HSVToColor(floatArrayOf(120f * (1f - frac), 0.85f, 0.9f))
            c.drawLine(
                (ox + (xs[i] - minX) * sc).toFloat(), (oy + (ys[i] - minY) * sc).toFloat(),
                (ox + (xs[i + 1] - minX) * sc).toFloat(), (oy + (ys[i + 1] - minY) * sc).toFloat(), line
            )
        }
    }
}
