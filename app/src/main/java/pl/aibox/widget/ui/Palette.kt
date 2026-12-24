package pl.aibox.widget.ui

object Palette {
    val BG = 0xFF05070A.toInt()
    val CARD = 0xFF111B2A.toInt()
    val CYAN = 0xFF00E5FF.toInt()
    val AMBER = 0xFFFFB000.toInt()
    val GREEN = 0xFF39FF14.toInt()
    val MAGENTA = 0xFFFF2E93.toInt()
    val LIME = 0xFFA8E02C.toInt()
    val TEXT = 0xFFFFFFFF.toInt()
    val MUTED = 0xFF9FB0BC.toInt()
    val LABEL = 0xFF6B7A86.toInt()

    fun alpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a shl 24)
}
