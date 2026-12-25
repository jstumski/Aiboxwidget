package pl.aibox.widget.ui

import android.content.Context

/** Zestaw kolorów jednego motywu. weatherBg == null → dynamiczne niebo zależne od pogody. */
class Theme(
    val id: String,
    val name: String,
    val bgTop: Int,
    val bgBot: Int,
    val cardFill: Int,
    val cardBorder: Int,
    val time: Int,
    val accent: Int,
    val text: Int,
    val weatherBg: Pair<Int, Int>?,
    val weatherText: Int,
    val weatherBorder: Int,
    val hole: Int,
    val playerBg: Int,
    val playerBorder: Int,
    val muted: Int,
    val light: Boolean,
    val style: Int = 0,        // 0 szkło, 1 szkło+, 2 płaski, 3 neon HUD, 4 duży kontrast, 5 soft glass
    val radiusDp: Float = 14f,
    val bold: Boolean = false
)

object Themes {
    private fun c(v: Long) = v.toInt()

    val all = listOf(
        Theme(
            "glass", "Szkło", c(0xFF16263E), c(0xFF070B12), c(0x1AFFFFFF), c(0x38FFFFFF),
            c(0xFFFFFFFF), c(0xFFA8E02C), c(0xFFFFFFFF), null, c(0xFFFFFFFF), c(0x38FFFFFF),
            c(0xFF1B2A40), c(0xFF111B2A), c(0x38FFFFFF), c(0xFF9FB0BC), false
        ),
        Theme(
            "neon", "Neon", c(0xFF05070A), c(0xFF05070A), c(0xFF0B1016), c(0x8C00E5FF),
            c(0xFF00E5FF), c(0xFF00E5FF), c(0xFFFFFFFF), c(0xFF0B1016) to c(0xFF0B1016),
            c(0xFFFFB000), c(0x8CFFB000), c(0xFF0B1016), c(0xFF0B1016), c(0x8CFF2E93),
            c(0xFF9FB0BC), false
        ),
        Theme(
            "amoled", "AMOLED", c(0xFF000000), c(0xFF000000), c(0xFF000000), c(0x24FFFFFF),
            c(0xFFFFFFFF), c(0xFF8FA3B8), c(0xFFFFFFFF), c(0xFF000000) to c(0xFF000000),
            c(0xFFFFFFFF), c(0x24FFFFFF), c(0xFF000000), c(0xFF000000), c(0x24FFFFFF),
            c(0xFF8A97A3), false
        ),
        Theme(
            "light", "Jasny", c(0xFFE6ECF3), c(0xFFD5DEE9), c(0xFFFFFFFF), c(0x14000000),
            c(0xFF14202E), c(0xFF1F6FC4), c(0xFF14202E), c(0xFFCFE6FA) to c(0xFFA9CDF0),
            c(0xFF0F2B4A), c(0x14000000), c(0xFFFFFFFF), c(0xFFEEF2F7), c(0x14000000),
            c(0xFF5A6B7C), true
        ),
        Theme(
            "amber", "Nocny bursztyn", c(0xFF0A0504), c(0xFF050202), c(0xFF140A07), c(0x46FF9F1A),
            c(0xFFFF9F1A), c(0xFFFF9F1A), c(0xFFFFD9A0), c(0xFF1E0F08) to c(0xFF140A07),
            c(0xFFFFB347), c(0x46FF9F1A), c(0xFF140A07), c(0xFF140A07), c(0x46FF9F1A),
            c(0xFFB07A3A), false
        ),
        Theme(
            "glassplus", "Szkło+", c(0xFF1D3557), c(0xFF070B12), c(0x14FFFFFF), c(0x29FFFFFF),
            c(0xFFFFFFFF), c(0xFFA8E02C), c(0xFFFFFFFF), c(0xFF6F8AA5) to c(0xFF3B5068),
            c(0xFFFFFFFF), c(0x38FFFFFF), c(0xFF1B2A40), c(0xFF111B2A), c(0x29FFFFFF),
            c(0xFF9FB0BC), false, style = 1, radiusDp = 16f
        ),
        Theme(
            "flat", "Płaski", c(0xFF0D131C), c(0xFF0D131C), c(0xFF16202E), c(0x00000000),
            c(0xFFFFFFFF), c(0xFF4FC3F7), c(0xFFFFFFFF), c(0xFF1F4E79) to c(0xFF1F4E79),
            c(0xFFFFFFFF), c(0x00000000), c(0xFF16202E), c(0xFF0D131C), c(0x00000000),
            c(0xFF9FB0BC), false, style = 2, radiusDp = 10f
        ),
        Theme(
            "hud", "Neon HUD", c(0xFF03060A), c(0xFF03060A), c(0xFF070D14), c(0xB300E5FF),
            c(0xFF00E5FF), c(0xFF00E5FF), c(0xFFFFFFFF), c(0xFF0A0804) to c(0xFF0A0804),
            c(0xFFFFB000), c(0xBFFFB000), c(0xFF070D14), c(0xFF070D14), c(0xB3FF2E93),
            c(0xFF9FB0BC), false, style = 3, radiusDp = 6f
        ),
        Theme(
            "contrast", "Duży kontrast", c(0xFF000000), c(0xFF000000), c(0xFF0B0B0B), c(0xFFFFD60A),
            c(0xFFFFFFFF), c(0xFFFFD60A), c(0xFFFFFFFF), c(0xFF0B0B0B) to c(0xFF0B0B0B),
            c(0xFFFFFFFF), c(0xFF4CC2FF), c(0xFF0B0B0B), c(0xFF000000), c(0xFFFFD60A),
            c(0xFFB0B0B0), false, style = 4, radiusDp = 8f, bold = true
        ),
        // Soft liquid-glass: większy radius, miękki cień, delikatna ramka, chłodny akcent
        Theme(
            "modern", "Soft Glass", c(0xFF0C1220), c(0xFF060910), c(0x18FFFFFF), c(0x28FFFFFF),
            c(0xFFFFFFFF), c(0xFF5EEAD4), c(0xFFF0F4F8), null, c(0xFFFFFFFF), c(0x28FFFFFF),
            c(0xFF152033), c(0xFF0E1624), c(0x22FFFFFF),
            c(0xFF8B9AAB), false, style = 5, radiusDp = 20f
        )
    )

