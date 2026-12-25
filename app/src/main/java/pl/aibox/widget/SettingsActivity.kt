package pl.aibox.widget

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import pl.aibox.widget.ui.Themes

/** Ustawienia: przewijalna lista z dużymi, czytelnymi polami (wygląd, moduły, odtwarzacz, rejestrator). */
class SettingsActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView

    private val bg = 0xFF0B0F14.toInt()
    private val rowBg = 0xFF1A222D.toInt()
    private val btnBg = 0xFF2A3544.toInt()
    private val accent = 0xFFA8E02C.toInt()
    private val muted = 0xFF9FB0BC.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int, r: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(r).toFloat()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("cache", Context.MODE_PRIVATE)
        Themes.load(this)
        Modules.load(prefs)
        window.setBackgroundDrawable(ColorDrawable(bg))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(tv("‹ Gotowe", 19f, accent).apply {
            setPadding(dp(10), dp(12), dp(16), dp(12))
            setOnClickListener { finish() }
        })
        bar.addView(tv("Ustawienia", 18f, Color.WHITE))
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list, android.widget.FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        build()
    }

    private fun tv(text: String, size: Float, color: Int) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
    }

    private fun add(v: View) {
        list.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    }

    private fun header(text: String) = tv(text.uppercase(), 13f, accent).apply {
        setPadding(dp(4), dp(16), 0, dp(4))
        letterSpacing = 0.08f
    }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(6), dp(8), dp(6))
        minimumHeight = dp(54)
        background = round(rowBg, 10)
    }

    private fun btn(label: String, onClick: () -> Unit) = tv(label, 20f, Color.WHITE).apply {
        gravity = Gravity.CENTER
        minWidth = dp(46)
        minHeight = dp(46)
        background = round(btnBg, 10)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) }
    }

    private fun toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) = row().apply {
        addView(Switch(context).apply {
            text = title
            textSize = 17f
            setTextColor(Color.WHITE)
            isChecked = checked
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun link(title: String, value: String, onClick: () -> Unit) = row().apply {
        addView(tv(title, 17f, Color.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
        addView(tv("$value ›", 16f, muted))
        setOnClickListener { onClick() }
    }

    private fun stepper(title: String, value: String, minus: () -> Unit, plus: () -> Unit) = row().apply {
        addView(tv(title, 16f, muted), LinearLayout.LayoutParams(0, -2, 1f))
        addView(btn("−", minus))
        addView(tv(value, 17f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            minWidth = dp(56)
        })
        addView(btn("+", plus))
    }

    private fun build() {
        val y = scroll.scrollY
        list.removeAllViews()

        add(header("Wygląd"))
        add(link("Motyw", Themes.current.name) { pickTheme() })
        val sc = prefs.getInt("ui_scale", 100).coerceIn(50, 130)
        add(stepper("Skala całej aplikacji", "$sc%", {
            prefs.edit().putInt("ui_scale", (sc - 5).coerceAtLeast(50)).apply(); build()
        }, {
            prefs.edit().putInt("ui_scale", (sc + 5).coerceAtMost(130)).apply(); build()
        }))
        add(toggle("Kontur czcionek", Themes.outline) { Themes.setOutline(this, it) })

        add(header("Wygląd modułów"))
        add(link("Zegar i pogoda", listOf("A · obecny", "B · zegar dominuje", "C · pogoda dominuje")[prefs.getInt("cw_variant", 0).coerceIn(0, 2)]) {
            AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Zegar i pogoda")
                .setSingleChoiceItems(listOf("A · obecny", "B · zegar dominuje", "C · pogoda dominuje").toTypedArray(), prefs.getInt("cw_variant", 0).coerceIn(0, 2)) { d, which ->
                    prefs.edit().putInt("cw_variant", which).apply()
                    d.dismiss()
                    build()
                }.show()
        })
        val an = listOf("A · obecny", "B · plakietki", "C · znak drogowy", "D · kierunek jazdy")
        add(link("Adres", an[prefs.getInt("addr_variant", 0).coerceIn(0, 3)]) {
            AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Adres")
                .setSingleChoiceItems(an.toTypedArray(), prefs.getInt("addr_variant", 0).coerceIn(0, 3)) { d, which ->
                    val ev = which
                    prefs.edit().putInt("addr_variant", ev).apply()
                    d.dismiss()
                    build()
                }.show()
        })
        add(header("Moduły"))
        for ((idx, id) in Modules.order.withIndex()) {
            val on = id in Modules.enabled
            val r = row()
            r.addView(Switch(this).apply {
                text = Modules.nameOf(id)
                textSize = 17f
                setTextColor(Color.WHITE)
                isChecked = on
                setOnCheckedChangeListener { _, c ->
                    if (!c && Modules.enabled.size <= 1) {
                        build()
                    } else {
                        if (c) Modules.enabled += id else Modules.enabled -= id
                        Modules.save(prefs)
                        build()
                    }
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(btn("▲") {
                if (idx > 0) { Modules.order.add(idx - 1, Modules.order.removeAt(idx)); Modules.save(prefs); build() }
            })
            r.addView(btn("▼") {
                if (idx < Modules.order.size - 1) { Modules.order.add(idx + 1, Modules.order.removeAt(idx)); Modules.save(prefs); build() }
            })
            add(r)
            if (on) {
                add(stepper("   Rozmiar", Modules.share(id).toString() + "%", {
                    Modules.weights[id] = ((Modules.weights[id] ?: 0.2f) - 0.03f).coerceIn(0.08f, 0.7f)
                    Modules.save(prefs); build()
                }, {
                    if (id == "clock" && Modules.share(id) >= 25) return@stepper
                    Modules.weights[id] = ((Modules.weights[id] ?: 0.2f) + 0.03f).coerceIn(0.08f, 0.7f)
                    Modules.save(prefs); build()
                }))
            }
        }
        add(link("Przywróć domyślne rozmiary", "") {
            Modules.weights.clear()
            Modules.weights.putAll(Modules.defWeights)
            Modules.save(prefs)
            build()
        })

        add(header("Odtwarzacz audio"))
        add(link("Wygląd odtwarzacza", listOf("A · pasek na dole", "B · z lewej + stacja", "C · okładka i panel")[prefs.getInt("player_variant", 1).coerceIn(0, 2)]) {
            AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Wygląd odtwarzacza")
                .setSingleChoiceItems(listOf("A · pasek na dole", "B · z lewej + stacja", "C · okładka i panel").toTypedArray(), prefs.getInt("player_variant", 1).coerceIn(0, 2)) { d, which ->
                    prefs.edit().putInt("player_variant", which).apply()
                    d.dismiss()
                    build()
                }.show()
        })
        add(toggle("Okładki utworów z internetu", prefs.getBoolean("itunes", true)) {
            prefs.edit().putBoolean("itunes", it).apply()
        })
        add(toggle("Okładki z iTunes mają pierwszeństwo", prefs.getBoolean("itunes_first", true)) {
            prefs.edit().putBoolean("itunes_first", it).apply()
        })
        add(stepper("Nieprzezroczystość paska", (Themes.panelAlpha * 100 / 255).toString() + "%", {
            Themes.setPanelAlpha(this, Themes.panelAlpha - 25); build()
        }, {
            Themes.setPanelAlpha(this, Themes.panelAlpha + 25); build()
        }))
        add(stepper("Przyciemnienie okładki", Themes.coverDim.toString() + "%", {
            Themes.setCoverDim(this, Themes.coverDim - 5); build()
        }, {
            Themes.setCoverDim(this, Themes.coverDim + 5); build()
        }))
        add(toggle("Oddychająca poświata okładki", prefs.getBoolean("cover_pulse", true)) {
            prefs.edit().putBoolean("cover_pulse", it).apply()
        })
        add(toggle("Pokazuj nazwę stacji", prefs.getBoolean("show_station", false)) {
            prefs.edit().putBoolean("show_station", it).apply()
        })
        add(link("Aplikacja audio", appLabel(prefs.getString("pref_pkg", "") ?: "")) { pickApp() })

        add(header("Rejestrator tras"))
        add(toggle("Nagrywaj trasy (GPS w tle)", prefs.getBoolean("logger", true)) {
            prefs.edit().putBoolean("logger", it).apply()
            if (it) LoggerService.start(this) else LoggerService.stop(this)
        })
        val vn = listOf("A · kafelki", "B · prędkość", "C · wykres")
        add(link("Wygląd modułu Trasa", vn[prefs.getInt("trip_variant", 2).coerceIn(0, 2)]) {
            AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Wygląd modułu Trasa")
                .setSingleChoiceItems(vn.toTypedArray(), prefs.getInt("trip_variant", 2).coerceIn(0, 2)) { d, which ->
                    prefs.edit().putInt("trip_variant", which).apply()
                    d.dismiss()
                    build()
                }.show()
        })
        fun ps(k: String, d: Int) = prefs.getInt(k, d)
        fun pset(k: String, v: Int) { prefs.edit().putInt(k, v).apply(); build() }
        val sk = ps("lg_start_kmh", 5)
        add(stepper("Start nagrywania od prędkości", "$sk km/h", { pset("lg_start_kmh", (sk - 1).coerceAtLeast(3)) }, { pset("lg_start_kmh", (sk + 1).coerceAtMost(30)) }))
        val sm = ps("lg_stop_min", 5)
        add(stepper("Koniec trasy po postoju", "$sm min", { pset("lg_stop_min", (sm - 1).coerceAtLeast(1)) }, { pset("lg_stop_min", (sm + 1).coerceAtMost(30)) }))
        val lim = ps("lg_limit", 0)
        add(stepper("Sygnał po przekroczeniu prędkości", if (lim == 0) "wył." else "$lim km/h",
            { pset("lg_limit", if (lim <= 30) 0 else lim - 10) },
            { pset("lg_limit", if (lim == 0) 60 else (lim + 10).coerceAtMost(200)) }))
        val br = ps("lg_break_min", 0)
        add(stepper("Przypomnienie o przerwie co", if (br == 0) "wył." else (br / 60).toString() + "h" + (if (br % 60 != 0) " 30" else ""),
            { pset("lg_break_min", (br - 30).coerceAtLeast(0)) }, { pset("lg_break_min", (br + 30).coerceAtMost(360)) }))
        add(toggle("Zapisuj też CSV (obok GPX)", prefs.getBoolean("lg_csv", false)) { prefs.edit().putBoolean("lg_csv", it).apply() })
        val kd = ps("lg_keep_days", 0)
        add(stepper("Usuwaj trasy starsze niż", if (kd == 0) "nigdy" else "$kd dni",
            { pset("lg_keep_days", (kd - 30).coerceAtLeast(0)) }, { pset("lg_keep_days", (kd + 30).coerceAtMost(730)) }))
        add(link("Lista zapisanych tras", "") { startActivity(Intent(this, TripsActivity::class.java)) })
        add(tv("Moduł \"Trasa\" włączysz w sekcji Moduły.", 13f, muted).apply { setPadding(dp(4), dp(2), 0, dp(24)) })

        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun appLabel(pkg: String): String {
        if (pkg.isBlank()) return "automatycznie"
        return try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg
        }
    }

    private fun pickTheme() {
        val names = Themes.all.map { it.name }.toTypedArray()
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Motyw")
            .setSingleChoiceItems(names, Themes.all.indexOf(Themes.current)) { d, which ->
                Themes.set(this, Themes.all[which])
                d.dismiss()
                build()
            }
            .show()
    }

    private fun pickApp() {
        val seen = (prefs.getStringSet("seen_pkgs", emptySet()) ?: emptySet()).toList()
        val labels = arrayOf("Automatycznie") + seen.map { appLabel(it) }.toTypedArray()
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Aplikacja audio")
            .setItems(labels) { _, which ->
                prefs.edit().putString("pref_pkg", if (which == 0) "" else seen[which - 1]).apply()
                build()
            }
            .show()
    }
}
