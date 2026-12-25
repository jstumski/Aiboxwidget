package pl.aibox.widget.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/** Bazowy moduł: karta (szkło / neon / soft) z opcjonalną etykietą. Treść rysują podklasy. */
abstract class NeonCard(
    context: Context,
    private val title: String,
    protected val accent: Int,
    private val showLabel: Boolean = true
) : View(context) {

    protected val dp = resources.displayMetrics.density
    protected val sp = resources.displayMetrics.scaledDensity

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AFFFFFF }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f * dp
        color = Palette.alpha(accent, 38)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * dp
        color = Palette.alpha(Palette.TEXT, 56)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40000000 }
    private val softShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val clipPath = Path()
    private var glassShader: Shader? = null
    private var softShader: Shader? = null
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.LABEL }

    protected val card = RectF()
    protected val content = RectF()
    protected val radius: Float get() = Themes.current.radiusDp * dp
    private var labelX = 0f
    private var labelY = 0f
    private var dotX = 0f
    private var dotY = 0f
    private var dotR = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        glassShader = null
        softShader = null
        // Soft Glass (style 5) needs more room for the soft shadow
        val inset = if (Themes.current.style == 5) 4f * dp else 2f * dp
        card.set(inset, inset, w - inset, h - inset)
        if (showLabel) {
            val pad = (minOf(w, h) * 0.09f).coerceIn(8f * dp, 14f * dp)
            labelPaint.textSize = (h * 0.11f).coerceIn(9f * sp, 12f * sp)
            val fm = labelPaint.fontMetrics
            dotR = 3f * dp
            dotX = card.left + pad + dotR
            labelX = dotX + dotR + 6f * dp
            labelY = card.top + pad * 0.8f - fm.ascent
            dotY = labelY + (fm.ascent + fm.descent) / 2f
            content.set(
                card.left + pad,
                labelY + fm.descent + pad * 0.3f,
                card.right - pad,
                card.bottom - pad * 0.8f
            )
        } else {
            val pad = (minOf(w, h) * 0.12f).coerceIn(4f * dp, 10f * dp)
            content.set(card.left + pad, card.top + pad, card.right - pad, card.bottom - pad)
        }
        onContentLayout()
    }

    protected open fun borderColor(t: Theme): Int = t.cardBorder

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    /** Paint konturu dopasowany do p (ciemny kontur dla jasnego tekstu i odwrotnie) albo null, gdy wyłączony. */
    protected fun outlineFor(p: Paint): Paint? {
        if (!Themes.outline) return null
        val col = p.color
        val lum = (0.299 * android.graphics.Color.red(col) + 0.587 * android.graphics.Color.green(col) +
            0.114 * android.graphics.Color.blue(col)) / 255.0
        // Soft Glass: cieńszy, bardziej dyskretny kontur
        val a = if (Themes.current.style == 5) 0x40 else 0x73
        outlinePaint.color = if (lum > 0.5) (a shl 24) else ((a shl 24) or 0xFFFFFF)
        outlinePaint.textAlign = p.textAlign
        return outlinePaint
    }

    protected fun drawText(c: Canvas, text: String, x: Float, y: Float, p: Paint) {
        outlineFor(p)?.let {
            it.textSize = p.textSize
            it.typeface = p.typeface
            it.letterSpacing = p.letterSpacing
            val soft = Themes.current.style == 5
            it.strokeWidth = minOf(p.textSize * (if (soft) 0.055f else 0.09f), if (soft) 1.4f * dp else 2.2f * dp)
            c.drawText(text, x, y, it)
        }
        c.drawText(text, x, y, p)
    }

    /** Długie przytrzymanie karty (działa też na kartach, które same obsługują dotyk). */
    var onLongPress: (() -> Unit)? = null
    private var lpFired = false
    private var lpX = 0f
    private var lpY = 0f
    private val lpRun = Runnable { lpFired = true; onLongPress?.invoke() }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (onLongPress != null) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lpFired = false
                    lpX = e.x
                    lpY = e.y
                    postDelayed(lpRun, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val slop = ViewConfiguration.get(context).scaledTouchSlop
                    if (abs(e.x - lpX) > slop || abs(e.y - lpY) > slop) removeCallbacks(lpRun)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(lpRun)
                    if (lpFired) { lpFired = false; return true }
                }
            }
            if (lpFired) return true
        }
        return super.dispatchTouchEvent(e)
    }

    override fun onDraw(canvas: Canvas) {
        val th = Themes.current
        fillPaint.color = th.cardFill
        val bc = borderColor(th)
        linePaint.color = bc
        linePaint.strokeWidth = when (th.style) {
            3 -> 1.5f * dp
            5 -> 0.8f * dp
            else -> 1f * dp
        }

        when (th.style) {
            1 -> {
                // Szkło+ : twardy cień + gradient
                canvas.drawRoundRect(card.left, card.top + 2f * dp, card.right, card.bottom + 2f * dp, radius, radius, shadowPaint)
                if (glassShader == null) {
                    glassShader = LinearGradient(0f, card.top, 0f, card.bottom, 0x29FFFFFF, 0x0FFFFFFF, Shader.TileMode.CLAMP)
                }
                fillPaint.shader = glassShader
            }
            5 -> {
                // Soft Glass: warstwowy miękki cień + liquid gradient
                softShadowPaint.color = 0x33000000
                canvas.drawRoundRect(
                    card.left + 1f * dp, card.top + 3f * dp,
                    card.right - 1f * dp, card.bottom + 2f * dp,
                    radius, radius, softShadowPaint
                )
                softShadowPaint.color = 0x18000000
                canvas.drawRoundRect(
                    card.left, card.top + 1.5f * dp,
                    card.right, card.bottom + 1f * dp,
                    radius, radius, softShadowPaint
                )
                if (softShader == null) {
                    softShader = LinearGradient(
                        0f, card.top, 0f, card.bottom,
                        intArrayOf(0x22FFFFFF, 0x14FFFFFF, 0x0AFFFFFF),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                fillPaint.shader = softShader
            }
            else -> fillPaint.shader = null
        }

        canvas.drawRoundRect(card, radius, radius, fillPaint)
        drawBackdrop(canvas)

        when (th.style) {
            4 -> {
                clipPath.reset()
                clipPath.addRoundRect(card, radius, radius, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(clipPath)
                barPaint.color = bc
                canvas.drawRect(card.left, card.top, card.left + 6f * dp, card.bottom, barPaint)
                canvas.restore()
            }
            3 -> {
                glowPaint.strokeWidth = 5f * dp
                glowPaint.color = Palette.alpha(bc, 0x30)
                canvas.drawRoundRect(card, radius, radius, glowPaint)
                canvas.drawRoundRect(card, radius, radius, linePaint)
            }
            5 -> {
                // Delikatna ramka + highlight u góry (liquid edge)
                if (android.graphics.Color.alpha(bc) > 0) {
                    canvas.drawRoundRect(card, radius, radius, linePaint)
                }
                highlightPaint.strokeWidth = 1.2f * dp
                highlightPaint.color = 0x38FFFFFF
                val hlY = card.top + 1.1f * dp
                canvas.drawLine(card.left + radius * 0.7f, hlY, card.right - radius * 0.7f, hlY, highlightPaint)
            }
            else -> {
                if (android.graphics.Color.alpha(bc) > 0) canvas.drawRoundRect(card, radius, radius, linePaint)
                if (th.style == 1) {
                    barPaint.color = 0x48FFFFFF
                    barPaint.strokeWidth = 1f * dp
                    canvas.drawLine(card.left + radius, card.top + 1f * dp, card.right - radius, card.top + 1f * dp, barPaint)
                }
            }
        }
        if (showLabel) {
            canvas.drawCircle(dotX, dotY, dotR, dotPaint)
            canvas.drawText(title, labelX, labelY, labelPaint)
        }
        drawContent(canvas)
    }

    protected open fun onContentLayout() {}
    protected open fun drawBackdrop(c: Canvas) {}
    protected abstract fun drawContent(c: Canvas)
}
