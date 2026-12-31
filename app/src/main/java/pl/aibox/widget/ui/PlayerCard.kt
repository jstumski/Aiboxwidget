package pl.aibox.widget.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent

/** Okładka jako tło całego modułu; na niej tytuł, wykonawca i dyskretne przyciski sterowania. */
class PlayerCard(context: Context) : NeonCard(context, "Odtwarzacz", Palette.MAGENTA, false) {

    interface Listener {
        fun onPrev()
        fun onPlayPause()
        fun onNext()
        fun onOpenSource()
    }

    var listener: Listener? = null

    private var message: String? = "Brak odtwarzania"
    private var title = ""
    private var artist = ""
    private var cover: Bitmap? = null
    private var playing = false
    private var canPrev = false
    private var canNext = false
    private var lightBg = false
    private var coverLight = false

    private val shadow = 0xB3000000.toInt()
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.TEXT
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setShadowLayer(3.5f * dp, 0f, 1f * dp, shadow)
    }
    private val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setShadowLayer(3.5f * dp, 0f, 1f * dp, shadow)
    }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        color = 0xB3000000.toInt()
    }
    private val msgPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.MUTED }
    private val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26000000 }
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111B2A.toInt() }
    private val noteStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Palette.alpha(Palette.TEXT, 40)
    }
    private val noteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.alpha(Palette.TEXT, 40) }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x38FFFFFF }

    private val path = Path()
    private val oval = RectF()
    private val hit = Array(3) { RectF() }
    private var panelTop = 0f
    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var textX = 0f
    private var textW = 0f
    private var ctrlCy = 0f
    private var ctrlGap = 0f
    private var btn = 0f
    private var artistBottom = 0f
    private var titleLines: List<String> = emptyList()
    private var titleSize = 0f
    private val titleM = Marquee()
    private val artistM = Marquee()
    private var msgLayout: StaticLayout? = null

    fun showMessage(msg: String) {
        message = msg
        title = ""; artist = ""; cover = null; playing = false; coverSig = 0L
        updateShader()
        rebuild()
        invalidate()
    }

    fun show(title: String, artist: String, cover: Bitmap?, playing: Boolean, canPrev: Boolean, canNext: Boolean) {
        val sig = sigOf(cover)
        val same = message == null && this.title == title && this.artist == artist && sig == coverSig
        message = null
        this.playing = playing
        this.canPrev = canPrev
        this.canNext = canNext
        if (!same) {
            this.title = title
            this.artist = artist
            this.cover = cover
            coverSig = sig
            updateShader()
            rebuild()
        }
        invalidate()
    }

    private var coverSig = 0L

    /** Skąd pochodzi okładka (wyświetlane dyskretnie w rogu). */
    var coverSource: String = ""

    /** Nazwa stacji / źródła (gdy tytuł i wykonawca zostały rozpoznane osobno). */
    private fun showStation() = context.getSharedPreferences("cache", android.content.Context.MODE_PRIVATE).getBoolean("show_station", false)

    var station: String = ""
        set(v) {
            if (field == v) return
            field = v
            if (card.width() > 0f) { onContentLayout(); postInvalidateOnAnimation() }
        }

    private val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pulseRect = android.graphics.RectF()
    private var pulseColor = 0xFFFFFFFF.toInt()
    private fun pulseOn() = context.getSharedPreferences("cache", android.content.Context.MODE_PRIVATE).getBoolean("cover_pulse", true)
    private fun stationStrip(): String =
        if (showStation() && variant() != 1 && station.isNotBlank() && station != title && station != artist) station else ""

    private fun variant() = context.getSharedPreferences("cache", android.content.Context.MODE_PRIVATE).getInt("player_variant", 1)
    private val stPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }

    private val srcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }

    /** Tani podpis okładki (rozmiar + kilka pikseli), by nie przebudowywać widoku przy tych samych danych. */
    private fun sigOf(b: Bitmap?): Long {
        if (b == null || b.isRecycled) return 0L
        var h = b.width * 31L + b.height
        return try {
            for (i in 1..7) for (j in 1..7) {
                h = h * 131 + b.getPixel(b.width * i / 8, b.height * j / 8)
            }
            h
        } catch (_: Exception) {
            System.identityHashCode(b).toLong()
        }
    }

    override fun onContentLayout() {
        val pad = 12f * dp
        val h = card.height()
        val u = (h * 0.062f).coerceIn(9f * dp, 14f * dp)
        btn = u * 2f
        ctrlGap = btn * 1.25f
        ctrlCy = card.bottom - 10f * dp - u * 0.75f
        textX = card.left + pad
        textW = card.width() - 2f * pad
        artistBottom = card.bottom - 9f * dp - (if (stationStrip().isNotEmpty()) 15f * dp else 0f)
        // pasek z metadanymi: od góry tytułu do dołu karty
        panelTop = (artistBottom - h * 0.095f * 1.3f - 2f * dp - h * 0.115f * 1.3f - 10f * dp)
            .coerceIn(card.top + h * 0.3f, card.bottom)
        for (i in 0..2) {
            // duże pola dotyku (trzecia część szerokości, cała dolna strefa) mimo małych ikon
            val w3 = card.width() / 3f
            hit[i].set(card.left + i * w3, ctrlCy - maxOf(3f * u, 22f * dp), card.left + (i + 1) * w3, card.bottom)
        }
        scrimPaint.shader = LinearGradient(
            0f, card.top + h * 0.35f, 0f, card.bottom,
            0x00000000, 0xBA000000.toInt(), Shader.TileMode.CLAMP
        )
        updateShader()
        rebuild()
    }

    /** Czy dolna część widocznej okładki (pod napisami) jest jasna: wtedy tekst i ikony są ciemne. */
    private fun isLight(b: Bitmap): Boolean = try {
        val bw = b.width
        val bh = b.height
        var x0 = 0f
        var y0 = 0f
        var vw = bw.toFloat()
        var vh = bh.toFloat()
        if (card.width() > 0f && card.height() > 0f) {
            val scale = maxOf(card.width() / bw, card.height() / bh)
            vw = card.width() / scale
            vh = card.height() / scale
            x0 = (bw - vw) / 2f
            y0 = (bh - vh) / 2f
        }
        val top = y0 + vh * 0.55f
        var sum = 0.0
        var n = 0
        for (iy in 0 until 8) for (ix in 0 until 16) {
            val px = (x0 + vw * (ix + 0.5f) / 16f).toInt().coerceIn(0, bw - 1)
            val py = (top + (y0 + vh - top) * (iy + 0.5f) / 8f).toInt().coerceIn(0, bh - 1)
            val col = b.getPixel(px, py)
            val lum = (0.299 * Color.red(col) + 0.587 * Color.green(col) + 0.114 * Color.blue(col)) / 255.0
            sum += lum * Color.alpha(col) / 255.0
            n++
        }
        n > 0 && sum / n > 0.72
    } catch (_: Exception) {
        false
    }

    override fun borderColor(t: Theme): Int = t.playerBorder

    private fun applyTheme() {
        if (lightBg) {
            titlePaint.color = 0xFF101010.toInt()
            titlePaint.clearShadowLayer()
            artistPaint.color = 0xCC101010.toInt()
            artistPaint.clearShadowLayer()
            ringPaint.color = 0x24000000
            outline.color = 0x99FFFFFF.toInt()
        } else {
            titlePaint.color = Palette.TEXT
            titlePaint.clearShadowLayer()
            artistPaint.color = 0xCCFFFFFF.toInt()
            artistPaint.clearShadowLayer()
            ringPaint.color = 0x38FFFFFF
            outline.color = 0xB3000000.toInt()
        }
    }

    /** Kwadratowa okładka na szerokiej karcie: cała okładka na środku, boki wypełnione rozmytą kopią. */
    private fun fitCover(b: Bitmap): Bitmap? {
        val cw = card.width().toInt()
        val ch = card.height().toInt()
        if (cw <= 0 || ch <= 0) return null
        val ar = b.width.toFloat() / b.height
        if ((coverSource != "iTunes" && coverSource != "Deezer") || ar < 0.85f || ar > 1.18f || cw.toFloat() / ch < 1.12f) return null
        return try {
            val out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
            val cv = Canvas(out)
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            val tiny = Bitmap.createScaledBitmap(b, 16, 16, true)
            cv.drawBitmap(tiny, null, RectF(0f, 0f, cw.toFloat(), ch.toFloat()), p)
            cv.drawColor(0x66000000)
            val side = ch.toFloat()
            val l = (cw - side) / 2f
            cv.drawBitmap(b, null, RectF(l, 0f, l + side, side), p)
            out
        } catch (_: Throwable) { null }
    }

    private var fitted: Bitmap? = null

    private fun updateShader() {
        val b0 = cover
        fitted = if (b0 != null) fitCover(b0) else null
        val b = fitted ?: b0
        coverLight = b != null && isLight(b)
        lightBg = Themes.current.light
        applyTheme()
        if (b == null || card.width() <= 0f) {
            coverPaint.shader = null
            return
        }
        try {
            val px = Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0)
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(px, hsv)
            hsv[1] = (hsv[1] * 1.1f).coerceAtMost(1f)
            hsv[2] = maxOf(hsv[2], 0.85f)
            pulseColor = android.graphics.Color.HSVToColor(hsv)
        } catch (_: Exception) { pulseColor = 0xFFFFFFFF.toInt() }
        val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = if (fitted != null) 1f else maxOf(card.width() / b.width, card.height() / b.height)
        val m = Matrix()
        m.setScale(scale, scale)
        m.postTranslate(
            card.left + (card.width() - b.width * scale) / 2f,
            card.top + (card.height() - b.height * scale) / 2f
        )
        sh.setLocalMatrix(m)
        coverPaint.shader = sh
    }

    private fun rebuild() {
        if (textW <= 0f) return
        val h = card.height()
        val msg = message
        if (msg != null) {
            msgLayout = TextFit.multiLine(
                msg, msgPaint, textW.toInt(), (h * 0.5f).toInt(), h * 0.07f, 11f * sp, 4,
                Layout.Alignment.ALIGN_CENTER
            )
            titleLines = emptyList()
            return
        }
        msgLayout = null

    }

    override fun drawBackdrop(c: Canvas) {
        val th = Themes.current
        val v = variant()
        val wantLight = th.light
        if (lightBg != wantLight) { lightBg = wantLight; applyTheme() }
        if (cover != null && message == null) {
            c.drawRoundRect(card, radius, radius, coverPaint)
            // przyciemnienie jasnych okładek
            val dimPct = if (coverLight) Themes.coverDim else Themes.coverDim / 2
            dimPaint.color = (dimPct * 255 / 100) shl 24
            c.drawRoundRect(card, radius, radius, dimPaint)
            // dolny pasek z metadanymi i przyciskami
            panelPaint.color = if (v == 2) Palette.alpha(th.playerBg, 0xFF) else if (lightBg) 0x99FFFFFF.toInt() else Palette.alpha(th.playerBg, Themes.panelAlpha)
            c.save()
            path.reset()
            path.addRoundRect(card, radius, radius, Path.Direction.CW)
            c.clipPath(path)
            c.drawRect(card.left, panelTop, card.right, card.bottom, panelPaint)
            if (playing && pulseOn()) {
                val ph = (System.currentTimeMillis() % 3200L) / 3200.0
                val pv = ((1.0 - Math.cos(2.0 * Math.PI * ph)) / 2.0).toFloat()
                val col = pulseColor and 0x00FFFFFF
                var sw = 7f * dp
                var al = 0.06f + 0.28f * pv
                for (i in 0..1) {
                    pulsePaint.strokeWidth = sw
                    pulsePaint.color = ((al * 255).toInt().coerceIn(0, 255) shl 24) or col
                    pulseRect.set(card.left + sw / 2f, card.top + sw / 2f, card.right - sw / 2f, card.bottom - sw / 2f)
                    c.drawRoundRect(pulseRect, maxOf(radius - sw / 2f, 0f), maxOf(radius - sw / 2f, 0f), pulsePaint)
                    sw = 3f * dp
                    al = 0.18f + 0.45f * pv
                }
                postInvalidateDelayed(33)
            }
            c.restore()
        } else {
            placeholder.color = th.playerBg
            msgPaint.color = th.muted
            noteStroke.color = Palette.alpha(th.text, 40)
            noteFill.color = Palette.alpha(th.text, 40)
            c.drawRoundRect(card, radius, radius, placeholder)
            drawNote(c)
        }
    }

    private fun drawNote(c: Canvas) {
        val s = minOf(card.width(), card.height()) * 0.45f
        val cx = card.centerX()
        val cy = card.top + card.height() * 0.36f
        noteStroke.strokeWidth = 0.05f * s
        c.drawLine(cx + 0.08f * s, cy + 0.12f * s, cx + 0.08f * s, cy - 0.22f * s, noteStroke)
        c.drawLine(cx + 0.08f * s, cy - 0.22f * s, cx + 0.22f * s, cy - 0.12f * s, noteStroke)
        oval.set(cx - 0.14f * s, cy + 0.08f * s, cx + 0.06f * s, cy + 0.22f * s)
        c.drawOval(oval, noteFill)
    }

    override fun drawContent(c: Canvas) {
        val msg = message
        if (msg != null) {
            val l = msgLayout ?: return
            c.save()
            c.translate(textX, card.top + card.height() * 0.62f)
            l.draw(c)
            c.restore()
            return
        }
        val h = card.height()
        if (coverSource.isNotEmpty() && cover != null) {
            srcPaint.textSize = 9f * sp
            srcPaint.color = if (lightBg) 0x99101010.toInt() else 0x99FFFFFF.toInt()
            val sf = srcPaint.fontMetrics
            drawText(c, coverSource, card.right - 10f * dp, card.top + 8f * dp - sf.ascent, srcPaint)
        }
        val v = variant()
        var tw = textW
        var tx = textX
        val left = v == 1
        val artistShown = if (v == 2 && station.isNotBlank() && artist.isNotBlank()) "$artist · $station" else artist
        if (left && showStation() && station.isNotBlank()) {
            stPaint.textSize = (h * 0.065f).coerceAtLeast(10f * sp)
            stPaint.color = if (lightBg) 0xCC101010.toInt() else 0xCCFFFFFF.toInt()
            val sw = minOf(stPaint.measureText(station), textW * 0.35f)
            val sf2 = stPaint.fontMetrics
            drawText(c, station, textX + textW, artistBottom - sf2.descent - h * 0.04f, stPaint)
            tw = textW - sw - 8f * dp
        }
        val strip = stationStrip()
        if (strip.isNotEmpty()) {
            stripPaint.textSize = 11f * sp
            stripPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            stripPaint.color = if (lightBg) 0xCC101010.toInt() else 0xCCFFFFFF.toInt()
            val sw = minOf(stripPaint.measureText(strip), tw)
            val sfm = stripPaint.fontMetrics
            val txt = if (stripPaint.measureText(strip) > tw) android.text.TextUtils.ellipsize(strip, android.text.TextPaint(stripPaint), tw, android.text.TextUtils.TruncateAt.END).toString() else strip
            drawText(c, txt, textX, card.bottom - 8f * dp - sfm.descent, stripPaint)
        }
        var artistTop = artistBottom
        if (artistShown.isNotBlank()) {
            TextFit.fitOrScroll(artistPaint, artistShown, tw, h * 0.095f, h * 0.095f, 13f * sp, h * 0.095f)
            val fm = artistPaint.fontMetrics
            artistM.draw(c, artistShown, artistPaint, tx, artistBottom - fm.descent, tw, dp, !left, if (Themes.outline) outline else null)
            artistTop = artistBottom - (fm.descent - fm.ascent)
        }
        val tt = title.ifBlank { "Odtwarzanie…" }
        TextFit.fitOrScroll(titlePaint, tt, tw, h * 0.14f, h * 0.115f, 17f * sp, h * 0.115f)
        val tf = titlePaint.fontMetrics
        titleM.draw(c, tt, titlePaint, tx, artistTop - 2f * dp - tf.descent, tw, dp, !left, if (Themes.outline) outline else null)
        if (titleM.active || artistM.active) postInvalidateOnAnimation()
    }

    private fun drawControls(c: Canvas) {
        val cx = card.centerX()
        drawSkip(c, cx - ctrlGap, ctrlCy, btn, false, canPrev)
        drawPlay(c, cx, ctrlCy, btn)
        drawSkip(c, cx + ctrlGap, ctrlCy, btn, true, canNext)
    }

    private fun drawSkip(c: Canvas, cx: Float, cy: Float, u: Float, forward: Boolean, enabled: Boolean) {
        iconPaint.color = if (lightBg) {
            if (enabled) 0xDD101010.toInt() else 0x55101010
        } else {
            if (enabled) 0xDDFFFFFF.toInt() else 0x55FFFFFF
        }
        val dir = if (forward) 1f else -1f
        path.reset()
        path.moveTo(cx - 0.22f * u * dir, cy - 0.26f * u)
        path.lineTo(cx - 0.22f * u * dir, cy + 0.26f * u)
        path.lineTo(cx + 0.18f * u * dir, cy)
        path.close()
        c.drawPath(path, iconPaint)
        val b1 = cx + 0.22f * u * dir
        val b2 = cx + 0.30f * u * dir
        c.drawRect(minOf(b1, b2), cy - 0.26f * u, maxOf(b1, b2), cy + 0.26f * u, iconPaint)
    }

    private fun drawPlay(c: Canvas, cx: Float, cy: Float, u: Float) {
        c.drawCircle(cx, cy, 0.5f * u, ringPaint)
        iconPaint.color = if (lightBg) 0xF2101010.toInt() else 0xF2FFFFFF.toInt()
        if (playing) {
            c.drawRect(cx - 0.16f * u, cy - 0.2f * u, cx - 0.05f * u, cy + 0.2f * u, iconPaint)
            c.drawRect(cx + 0.05f * u, cy - 0.2f * u, cx + 0.16f * u, cy + 0.2f * u, iconPaint)
        } else {
            path.reset()
            path.moveTo(cx - 0.09f * u, cy - 0.2f * u)
            path.lineTo(cx - 0.09f * u, cy + 0.2f * u)
            path.lineTo(cx + 0.2f * u, cy)
            path.close()
            c.drawPath(path, iconPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val x = e.x
                val y = e.y
                when {
                    message != null -> listener?.onOpenSource()
                    else -> listener?.onPlayPause()
                }
                performClick()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()
}
