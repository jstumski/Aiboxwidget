package pl.aibox.widget

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import pl.aibox.widget.ui.AltChartView
import pl.aibox.widget.ui.SpeedChartView
import pl.aibox.widget.ui.Themes
import pl.aibox.widget.ui.TrackView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Lista zapisanych tras, statystyki, podgląd trasy i wykres prędkości, eksport do GPX. */
class TripsActivity : Activity() {

    private lateinit var db: TripDb
    private lateinit var body: FrameLayout
    private lateinit var heading: TextView
    private lateinit var back: TextView
    private var detail: Trip? = null
    private val fmt = SimpleDateFormat("dd.MM HH:mm", Locale("pl", "PL"))

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.load(this)
        db = TripDb(this)
        val t = Themes.current
        window.setBackgroundDrawable(ColorDrawable(t.bgTop))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(t.bgTop, t.bgBot))
            setPadding(px(8), px(6), px(8), px(6))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        back = TextView(this).apply {
            textSize = 20f
            setTextColor(t.accent)
            setPadding(px(10), px(10), px(14), px(10))
            setOnClickListener { goBack() }
        }
        heading = TextView(this).apply {
            textSize = 18f
            setTextColor(t.text)
        }
        bar.addView(back)
        bar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        body = FrameLayout(this)
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        showList()
        handleIntent(intent)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    private var exitFull: (() -> Unit)? = null

    private fun goBack() {
        if (exitFull != null) { exitFull?.invoke(); return }
        if (detail != null) showList() else finish()
    }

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

    private fun sum(trips: List<Trip>, since: Long) = trips.filter { it.start >= since }.sumOf { it.dist }

    private fun actionBtn(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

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

    private fun showList() {
        detail = null
        exitFull = null
        val t = Themes.current
        back.text = "✕ Zamknij"
        val trips = db.trips()
        val cal = Calendar.getInstance(Locale("pl", "PL")).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val day = cal.timeInMillis
        cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
        val week = cal.timeInMillis
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val month = cal.timeInMillis
        heading.textSize = 15f
        heading.text = "Dziś " + fmtKm(sum(trips, day)) + " · tydzień " + fmtKm(sum(trips, week)) +
            "\nmiesiąc " + fmtKm(sum(trips, month)) + " · razem " + fmtKm(sum(trips, 0L))

        body.removeAllViews()
        if (trips.isEmpty()) {
            val empty = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            empty.addView(TextView(this).apply {
                text = "Brak zapisanych tras. Nagrywanie rusza samo po ruszeniu autem."
                textSize = 18f
                setTextColor(t.text)
                setPadding(px(12), px(20), px(12), px(12))
            })
            empty.addView(actionBtn("Importuj GPX") { pickGpx() })
            body.addView(empty, FrameLayout.LayoutParams(-1, -1))
            return
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(actionBtn("Statystyki") { showStats(trips) }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(actionBtn("Importuj GPX") { pickGpx() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(actionBtn("Eksport wszystkich") {
            Toast.makeText(this, "Eksportuję…", Toast.LENGTH_SHORT).show()
            Thread {
                var ok = 0
                for (tr in trips) if (Gpx.export(this, tr, db.points(tr.id))) ok++
                runOnUiThread {
                    Toast.makeText(this, "Zapisano $ok z " + trips.size + " w Pobrane/GPX", Toast.LENGTH_LONG).show()
                }
            }.start()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(actionBtn("Udostępnij wszystkie") {
            Thread {
                val bytes = Gpx.zipAll(trips) { db.points(it.id) }
                runOnUiThread {
                    if (!Gpx.share(this, "trasy.zip", "application/zip", bytes))
                        Toast.makeText(this, "Brak aplikacji do udostępniania", Toast.LENGTH_LONG).show()
                }
            }.start()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(actionBtn("Usuń wszystkie") {
            AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setMessage("Usunąć wszystkie zapisane trasy (" + trips.size + ")? Tego nie da się cofnąć.")
                .setPositiveButton("Usuń") { _, _ -> db.deleteAll(); showList() }
                .setNegativeButton("Anuluj", null)
                .show()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
        val lv = ListView(this)
        lv.divider = ColorDrawable(0x22FFFFFF)
        lv.dividerHeight = 1
        lv.adapter = object : BaseAdapter() {
            override fun getCount() = trips.size
            override fun getItem(i: Int) = trips[i]
            override fun getItemId(i: Int) = trips[i].id
            override fun getView(i: Int, v: View?, p: ViewGroup?): View {
                val tv = (v as? TextView) ?: TextView(this@TripsActivity).apply {
                    textSize = 18f
                    setPadding(px(12), px(14), px(12), px(14))
                }
                val tr = trips[i]
                tv.setTextColor(t.text)
                tv.text = fmt.format(Date(tr.start)) + " · " + fmtKm(tr.dist) + " · " + fmtDur(tr.moving) +
                    " · śr. " + String.format(Locale.US, "%.0f", tr.avgKmh) + " km/h"
                return tv
            }
        }
        lv.setOnItemClickListener { _, _, i, _ -> showDetail(trips[i]) }
        col.addView(lv, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showDetail(tr: Trip) {
        detail = tr
        exitFull = null
        val t = Themes.current
        back.text = "‹ Lista"
        heading.textSize = 18f
        heading.text = fmt.format(Date(tr.start))
        body.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val info = TextView(this).apply {
            textSize = 15f
            setTextColor(t.text)
            setPadding(px(8), px(4), px(8), px(4))
            text = fmtKm(tr.dist) + " · jazda " + fmtDur(tr.moving) + " · łącznie " + fmtDur(tr.durationMs) +
                "\nśr. " + String.format(Locale.US, "%.0f", tr.avgKmh) + " km/h · max " +
                String.format(Locale.US, "%.0f", tr.maxs * 3.6f) + " km/h"
        }
        col.addView(info)
        val track = TrackView(this)
        val chart = SpeedChartView(this)
        val alt = AltChartView(this)
        col.addView(track, LinearLayout.LayoutParams(-1, 0, 3f))
        col.addView(chart, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(alt, LinearLayout.LayoutParams(-1, 0, 1f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        exitFull = null
        track.onFullscreen = {
            val toFull = exitFull == null
            val vis = if (toFull) View.GONE else View.VISIBLE
            info.visibility = vis; chart.visibility = vis; alt.visibility = vis; row.visibility = vis
            track.full = toFull
            exitFull = if (toFull) ({ track.onFullscreen?.invoke() }) else null
        }
        fun exportBtn(label: String, csv: Boolean) = actionBtn(label) {
            Thread {
                val pts = db.points(tr.id)
                val ok = if (csv) Gpx.exportCsv(this@TripsActivity, tr, pts) else Gpx.export(this@TripsActivity, tr, pts)
                runOnUiThread {
                    Toast.makeText(
                        this@TripsActivity,
                        if (ok) "Zapisano: Pobrane/GPX" else "Nie udało się zapisać",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }.start()
        }
        row.addView(exportBtn("GPX", false), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(exportBtn("CSV", true), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(actionBtn("Udostępnij") {
            AlertDialog.Builder(this@TripsActivity, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setItems(arrayOf("Jako GPX", "Jako CSV")) { _, which ->
                    Thread {
                        val pts = db.points(tr.id)
                        val csv = which == 1
                        val bytes = (if (csv) Gpx.buildCsv(pts) else Gpx.build(tr, pts)).toByteArray(Charsets.UTF_8)
                        val name = Gpx.fileName(tr).let { if (csv) it.removeSuffix(".gpx") + ".csv" else it }
                        runOnUiThread {
                            if (!Gpx.share(this@TripsActivity, name, if (csv) "text/csv" else "application/gpx+xml", bytes))
                                Toast.makeText(this@TripsActivity, "Brak aplikacji do udostępniania", Toast.LENGTH_LONG).show()
                        }
                    }.start()
                }.show()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(actionBtn("Usuń") {
            AlertDialog.Builder(this@TripsActivity, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setMessage("Usunąć tę trasę?")
                .setPositiveButton("Usuń") { _, _ -> db.delete(tr.id); showList() }
                .setNegativeButton("Anuluj", null)
                .show()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
        Thread {
            val pts = db.points(tr.id)
            val ex = TripStats.of(pts)
            val base = info.text.toString()
            val extra = "\nprzewyższenie +" + ex.gain.toInt() + " m / −" + ex.loss.toInt() + " m" +
                " · postoje " + ex.stops + " (" + fmtDur(ex.stoppedMs) + ")"
            runOnUiThread {
                if (detail?.id == tr.id) {
                    track.pts = pts
                    chart.pts = pts
                    alt.pts = pts
                    info.text = base + extra
                }
            }
            if (pts.size >= 2) {
                try {
                    val a = Api.address(this, pts.first().lat, pts.first().lon)
                    val b = Api.address(this, pts.last().lat, pts.last().lon)
                    fun f(x: AddressData) = listOf(x.street, x.city).filter { it.isNotBlank() }.joinToString(", ")
                    val route = "\n" + f(a) + " → " + f(b)
                    runOnUiThread { if (detail?.id == tr.id) info.text = base + extra + route }
                } catch (_: Exception) {}
            }
        }.start()
    }
}
