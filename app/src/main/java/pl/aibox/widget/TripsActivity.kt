package pl.aibox.widget

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import pl.aibox.widget.ui.AltChartView
import pl.aibox.widget.ui.MiniRouteView
import pl.aibox.widget.ui.SpeedChartView
import pl.aibox.widget.ui.Theme
import pl.aibox.widget.ui.Themes
import pl.aibox.widget.ui.TrackView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Lista tras, statystyki, szczegóły (mapa, wykresy, parametry), import i udostępnianie. */
class TripsActivity : Activity() {

    private lateinit var db: TripDb
    private lateinit var body: FrameLayout
    private lateinit var heading: TextView
    private lateinit var back: TextView
    private lateinit var th: Theme
    private var detail: Trip? = null
    private var exitFull: (() -> Unit)? = null
    private val fmt = SimpleDateFormat("dd.MM HH:mm", Locale("pl", "PL"))
    private val hm = SimpleDateFormat("HH:mm", Locale("pl", "PL"))
    private val miniIo = Executors.newSingleThreadExecutor()
    private val miniCache = HashMap<Long, List<Pt>>()

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun landscape() = resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels * 1.15f

    private fun cardBg(): GradientDrawable {
        val light = th.light
        return GradientDrawable().apply {
            cornerRadius = px(th.radiusDp.toInt().coerceIn(10, 22)).toFloat()
            setColor(if (light) 0xFFFFFFFF.toInt() else if ((th.cardFill ushr 24) < 0x50) 0xFF1A212B.toInt() else th.cardFill)
            setStroke(px(1), th.cardBorder)
        }
    }

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun tile(label: String, value: String, valueColor: Int = th.text): Pair<LinearLayout, TextView> {
        val v = tv(value, 20f, valueColor, true)
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg()
            setPadding(px(10), px(6), px(10), px(8))
            addView(tv(label, 12f, th.muted))
            addView(v)
        }
        return l to v
    }

    private fun chip(label: String, color: Int = th.accent, onClick: () -> Unit) = tv(label, 15f, color, true).apply {
        background = cardBg().apply { cornerRadius = px(40).toFloat() }
        setPadding(px(16), px(9), px(16), px(9))
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun lp(w: Int, h: Int, weight: Float = 0f, m: Int = 4) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(px(m), px(m), px(m), px(m)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.load(this)
        db = TripDb(this)
        th = Themes.current
        window.setBackgroundDrawable(ColorDrawable(th.bgTop))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(th.bgTop, th.bgBot))
            setPadding(px(10), px(6), px(10), px(6))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        back = tv("", 18f, th.accent, true).apply {
            setPadding(px(8), px(8), px(16), px(8))
            setOnClickListener { goBack() }
        }
        heading = tv("", 20f, th.text, true)
        bar.addView(back)
        bar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        body = FrameLayout(this)
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        showList()
        handleIntent(intent)
    }

    override fun onDestroy() {
        miniIo.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    private fun goBack() {
        if (exitFull != null) { exitFull?.invoke(); return }
        if (detail != null) showList() else finish()
    }

    // ---------- import / udostępnianie ----------

    private fun importUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        Toast.makeText(this, "Importuję…", Toast.LENGTH_SHORT).show()
        Thread {
            var ok = 0
            var skip = 0
            for (u in uris) {
                try {
                    val tracks = contentResolver.openInputStream(u)?.use { Gpx.parse(it) } ?: emptyList()
                    if (tracks.isEmpty()) skip++
                    for (pts in tracks) if (db.importTrip(pts) >= 0) ok++ else skip++
                } catch (_: Exception) { skip++ }
            }
            runOnUiThread {
                Toast.makeText(this, "Zaimportowano: $ok, pominięto: $skip", Toast.LENGTH_LONG).show()
                if (detail == null) showList()
            }
        }.start()
    }

    private fun pickGpx() {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }, 77
            )
        } catch (_: Exception) {
            Toast.makeText(this, "Brak wyboru plików w systemie", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 77 || resultCode != RESULT_OK || data == null) return
        val list = ArrayList<android.net.Uri>()
        data.data?.let { list += it }
        val cd = data.clipData
        if (cd != null) for (i in 0 until cd.itemCount) list += cd.getItemAt(i).uri
        importUris(list)
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val uri: android.net.Uri? = when (i.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) importUris(listOf(uri))
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    // ---------- statystyki ----------

    private fun sum(trips: List<Trip>, since: Long) = trips.filter { it.start >= since }.sumOf { it.dist }

    private fun showStats(trips: List<Trip>) {
        if (trips.isEmpty()) return
        val dist = trips.sumOf { it.dist }
        val mv = trips.sumOf { it.moving }
        val tot = trips.sumOf { it.durationMs }
        val avg = if (mv > 0) dist / (mv / 1000.0) * 3.6 else 0.0
        val longest = trips.maxByOrNull { it.dist }!!
        val longestT = trips.maxByOrNull { it.durationMs }!!
        val top = trips.maxByOrNull { it.maxs }!!
        val msg = "Liczba tras: " + trips.size +
            "\nRazem: " + fmtKm(dist) +
            "\nCzas jazdy: " + fmtDur(mv) + " (łącznie " + fmtDur(tot) + ")" +
            "\nŚrednia prędkość: " + String.format(Locale.US, "%.0f", avg) + " km/h" +
            "\nŚrednia trasa: " + fmtKm(dist / trips.size) +
            "\nNajdłuższa trasa: " + fmtKm(longest.dist) + " (" + fmt.format(Date(longest.start)) + ")" +
            "\nNajdłuższa jazda: " + fmtDur(longestT.durationMs) + " (" + fmt.format(Date(longestT.start)) + ")" +
            "\nRekord prędkości: " + String.format(Locale.US, "%.0f", top.maxs * 3.6f) + " km/h (" + fmt.format(Date(top.start)) + ")"
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Statystyki")
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .show()
    }

    // ---------- lista ----------

    private fun dayLabel(t: Long): String {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val today = c.timeInMillis
        return when {
            t >= today -> "Dziś " + hm.format(Date(t))
            t >= today - 86_400_000L -> "Wczoraj " + hm.format(Date(t))
            else -> fmt.format(Date(t))
        }
    }

    private fun showList() {
        detail = null
        exitFull = null
        back.text = "✕"
        heading.text = "Trasy"
        val trips = db.trips()
        val cal = Calendar.getInstance(Locale("pl", "PL")).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val day = cal.timeInMillis
        cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
        val week = cal.timeInMillis
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val month = cal.timeInMillis

        body.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun km(x: Double) = String.format(Locale("pl", "PL"), "%.0f km", x / 1000.0)
        tiles.addView(tile("Dziś", km(sum(trips, day))).first, lp(0, -2, 1f))
        tiles.addView(tile("Tydzień", km(sum(trips, week))).first, lp(0, -2, 1f))
        tiles.addView(tile("Miesiąc", km(sum(trips, month))).first, lp(0, -2, 1f))
        tiles.addView(tile("Razem", km(sum(trips, 0L))).first, lp(0, -2, 1f))
        col.addView(tiles, LinearLayout.LayoutParams(-1, -2))

        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (trips.isNotEmpty()) chips.addView(chip("Statystyki") { showStats(trips) }, lp(-2, -2))
        chips.addView(chip("Importuj GPX") { pickGpx() }, lp(-2, -2))
        if (trips.isNotEmpty()) {
            chips.addView(chip("Udostępnij wszystkie") {
                Thread {
                    val bytes = Gpx.zipAll(trips) { db.points(it.id) }
                    runOnUiThread {
                        if (!Gpx.share(this, "trasy.zip", "application/zip", bytes))
                            Toast.makeText(this, "Brak aplikacji do udostępniania", Toast.LENGTH_LONG).show()
                    }
                }.start()
            }, lp(-2, -2))
            chips.addView(chip("Eksport wszystkich") {
                Toast.makeText(this, "Eksportuję…", Toast.LENGTH_SHORT).show()
                Thread {
                    var ok = 0
                    for (tr in trips) if (Gpx.export(this, tr, db.points(tr.id))) ok++
                    runOnUiThread { Toast.makeText(this, "Zapisano $ok z " + trips.size + " w Pobrane/GPX", Toast.LENGTH_LONG).show() }
                }.start()
            }, lp(-2, -2))
            chips.addView(chip("Usuń wszystkie", 0xFFEF5350.toInt()) {
                AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                    .setMessage("Usunąć wszystkie zapisane trasy (" + trips.size + ")? Tego nie da się cofnąć.")
                    .setPositiveButton("Usuń") { _, _ -> db.deleteAll(); showList() }
                    .setNegativeButton("Anuluj", null)
                    .show()
            }, lp(-2, -2))
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(-1, -2))

        if (trips.isEmpty()) {
            col.addView(tv("Brak zapisanych ttras. Nagrywanie rusza samo po ruszeniu autem.", 17f, th.muted).apply {
                setPadding(px(8), px(24), px(8), px(8))
            })
        } else {
            val lv = ListView(this)
            lv.divider = null
            lv.dividerHeight = 0
            lv.selector = ColorDrawable(Color.TRANSPARENT)
            lv.clipToPadding = false
            lv.adapter = object : BaseAdapter() {
                override fun getCount() = trips.size
                override fun getItem(i: Int) = trips[i]
                override fun getItemId(i: Int) = trips[i].id
                override fun getView(i: Int, v: View?, p: ViewGroup?): View {
                    val tr = trips[i]
                    val row = (v as? LinearLayout) ?: LinearLayout(this@TripsActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = cardBg()
                        setPadding(px(10), px(8), px(14), px(8))
                        layoutParams = AbsListViewLP()
                        addView(MiniRouteView(context), LinearLayout.LayoutParams(px(72), px(48)))
                        addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(tv("", 17f, th.text, true))
                            addView(tv("", 13f, th.muted))
                        }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = px(12) })
                        addView(tv("", 22f, th.accent, true))
                    }
                    val mini = row.getChildAt(0) as MiniRouteView
                    val mid = row.getChildAt(1) as LinearLayout
                    (mid.getChildAt(0) as TextView).text = dayLabel(tr.start)
                    (mid.getChildAt(1) as TextView).text = fmtDur(tr.moving) + " jazdy · śr. " +
                        String.format(Locale.US, "%.0f", tr.avgKmh) + " km/h · max " +
                        String.format(Locale.US, "%.0f", tr.maxs * 3.6f) + " km/h"
                    (row.getChildAt(2) as TextView).text = String.format(Locale("pl", "PL"), "%.1f km", tr.dist / 1000.0)
                    mini.tag = tr.id
                    val cached = miniCache[tr.id]
                    if (cached != null) mini.pts = cached
                    else {
                        mini.pts = emptyList()
                        miniIo.execute {
                            try {
                                val all = db.points(tr.id)
                                val st = maxOf(1, all.size / 60)
                                val small = all.filterIndexed { idx, _ -> idx % st == 0 }
                                miniCache[tr.id] = small
                                runOnUiThread { if (mini.tag == tr.id) mini.pts = small }
                            } catch (_: Exception) {}
                        }
                    }
                    row.setOnClickListener { showDetail(tr) }
                    return row
                }
            }
            col.addView(lv, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun AbsListViewLP() = android.widget.AbsListView.LayoutParams(-1, -2)

    // ---------- szczegóły ----------

    private fun showDetail(tr: Trip) {
        detail = tr
        exitFull = null
        back.text = "‹"
        heading.text = dayLabel(tr.start)
        body.removeAllViews()
        val land = landscape()

        val track = TrackView(this)
        val rad = px(14).toFloat()
        track.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, rad) }
        }
        track.clipToOutline = true
        val chart = SpeedChartView(this)
        val alt = AltChartView(this)
        fun chartCard(title: String, v: View) = FrameLayout(this).apply {
            background = cardBg()
            addView(v, FrameLayout.LayoutParams(-1, -1))
        }
        val charts = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(chartCard("", chart), lp(0, -1, 1f))
            addView(chartCard("", alt), lp(0, -1, 1f))
        }

        val tDist = tile("Dystans", fmtKm(tr.dist))
        val tMove = tile("Jazda", fmtDur(tr.moving))
        val tAvg = tile("Średnia", String.format(Locale.US, "%.0f km/h", tr.avgKmh))
        val tMax = tile("Maksimum", String.format(Locale.US, "%.0f km/h", tr.maxs * 3.6f), 0xFFEF5350.toInt())
        val tGain = tile("Przewyższenie", "…")
        val tStops = tile("Postoje", "…")
        val tTotal = tile("Czas łączny", fmtDur(tr.durationMs))
        val tiles = listOf(tDist, tMove, tAvg, tMax, tGain, tStops, tTotal)

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val per = if (land) 2 else 4
        var rowL: LinearLayout? = null
        for ((i, t) in tiles.withIndex()) {
            if (i % per == 0) {
                rowL = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(rowL, LinearLayout.LayoutParams(-1, -2))
            }
            rowL!!.addView(t.first, lp(0, -2, 1f))
        }
        val route = tv("", 14f, th.muted).apply {
            background = cardBg()
            setPadding(px(12), px(8), px(12), px(8))
            visibility = View.GONE
        }

        fun doExport(csv: Boolean) = Thread {
            val pts = db.points(tr.id)
            val ok = if (csv) Gpx.exportCsv(this, tr, pts) else Gpx.export(this, tr, pts)
            runOnUiThread { Toast.makeText(this, if (ok) "Zapisano: Pobrane/GPX" else "Nie udało się zapisać", Toast.LENGTH_LONG).show() }
        }.start()
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(chip("Udostępnij") {
            AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setItems(arrayOf("Jako GPX", "Jako CSV")) { _, which ->
                    Thread {
                        val pts = db.points(tr.id)
                        val csv = which == 1
                        val bytes = (if (csv) Gpx.buildCsv(pts) else Gpx.build(tr, pts)).toByteArray(Charsets.UTF_8)
                        val name = Gpx.fileName(tr).let { if (csv) it.removeSuffix(".gpx") + ".csv" else it }
                        runOnUiThread {
                            if (!Gpx.share(this, name, if (csv) "text/csv" else "application/gpx+xml", bytes))
                                Toast.makeText(this, "Brak aplikacji do udostępniania", Toast.LENGTH_LONG).show()
                        }
                    }.start()
                }.show()
        }, lp(-2, -2))
        actions.addView(chip("GPX") { doExport(false) }, lp(-2, -2))
        actions.addView(chip("CSV") { doExport(true) }, lp(-2, -2))
        actions.addView(chip("Usuń", 0xFFEF5350.toInt()) {
            AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setMessage("Usunąć tę trasę?")
                .setPositiveButton("Usuń") { _, _ -> db.delete(tr.id); showList() }
                .setNegativeButton("Anuluj", null)
                .show()
        }, lp(-2, -2))
        val actionsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(actions) }

        val hidden: List<View>
        val root: View
        if (land) {
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(track, lp(-1, 0, 1f))
                addView(charts, lp(-1, px(86)))
            }
            val rightCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(grid)
                addView(route, lp(-1, -2))
                addView(actionsScroll)
            }
            val right = ScrollView(this).apply { addView(rightCol) }
            root = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(left, LinearLayout.LayoutParams(0, -1, 1.5f))
                addView(right, LinearLayout.LayoutParams(0, -1, 1f))
            }
            hidden = listOf(charts, right)
        } else {
            val scroll = ScrollView(this)
            val colv = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(track, lp(-1, px(300)))
                addView(grid)
                addView(route, lp(-1, -2))
                addView(charts, lp(-1, px(110)))
                addView(actionsScroll)
            }
            scroll.addView(colv)
            root = scroll
            hidden = listOf(grid, route, charts, actionsScroll)
        }
        body.addView(root, FrameLayout.LayoutParams(-1, -1))

        track.onFullscreen = {
            val toFull = exitFull == null
            for (h in hidden) h.visibility = if (toFull) View.GONE else View.VISIBLE
            if (!toFull && route.text.isEmpty()) route.visibility = View.GONE
            if (!land) {
                track.layoutParams = (track.layoutParams as LinearLayout.LayoutParams).apply { height = if (toFull) px(1000) else px(300) }
            }
            track.full = toFull
            exitFull = if (toFull) ({ track.onFullscreen?.invoke() }) else null
        }

        Thread {
            val pts = db.points(tr.id)
            val ex = TripStats.of(pts)
            runOnUiThread {
                if (detail?.id == tr.id) {
                    track.pts = pts
                    chart.pts = pts
                    alt.pts = pts
                    tGain.second.text = "+" + ex.gain.toInt() + " / −" + ex.loss.toInt() + " m"
                    tStops.second.text = ex.stops.toString() + " · " + fmtDur(ex.stoppedMs)
                }
            }
            if (pts.size >= 2) {
                try {
                    val a = Api.address(this, pts.first().lat, pts.first().lon)
                    val b = Api.address(this, pts.last().lat, pts.last().lon)
                    fun f(x: AddressData) = listOf(x.street, x.city).filter { it.isNotBlank() }.joinToString(", ")
                    val txt = f(a) + "  →  " + f(b)
                    runOnUiThread {
                        if (detail?.id == tr.id && txt.isNotBlank()) {
                            route.text = txt
                            if (exitFull == null) route.visibility = View.VISIBLE
                        }
                    }
                } catch (_: Exception) {}
            }
        }.start()
    }
}
