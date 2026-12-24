package pl.aibox.widget

import android.content.SharedPreferences

/** Konfiguracja modułów: kolejność, włączenie i rozmiar (wspólna dla widgetu i ustawień). */
object Modules {
    val names = listOf(
        "clock" to "Zegar i pogoda", "address" to "Adres",
        "trip" to "Trasa (rejestrator)", "player" to "Odtwarzacz"
    )
    val defWeights = mapOf("clock" to 0.22f, "address" to 0.17f, "trip" to 0.18f, "player" to 0.45f)

    val order = mutableListOf<String>()
    val enabled = mutableSetOf<String>()
    val weights = HashMap<String, Float>()

    fun nameOf(id: String) = names.first { it.first == id }.second

    fun load(p: SharedPreferences) {
        order.clear()
        enabled.clear()
        p.getString("modules", null)?.split(",")?.forEach { s ->
            val id = s.substringBefore(":")
            if (names.any { it.first == id } && id !in order) {
                order += id
                if (s.substringAfter(":", "1") == "1") enabled += id
            }
        }
        names.forEach { if (it.first !in order) { order += it.first; if (it.first != "trip") enabled += it.first } }
        if (enabled.isEmpty()) enabled += order[0]
        weights.clear()
        weights.putAll(defWeights)
        p.getString("weights3", null)?.split(",")?.forEach { s ->
            val v = s.substringAfter(":", "").toFloatOrNull()
            val id = s.substringBefore(":")
            if (v != null && id in defWeights) weights[id] = v.coerceIn(0.08f, 0.7f)
        }
    }

    fun save(p: SharedPreferences) {
        p.edit()
            .putString("modules", order.joinToString(",") { it + ":" + (if (it in enabled) "1" else "0") })
            .putString("weights3", weights.entries.joinToString(",") { it.key + ":" + it.value })
            .apply()
    }

    const val CLOCK_MAX = 0.25f

    /** Waga używana w układzie; moduł zegara/pogody nie przekracza 25% wysokości. */
    fun effective(id: String): Float {
        val w = weights[id] ?: defWeights.getValue(id)
        if (id != "clock") return w
        val others = order.filter { it in enabled && it != "clock" }.sumOf { (weights[it] ?: 0f).toDouble() }.toFloat()
        if (others <= 0f) return w
        return minOf(w, CLOCK_MAX / (1f - CLOCK_MAX) * others)
    }

    /** Udział modułu w wysokości okna (w procentach) wśród włączonych. */
    fun share(id: String): Int {
        val total = order.filter { it in enabled }.sumOf { effective(it).toDouble() }
        return if (total <= 0.0 || id !in enabled) 0 else Math.round(effective(id) / total * 100.0).toInt()
    }
}
