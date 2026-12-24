package pl.aibox.widget

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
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
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    private fun goBack() {
        if (detail != null) showList() else finish()
    }

    private fun sum(trips: List<Trip>, since: Long) = trips.filter { it.start >= since }.sumOf { it.dist }

    private fun showList() {
        detail = null
        val t = Themes.current
        back.text = "✕ Zamknij"
        val trips = db.trips()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val day = cal.timeInMillis
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val month = cal.timeInMillis
        heading.text = "Dziś " + fmtKm(sum(trips, day)) + " · miesiąc " + fmtKm(sum(trips, month)) +
            " · razem " + fmtKm(sum(trips, 0L))

        body.removeAllViews()
        if (trips.isEmpty()) {
            body.addView(TextView(this).apply {
                text = "Brak zapisanych tras. Nagrywanie rusza samo po ruszeniu autem."
                textSize = 18f
                setTextColor(t.text)
                setPadding(px(12), px(20), px(12), px(12))
            })
            return
        }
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
        body.addView(lv, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showDetail(tr: Trip) {
        detail = tr
        val t = Themes.current
        back.text = "‹ Lista"
        heading.text = fmt.format(Date(tr.start))
        body.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            textSize = 17f
            setTextColor(t.text)
            setPadding(px(8), px(4), px(8), px(4))
            text = fmtKm(tr.dist) + " · jazda " + fmtDur(tr.moving) + " · łącznie " + fmtDur(tr.durationMs) +
                "\nśr. " + String.format(Locale.US, "%.0f", tr.avgKmh) + " km/h · max " +
                String.format(Locale.US, "%.0f", tr.maxs * 3.6f) + " km/h"
        })
        val track = TrackView(this)
        val chart = SpeedChartView(this)
        col.addView(track, LinearLayout.LayoutParams(-1, 0, 3f))
        col.addView(chart, LinearLayout.LayoutParams(-1, 0, 1.2f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val export = Button(this).apply {
            text = "Eksportuj GPX"
            setOnClickListener {
                Thread {
                    val ok = Gpx.export(this@TripsActivity, tr, db.points(tr.id))
                    runOnUiThread {
                        Toast.makeText(
                            this@TripsActivity,
                            if (ok) "Zapisano: Pobrane/GPX" else "Nie udało się zapisać",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.start()
            }
        }
        val del = Button(this).apply {
            text = "Usuń"
            setOnClickListener {
                AlertDialog.Builder(this@TripsActivity, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                    .setMessage("Usunąć tę trasę?")
                    .setPositiveButton("Usuń") { _, _ -> db.delete(tr.id); showList() }
                    .setNegativeButton("Anuluj", null)
                    .show()
            }
        }
        row.addView(export, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(del, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
        Thread {
            val pts = db.points(tr.id)
            runOnUiThread {
                if (detail?.id == tr.id) {
                    track.pts = pts
                    chart.pts = pts
                }
            }
        }.start()
    }
}
