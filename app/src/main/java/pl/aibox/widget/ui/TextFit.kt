package pl.aibox.widget.ui

import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

object TextFit {

    /** Ustawia największy rozmiar tekstu mieszczący się w maxW x maxH (nie większy niż maxSize). */
    fun singleLine(p: Paint, text: String, maxW: Float, maxH: Float, maxSize: Float): Float {
        p.textSize = 100f
        val w = p.measureText(text).coerceAtLeast(1f)
        val fm = p.fontMetrics
        val h = (fm.descent - fm.ascent).coerceAtLeast(1f)
        val s = minOf(maxSize, 100f * maxW / w, 100f * maxH / h).coerceAtLeast(1f)
        p.textSize = s
        return s
    }

    /** Dopasowuje rozmiar; gdy byłby mniejszy niż minSize, ucina tekst wielokropkiem. */
    fun fitOrEllipsize(
        p: TextPaint, text: String, maxW: Float, maxH: Float, maxSize: Float, minSize: Float
    ): String {
        val s = singleLine(p, text, maxW, maxH, maxSize)
        if (s >= minSize) return text
        p.textSize = minSize
        return TextUtils.ellipsize(text, p, maxW, TextUtils.TruncateAt.END).toString()
    }

    /** Dzieli tekst na dwie równe linie; nie oddziela numeru domu ani skrótów typu "ul." od reszty. */
    fun balancedSplit(text: String): Pair<String, String>? {
        val spaces = text.indices.filter { text[it] == ' ' }
        if (spaces.isEmpty()) return null
        val last = text.substringAfterLast(' ')
        val bindLast = Regex("^\\d+[A-Za-z]?(/\\d+[A-Za-z]?)?$").matches(last)
        val cand = (if (bindLast && spaces.size > 1) spaces.dropLast(1) else spaces).filter { pos ->
            val before = text.substring(0, pos).substringAfterLast(' ')
            !(before.endsWith(".") && before.length <= 4)
        }
        val best = cand.minByOrNull { Math.abs(it - (text.length - it - 1)) } ?: return null
        return text.substring(0, best).trim() to text.substring(best + 1).trim()
    }

    /**
     * Najpierw jedna linia (jeśli czcionka nie spadnie poniżej comfy), dopiero potem dwie równe linie.
     * Zwraca linie i rozmiar tekstu; ustawia rozmiar na p.
     */
    fun fitLines(
        p: TextPaint, text: String, w: Float, maxH: Float,
        maxSize: Float, comfy: Float, minSize: Float
    ): Pair<List<String>, Float> {
        val one = singleLine(p, text, w, maxH, maxSize)
        val split = balancedSplit(text)
        if (split != null && one < comfy) {
            val a = singleLine(p, split.first, w, maxH / 2f, maxSize)
            val b = singleLine(p, split.second, w, maxH / 2f, maxSize)
            val s = maxOf(minOf(a, b), minSize)
            if (minOf(a, b) > one) {
                p.textSize = s
                val l1 = TextUtils.ellipsize(split.first, p, w, TextUtils.TruncateAt.END).toString()
                val l2 = TextUtils.ellipsize(split.second, p, w, TextUtils.TruncateAt.END).toString()
                return listOf(l1, l2) to s
            }
        }
        val s = maxOf(one, minSize)
        p.textSize = s
        return listOf(TextUtils.ellipsize(text, p, w, TextUtils.TruncateAt.END).toString()) to s
    }

    /**
     * Dopasowuje rozmiar do szerokości; gdy wyszedłby poniżej comfy, ustawia duży rozmiar
     * (ograniczony wysokością i scrollSize), a tekst ma się wtedy przewijać (Marquee).
     */
    fun fitOrScroll(
        p: Paint, text: String, w: Float, maxH: Float,
        maxSize: Float, comfy: Float, scrollSize: Float
    ): Float {
        val s = singleLine(p, text, w, maxH, maxSize)
        if (s >= comfy) return s
        return singleLine(p, "Ag", 100000f, maxH, scrollSize)
    }

    fun multiLine(
        text: CharSequence, p: TextPaint, width: Int, maxH: Int,
        maxSize: Float, minSize: Float, maxLines: Int,
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
    ): StaticLayout {
        var s = maxSize
        while (s > minSize) {
            p.textSize = s
            val l = build(text, p, width, Int.MAX_VALUE, align)
            if (l.lineCount <= maxLines && l.height <= maxH) return l
            s -= 1f
        }
        p.textSize = minSize
        return build(text, p, width, maxLines, align)
    }

    private fun build(
        text: CharSequence, p: TextPaint, width: Int, maxLines: Int, align: Layout.Alignment
    ): StaticLayout {
        val b = StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(align)
        if (maxLines != Int.MAX_VALUE) b.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
        return b.build()
    }
}
