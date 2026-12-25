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

/** Trasa na podkładzie z kafelków OpenStreetMap; kolor linii zależy od prędkości (zielony → czerwony). */
class TrackView(ctx: Context) : View(ctx) {
    var pts: List<Pt> = emptyList()
        set(v) { field = v; invalidate() }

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
    private val dst = RectF()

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

    override fun onDraw(c: Canvas) {
        val n = pts.size
        if (n < 2) return
        var minU = 2.0; var maxU = -1.0; var minV = 2.0; var maxV = -1.0
        for (p in pts) {
            val u = ux(p.lon)
            val v = uy(p.lat)
            minU = min(minU, u); maxU = max(maxU, u)
            minV = min(minV, v); maxV = max(maxV, v)
        }
        val pad = 16f * dp
        val S = min((width - 2 * pad) / max(maxU - minU, 1e-9), (height - 2 * pad) / max(maxV - minV, 1e-9))
        val uc = (minU + maxU) / 2.0
        val vc = (minV + maxV) / 2.0
        fun x(u: Double) = (width / 2.0 + (u - uc) * S).toFloat()
        fun y(v: Double) = (height / 2.0 + (v - vc) * S).toFloat()

        c.drawColor(0xFFDDE3EA.toInt())
        val z = floor(ln(S / 256.0) / ln(2.0)).toInt().coerceIn(2, 17)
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
            val x1 = x(ux(pts[i].lon)); val y1 = y(uy(pts[i].lat))
            val x2 = x(ux(pts[j].lon)); val y2 = y(uy(pts[j].lat))
            c.drawLine(x1, y1, x2, y2, halo)
            i = j
        }
        i = 0
        while (i < n - 1) {
            val j = min(i + step, n - 1)
            val frac = (pts[j].spd * 3.6f / 110f).coerceIn(0f, 1f)
            line.color = Color.HSVToColor(floatArrayOf(120f * (1f - frac), 0.85f, 0.85f))
            c.drawLine(
                x(ux(pts[i].lon)), y(uy(pts[i].lat)), x(ux(pts[j].lon)), y(uy(pts[j].lat)), line
            )
            i = j
        }
        dot.color = 0xFF2ECC71.toInt()
        c.drawCircle(x(ux(pts.first().lon)), y(uy(pts.first().lat)), 6f * dp, dot)
        dot.color = 0xFFE74C3C.toInt()
        c.drawCircle(x(ux(pts.last().lon)), y(uy(pts.last().lat)), 6f * dp, dot)
        c.drawText("© OpenStreetMap", width - 4f * dp, height - 4f * dp, attr)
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
