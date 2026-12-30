package pl.aibox.widget

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Location
import java.util.Locale

class Trip(val id: Long, val start: Long, val end: Long, val dist: Double, val moving: Long, val maxs: Float) {
    val avgKmh: Double get() = if (moving > 0) dist / (moving / 1000.0) * 3.6 else 0.0
    val durationMs: Long get() = (end - start).coerceAtLeast(0L)
}

class Pt(val t: Long, val lat: Double, val lon: Double, val alt: Double, val spd: Float)

fun fmtDur(ms: Long): String {
    val m = ms / 60_000L
    return String.format(Locale.US, "%d:%02d", m / 60, m % 60)
}

fun fmtKm(meters: Double): String = String.format(Locale("pl", "PL"), "%.1f km", meters / 1000.0)

/** Aktualny stan rejestratora, odczytywany przez moduł "Trasa". */
object TripState {
    @Volatile var active = false
    @Volatile var dist = 0.0
    @Volatile var movingMs = 0L
    @Volatile var maxs = 0f
    @Volatile var speed = 0f
    @Volatile var lastDist = 0.0
    @Volatile var lastMs = 0L
    @Volatile var lastMax = 0f
    @Volatile var curId = -1L
    @Volatile var dayBase = 0.0

    private const val N = 120
    private const val SLOT = 15_000L
    private val hist = FloatArray(N)
    private val histAlt = DoubleArray(N)
    private var cnt = 0
    private var slotStart = 0L
    private var sSum = 0f
    private var sAlt = 0.0
    private var sN = 0
    private var lastAlt = 0.0

    @Synchronized fun clearHist() { cnt = 0; slotStart = 0L; sSum = 0f; sAlt = 0.0; sN = 0 }

    /** Próbki prędkości (m/s) i wysokości do wykresu: średnia z 15-sekundowych odcinków, 120 odcinków = 30 min. */
    @Synchronized fun pushSpeed(v: Float, now: Long, alt: Double = Double.NaN) {
        if (!alt.isNaN()) lastAlt = alt
        if (slotStart == 0L) slotStart = now
        if (now - slotStart >= SLOT && sN > 0) {
            val sp = sSum / sN
            val al = sAlt / sN
            if (cnt < N) { hist[cnt] = sp; histAlt[cnt] = al; cnt++ } else {
                System.arraycopy(hist, 1, hist, 0, N - 1)
                System.arraycopy(histAlt, 1, histAlt, 0, N - 1)
                hist[N - 1] = sp; histAlt[N - 1] = al
            }
            slotStart = now; sSum = 0f; sAlt = 0.0; sN = 0
        }
        sSum += v; sAlt += lastAlt; sN++
    }

    @Synchronized fun history(): FloatArray {
        val out = hist.copyOf(cnt)
        return if (sN > 0) out + (sSum / sN) else out
    }

    @Synchronized fun historyAlt(): DoubleArray {
        val out = histAlt.copyOf(cnt)
        return if (sN > 0) out + (sAlt / sN) else out
    }
}

class TripDb(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "trips.db", null, 1) {

