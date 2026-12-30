package pl.aibox.widget

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.media.AudioManager
import android.media.ToneGenerator

/** Rejestrator tras: sam zaczyna przejazd po ruszeniu i kończy po 5 minutach postoju (zapis do GPX). */
class LoggerService : Service(), LocationListener {

    companion object {
        const val CHANNEL = "logger"
        const val START_SPEED = 1.4f   // ok. 5 km/h
        const val MOVE_SPEED = 0.6f    // ok. 2 km/h
        const val STOP_MS = 5 * 60_000L

        fun start(ctx: Context) {
            try {
                val i = Intent(ctx, LoggerService::class.java)
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (_: Exception) {}
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, LoggerService::class.java)) } catch (_: Exception) {}
        }
    }

    private lateinit var db: TripDb
    private val lm by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }
    private val ui = Handler(Looper.getMainLooper())
    private var requesting = false
    private val dbIo = java.util.concurrent.Executors.newSingleThreadExecutor()

    private var tripId = -1L
    private var last: Location? = null
    private var dist = 0.0
    private var moving = 0L
    private var maxs = 0f
    private var startT = 0L
    private var lastMoveT = 0L
    private var fast = 0
    private var lastStored: Location? = null
    private var lastStoreT = 0L
    private var lastBeepT = 0L
    private var lastCkpt = 0L
    private var nextBreak = 0L
    private val sp by lazy { getSharedPreferences("cache", MODE_PRIVATE) }
    private fun startSpeed() = sp.getInt("lg_start_kmh", 5).coerceIn(3, 30) / 3.6f
    private fun stopMs() = sp.getInt("lg_stop_min", 5).coerceIn(1, 30) * 60_000L

    private fun note(text: String) = Notification.Builder(this, CHANNEL)
        .setContentTitle("Rejestrator tras")
        .setContentText(text)
        .setSmallIcon(applicationInfo.icon)
        .setOngoing(true)
        .build()

    private fun beep(tone: Int) {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            tg.startTone(tone, 700)
            ui.postDelayed({ try { tg.release() } catch (_: Exception) {} }, 1200L)
        } catch (_: Exception) {}
    }

    private fun alerts(spd: Float, now: Long) {
        val lim = sp.getInt("lg_limit", 0)
        if (lim > 0 && spd * 3.6f > lim && now - lastBeepT > 20_000L) {
            lastBeepT = now
            beep(ToneGenerator.TONE_PROP_BEEP2)
        }
        val br = sp.getInt("lg_break_min", 0)
        if (br > 0) {
            if (nextBreak <= 0L) nextBreak = br * 60_000L
            if (moving >= nextBreak) {
                nextBreak += br * 60_000L
                beep(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD)
                try {
                    (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                        .notify(1, note("Zrób przerwę: jedziesz od " + fmtDur(moving)))
                } catch (_: Exception) {}
            }
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            if (tripId >= 0 && System.currentTimeMillis() - lastMoveT > stopMs()) finishTrip()
            ui.postDelayed(this, 30_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = TripDb(this)
        dbIo.execute {
            try { db.repairOrphans() } catch (_: Exception) {}
            try {
                db.trips().firstOrNull()?.let {
                    if (TripState.lastDist <= 0.0) { TripState.lastDist = it.dist; TripState.lastMs = it.moving; TripState.lastMax = it.maxs }
                }
            } catch (_: Exception) {}
            try {
                val days = sp.getInt("lg_keep_days", 0)
                if (days > 0) db.deleteOlder(System.currentTimeMillis() - days * 86_400_000L)
            } catch (_: Exception) {}
        }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Rejestrator tras", NotificationManager.IMPORTANCE_LOW))
        val n = note("Nagrywa przejazdy do GPX")
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(1, n)
        } catch (_: Exception) {
            try { startForeground(1, n) } catch (_: Exception) { stopSelf() }
        }
        ui.postDelayed(watchdog, 30_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        requestFixes()
        return START_STICKY
    }

    private fun requestFixes() {
        if (requesting) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, this)
            requesting = true
        } catch (_: Exception) {}
    }

    override fun onLocationChanged(loc: Location) {
        if (loc.hasAccuracy() && loc.accuracy > 40f) return
        val now = System.currentTimeMillis()
        val prev = last
        val spd = when {
            loc.hasSpeed() -> loc.speed
            prev != null && loc.time > prev.time -> prev.distanceTo(loc) / ((loc.time - prev.time) / 1000f)
            else -> 0f
        }
        if (tripId < 0) {
            if (spd > startSpeed()) {
                fast++
                if (fast >= 3) beginTrip(loc, spd, now)
            } else {
                fast = 0
            }
            last = loc
            return
        }
        if (prev != null) {
            val dt = (loc.time - prev.time).coerceIn(0L, 5000L)
            val d = prev.distanceTo(loc)
            if (spd > MOVE_SPEED && d < 300f) {
                dist += d
                moving += dt
            }
        }
        if (spd > MOVE_SPEED) lastMoveT = now
        if (spd > maxs && spd < 90f) maxs = spd
        val ls = lastStored
        val sinceS = now - lastStoreT
        val keep = ls == null || (if (spd > MOVE_SPEED) (ls.distanceTo(loc) >= 5f || sinceS >= 10_000L) else sinceS >= 30_000L)
        if (keep) {
            val pt = point(loc, spd, now)
            val tid = tripId
            dbIo.execute { try { db.addPoint(tid, pt) } catch (_: Exception) {} }
            lastStored = loc
            lastStoreT = now
        }
        if (now - lastCkpt > 15_000L && dist >= 300.0) {
            lastCkpt = now
            val tid = tripId; val d = dist; val mv = moving; val mx = maxs
            val e = now
            dbIo.execute { try { db.finish(tid, e, d, mv, mx) } catch (_: Exception) {} }
        }
        alerts(spd, now)
        TripState.pushSpeed(spd, now, if (loc.hasAltitude()) loc.altitude else Double.NaN)
        TripState.speed = spd
        last = loc
        publish()
    }

    private fun point(loc: Location, spd: Float, now: Long) =
        Pt(now, loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else 0.0, spd)

    private fun beginTrip(loc: Location, spd: Float, now: Long) {
        // krótki postój (śmieci, sklep, wyłączony silnik): kontynuuj poprzednią trasę zamiast liczyć od zera
        val win = sp.getInt("lg_resume_min", 30).coerceIn(0, 240) * 60_000L
        val prevTrip = if (win > 0) try { db.trips().firstOrNull() } catch (_: Exception) { null } else null
        val resume = prevTrip != null && prevTrip.end > 0 && now - prevTrip.end in 0..win
        if (resume && prevTrip != null) {
            tripId = prevTrip.id
            dist = prevTrip.dist
            moving = prevTrip.moving
            maxs = maxOf(prevTrip.maxs, spd)
            startT = prevTrip.start
        } else {
            tripId = db.begin(now)
            dist = 0.0
            moving = 0L
            maxs = spd
            startT = now
        }
        lastMoveT = now
        fast = 0
        nextBreak = 0L
        lastCkpt = now
        lastStored = loc
        lastStoreT = now
        if (!resume) TripState.clearHist()
        val pt0 = point(loc, spd, now)
        val tid0 = tripId
        dbIo.execute { try { db.addPoint(tid0, pt0) } catch (_: Exception) {} }
        TripState.pushSpeed(spd, now, if (loc.hasAltitude()) loc.altitude else Double.NaN)
        publish()
    }

    private fun publish() {
        TripState.active = tripId >= 0
        TripState.curId = tripId
        TripState.dist = dist
        TripState.movingMs = moving
        TripState.maxs = maxs
    }

    private fun finishTrip() {
        val id = tripId
        if (id < 0) return
        tripId = -1L
        TripState.curId = -1L
        TripState.active = false
        TripState.speed = 0f
        val d = dist
        val mv = moving
        val mx = maxs
        val endT = lastMoveT.coerceAtLeast(startT)
        if (d < 300.0) {
            dbIo.execute { try { db.delete(id) } catch (_: Exception) {} }
        } else {
            dbIo.execute {
                try {
                    db.finish(id, endT, d, mv, mx)
                    db.trips().firstOrNull { it.id == id }?.let {
                        val pts = db.points(id)
                        Gpx.export(applicationContext, it, pts)
                        if (sp.getBoolean("lg_csv", false)) Gpx.exportCsv(applicationContext, it, pts)
                    }
                } catch (_: Exception) {}
            }
            TripState.lastDist = d
            TripState.lastMs = mv
            TripState.lastMax = mx
        }
        dist = 0.0
        moving = 0L
        maxs = 0f
    }

    override fun onDestroy() {
        ui.removeCallbacks(watchdog)
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        requesting = false
        finishTrip()
        dbIo.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
}