    var current: Theme = all[0]
        private set

    /** Kontur wokół napisów (czytelność na tłach). */
    var outline = true

    /** Nieprzezroczystość dolnego paska playera (0-255). */
    var panelAlpha = 0x78

    fun setPanelAlpha(ctx: Context, v: Int) {
        panelAlpha = v.coerceIn(40, 240)
        ctx.getSharedPreferences("cache", Context.MODE_PRIVATE).edit().putInt("panel_alpha", panelAlpha).apply()
    }

    /** Przyciemnienie okładki w % (0-80). */
    var coverDim = 20

    fun setCoverDim(ctx: Context, v: Int) {
        coverDim = v.coerceIn(0, 80)
        ctx.getSharedPreferences("cache", Context.MODE_PRIVATE).edit().putInt("cover_dim", coverDim).apply()
    }

    fun setOutline(ctx: Context, on: Boolean) {
        outline = on
        ctx.getSharedPreferences("cache", Context.MODE_PRIVATE).edit().putBoolean("outline", on).apply()
    }

    fun load(ctx: Context) {
        outline = ctx.getSharedPreferences("cache", Context.MODE_PRIVATE).getBoolean("outline", true)
        panelAlpha = ctx.getSharedPreferences("cache", Context.MODE_PRIVATE).getInt("panel_alpha", 0x78)
        coverDim = ctx.getSharedPreferences("cache", Context.MODE_PRIVATE).getInt("cover_dim", 20)
        val id = ctx.getSharedPreferences("cache", Context.MODE_PRIVATE).getString("theme", "glass")
        current = all.firstOrNull { it.id == id } ?: all[0]
    }

    fun set(ctx: Context, t: Theme) {
        current = t
        ctx.getSharedPreferences("cache", Context.MODE_PRIVATE).edit().putString("theme", t.id).apply()
    }
}