    init { setWriteAheadLoggingEnabled(true) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE trips(id INTEGER PRIMARY KEY AUTOINCREMENT, start INTEGER, end INTEGER, dist REAL, moving INTEGER, maxs REAL)")
        db.execSQL("CREATE TABLE pts(trip INTEGER, t INTEGER, lat REAL, lon REAL, alt REAL, spd REAL)")
        db.execSQL("CREATE INDEX pts_trip ON pts(trip)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun begin(start: Long): Long {
        val v = ContentValues().apply {
            put("start", start); put("end", 0L); put("dist", 0.0); put("moving", 0L); put("maxs", 0.0)
        }
        return writableDatabase.insert("trips", null, v)
    }

    fun addPoint(trip: Long, p: Pt) {
        val v = ContentValues().apply {
            put("trip", trip); put("t", p.t); put("lat", p.lat); put("lon", p.lon)
            put("alt", p.alt); put("spd", p.spd.toDouble())
        }
        writableDatabase.insert("pts", null, v)
    }

    fun finish(id: Long, end: Long, dist: Double, moving: Long, maxs: Float) {
        val v = ContentValues().apply {
            put("end", end); put("dist", dist); put("moving", moving); put("maxs", maxs.toDouble())
        }
        writableDatabase.update("trips", v, "id=?", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        writableDatabase.delete("pts", "trip=?", arrayOf(id.toString()))
        writableDatabase.delete("trips", "id=?", arrayOf(id.toString()))
    }

    /** Zapisuje przejazd z listy punktów (np. z importu GPX). Zwraca id albo -1 (duplikat / za mało danych). */
    fun importTrip(raw: List<Pt>): Long {
        if (raw.size < 2) return -1L
        val pts = raw.sortedBy { it.t }
        val start = pts.first().t
        val dup = readableDatabase.rawQuery("SELECT COUNT(*) FROM trips WHERE ABS(start-?)<2000", arrayOf(start.toString())).use {
            it.moveToFirst() && it.getInt(0) > 0
        }
        if (dup) return -1L
        val r = FloatArray(1)
        var dist = 0.0
        var moving = 0L
        var maxs = 0f
        val sp = FloatArray(pts.size)
        for (i in 1 until pts.size) {
            Location.distanceBetween(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon, r)
            val dt = pts[i].t - pts[i - 1].t
            val v = if (dt > 0) r[0] / (dt / 1000f) else 0f
            sp[i] = if (v < 90f) v else 0f
            if (sp[i] > 0.6f && r[0] < 300f) {
                dist += r[0]
                moving += dt.coerceIn(0L, 5000L)
            }
            if (sp[i] > maxs) maxs = sp[i]
        }
        sp[0] = sp[1]
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = begin(start)
            val v = ContentValues()
            for (i in pts.indices) {
                v.clear()
                v.put("trip", id); v.put("t", pts[i].t); v.put("lat", pts[i].lat); v.put("lon", pts[i].lon)
                v.put("alt", pts[i].alt); v.put("spd", sp[i].toDouble())
                db.insert("pts", null, v)
            }
            finish(id, pts.last().t, dist, moving, maxs)
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    fun deleteAll() {
        writableDatabase.delete("pts", "trip IN (SELECT id FROM trips WHERE end>0)", null)
        writableDatabase.delete("trips", "end>0", null)
    }

    fun deleteOlder(before: Long) {
        writableDatabase.delete("pts", "trip IN (SELECT id FROM trips WHERE end>0 AND start<?)", arrayOf(before.toString()))
        writableDatabase.delete("trips", "end>0 AND start<?", arrayOf(before.toString()))
    }

    fun trips(): List<Trip> {
        val out = ArrayList<Trip>()
        readableDatabase.rawQuery(
            "SELECT id,start,end,dist,moving,maxs FROM trips WHERE end>0 ORDER BY start DESC", null
        ).use {
            while (it.moveToNext()) {
                out += Trip(it.getLong(0), it.getLong(1), it.getLong(2), it.getDouble(3), it.getLong(4), it.getDouble(5).toFloat())
            }
        }
        return out
    }

    /** Suma dystansu zapisanych tras od podanej chwili, bez trasy o id exceptId. */
    fun dayTotal(since: Long, exceptId: Long): Double =
        readableDatabase.rawQuery("SELECT COALESCE(SUM(dist),0) FROM trips WHERE end>0 AND start>=? AND id<>?",
            arrayOf(since.toString(), exceptId.toString())).use { if (it.moveToFirst()) it.getDouble(0) else 0.0 }

    fun points(id: Long): List<Pt> {
        val out = ArrayList<Pt>()
        readableDatabase.rawQuery(
            "SELECT t,lat,lon,alt,spd FROM pts WHERE trip=? ORDER BY t", arrayOf(id.toString())
        ).use {
            while (it.moveToNext()) {
                out += Pt(it.getLong(0), it.getDouble(1), it.getDouble(2), it.getDouble(3), it.getDouble(4).toFloat())
            }
        }
        return out
    }

    /** Przejazdy przerwane (np. wyłączenie zasilania): domyka je na podstawie zapisanych punktów. */
    fun repairOrphans() {
        val ids = ArrayList<Long>()
        readableDatabase.rawQuery("SELECT id FROM trips WHERE end=0", null).use {
            while (it.moveToNext()) ids += it.getLong(0)
        }
        for (id in ids) {
            val pts = points(id)
            if (pts.size < 2) { delete(id); continue }
            var d = 0.0
            var mv = 0L
            var mx = 0f
            val r = FloatArray(1)
            for (i in 1 until pts.size) {
                Location.distanceBetween(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon, r)
                if (pts[i].spd > 0.6f && r[0] < 300f) {
                    d += r[0]
                    mv += (pts[i].t - pts[i - 1].t).coerceIn(0L, 5000L)
                }
                if (pts[i].spd > mx) mx = pts[i].spd
            }
            if (d < 300.0) delete(id) else finish(id, pts.last().t, d, mv, mx)
        }
    }
}

class TripExtra(val gain: Double, val loss: Double, val minAlt: Double, val maxAlt: Double, val stops: Int, val stoppedMs: Long)

object TripStats {
    fun of(pts: List<Pt>): TripExtra {
        val n = pts.size
        var gain = 0.0
        var loss = 0.0
        var mn = Double.MAX_VALUE
        var mx = -Double.MAX_VALUE
        if (n > 0 && pts.any { it.alt != 0.0 }) {
            var ref = Double.NaN
            for (i in 0 until n) {
                var sum = 0.0
                var c = 0
                for (k in maxOf(0, i - 2)..minOf(n - 1, i + 2)) { sum += pts[k].alt; c++ }
                val a = sum / c
                if (a < mn) mn = a
                if (a > mx) mx = a
                if (ref.isNaN()) { ref = a; continue }
                if (a - ref >= 3.0) { gain += a - ref; ref = a }
                else if (ref - a >= 3.0) { loss += ref - a; ref = a }
            }
        } else { mn = 0.0; mx = 0.0 }
        var stops = 0
        var stopped = 0L
        var st = -1L
        for (p in pts) {
            if (p.spd < 0.6f) { if (st < 0) st = p.t }
            else if (st >= 0) {
                val d = p.t - st
                if (d >= 60_000L) { stops++; stopped += d }
                st = -1L
            }
        }
        return TripExtra(gain, loss, if (mn == Double.MAX_VALUE) 0.0 else mn, if (mx == -Double.MAX_VALUE) 0.0 else mx, stops, stopped)
    }
}
