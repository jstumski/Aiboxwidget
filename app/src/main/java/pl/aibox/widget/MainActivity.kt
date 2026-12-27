package pl.aibox.widget

import android.Manifest
import android.app.Activity
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import pl.aibox.widget.ui.AddressCard
import pl.aibox.widget.ui.Palette
import pl.aibox.widget.ui.Themes
import pl.aibox.widget.ui.PlayerCard
import pl.aibox.widget.ui.TripCard
import pl.aibox.widget.ui.ClockWeatherCard
import java.util.concurrent.Executors

class MainActivity : Activity(), LocationListener {

    private companion object {
        const val WEATHER_TTL = 10 * 60_000L
        const val WEATHER_DIST = 5_000f
        const val ADDR_TTL = 5 * 60_000L
        const val ADDR_DIST = 20f
        const val ADDR_MIN_GAP = 1_500L
    }

    private lateinit var weatherCard: ClockWeatherCard
    private lateinit var addressCard: AddressCard
    private lateinit var bridge: MediaBridge
    private lateinit var root: LinearLayout
    private lateinit var cards: Map<String, View>
    private val order get() = Modules.order
    private val enabled get() = Modules.enabled
    private val weights get() = Modules.weights
    private lateinit var prefs: SharedPreferences

    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val lm by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }

    private var lastFix: Location? = null
    private var weatherLoc: Location? = null
    private var weatherAt = 0L
    private var weatherBusy = false
    private var addrLoc: Location? = null
    private var addrAt = 0L
    private var addrBusy = false
    private var hasAddress = false
    private var gAlt: Double? = null
    private var gUsed = 0
    private var gTotal = 0
    private var gnssOn = false

    @Suppress("DEPRECATION")
    private val gnss = object : android.location.GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: android.location.GnssStatus) {
            var u = 0
            for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) u++
            gUsed = u
            gTotal = status.satelliteCount
        }
    }
    private var weatherNext = 0L
    private var lastCity = ""
    private var addrNext = 0L

    private var tripIdle = false

    private fun adaptTrip() {
        val idle = !TripState.active && TripState.lastDist <= 0.0
        val tc = cards["trip"] ?: return
        if (idle == tripIdle || tc.parent == null) return
        tripIdle = idle
        val lp = tc.layoutParams as? LinearLayout.LayoutParams ?: return
        lp.weight = if (idle) 0.07f else Modules.effective("trip")
        tc.layoutParams = lp
    }

    private val tick = object : Runnable {
        override fun run() {
            adaptTrip()
            update()
            ui.postDelayed(this, 20_000L)
        }
    }
    private val noFix = Runnable {
        if (!hasAddress) addressCard.show("Brak sygnału GPS", "Sprawdź lokalizację")
    }

    private var appliedScale = 100

    override fun attachBaseContext(base: android.content.Context) {
        val pct = base.getSharedPreferences("cache", android.content.Context.MODE_PRIVATE).getInt("ui_scale", 100).coerceIn(50, 130)
        appliedScale = pct
        if (pct == 100) {
            super.attachBaseContext(base)
            return
        }
        val cfg = android.content.res.Configuration(base.resources.configuration)
        cfg.densityDpi = (cfg.densityDpi * pct / 100f).toInt().coerceAtLeast(60)
        super.attachBaseContext(base.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.load(this)
        prefs = getSharedPreferences("cache", MODE_PRIVATE)

        weatherCard = ClockWeatherCard(this)
        weatherCard.onRefresh = { weatherLoc = null; addrLoc = null; update() }
        addressCard = AddressCard(this)

        val gap = (6 * resources.displayMetrics.density).toInt()
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(gap, gap, gap, gap)
        }
        val playerCard = PlayerCard(this)
        bridge = MediaBridge(this, playerCard)
        val tripCard = TripCard(this)
        tripCard.onOpen = { startActivity(android.content.Intent(this, TripsActivity::class.java)) }
        tripCard.onLongPress = { openSettings() }
        cards = mapOf("clock" to weatherCard, "address" to addressCard, "trip" to tripCard, "player" to playerCard)
        weatherCard.onLongPress = { openSettings() }
        addressCard.onLongPress = { openSettings() }
        playerCard.onLongPress = { openSettings() }
        loadModules()
        setContentView(root)
        layoutModules()
        applyTheme()
        loadCache()
    }

    private fun loadModules() {
        Modules.load(prefs)
    }

    private fun layoutModules() {
        val gap = (6 * resources.displayMetrics.density).toInt()
        root.removeAllViews()
        for (id in order) {
            if (id !in enabled) continue
            root.addView(cards.getValue(id), LinearLayout.LayoutParams(-1, 0, Modules.effective(id)).apply {
                topMargin = gap / 2
                bottomMargin = gap / 2
            })
        }
        tripIdle = false
        adaptTrip()
        root.requestLayout()
    }

    private fun openSettings() {
        startActivity(android.content.Intent(this, SettingsActivity::class.java))
    }

    private fun applyTheme() {
        val t = Themes.current
        window.setBackgroundDrawable(ColorDrawable(t.bgTop))
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(t.bgTop, t.bgBot))
        for (i in 0 until root.childCount) root.getChildAt(i).invalidate()
    }

    private fun loadCache() {
        weatherCard.setCity(prefs.getString("wcity", "") ?: "")
        if (prefs.contains("t")) {
            weatherCard.show(
                WeatherData(
                    prefs.getInt("t", 0), prefs.getInt("c", 3), prefs.getBoolean("d", true),
                    prefs.getInt("f", prefs.getInt("t", 0)), prefs.getInt("w", 0),
                    prefs.getInt("hi", prefs.getInt("t", 0)), prefs.getInt("lo", prefs.getInt("t", 0)),
                    prefs.getLong("ts", 0L)
                )
            )
        }
        prefs.getString("street", null)?.let {
            val cc = prefs.getString("city", "") ?: ""
            addressCard.show(it, if (cc.isNotEmpty() && it.startsWith(cc, ignoreCase = true)) "" else cc)
            hasAddress = true
        }
    }

    override fun onStart() {
        super.onStart()
        if (prefs.getInt("ui_scale", 100).coerceIn(50, 130) != appliedScale) {
            recreate()
            return
        }
        Themes.load(this)
        Modules.load(prefs)
        layoutModules()
        applyTheme()
        if (!prefs.getBoolean("logger", true)) LoggerService.stop(this)
        bridge.start()
        startLocation()
        ui.removeCallbacks(tick)
        ui.post(tick)
        ui.removeCallbacks(noFix)
        ui.postDelayed(noFix, 30_000L)
    }

    override fun onStop() {
        super.onStop()
        bridge.stop()
        ui.removeCallbacks(tick)
        ui.removeCallbacks(noFix)
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        if (gnssOn) {
            try { lm.unregisterGnssStatusCallback(gnss) } catch (_: Exception) {}
            gnssOn = false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bridge.destroy()
        io.shutdown()
    }

    private fun startLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                if (android.os.Build.VERSION.SDK_INT >= 33)
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
                else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 1
            )
            return
        }
        if (prefs.getBoolean("logger", true)) LoggerService.start(this)
        if (!gnssOn) {
            try {
                @Suppress("DEPRECATION")
                lm.registerGnssStatusCallback(gnss, ui)
                gnssOn = true
            } catch (_: Exception) {}
        }
        try {
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (lm.isProviderEnabled(p)) {
                    if (p == LocationManager.GPS_PROVIDER) lm.requestLocationUpdates(p, 1_000L, 3f, this)
                    else lm.requestLocationUpdates(p, 5_000L, 10f, this)
                    lm.getLastKnownLocation(p)?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000L }?.let { onLocationChanged(it) }
                }
            }
        } catch (_: SecurityException) {}
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) {
            startLocation()
        } else {
            ui.removeCallbacks(noFix)
            if (!hasAddress) addressCard.show("Brak zgody na lokalizację", "Włącz w ustawieniach")
        }
    }

    override fun onLocationChanged(loc: Location) {
        adaptTrip()
        if (loc.hasBearing() && loc.hasSpeed() && loc.speed > 1.5f) addressCard.setBearing(loc.bearing)
        val lf = lastFix
        // słaby fix z sieci nie nadpisuje świeżego GPS-u
        if (lf != null && loc.provider == LocationManager.NETWORK_PROVIDER &&
            lf.provider == LocationManager.GPS_PROVIDER &&
            System.currentTimeMillis() - lf.time < 20_000L
        ) return
        lastFix = Location(loc)
        if (loc.provider == LocationManager.GPS_PROVIDER && loc.hasAltitude()) {
            gAlt = loc.altitude
            weatherCard.setAlt(gAlt)
        }
        ui.removeCallbacks(noFix)
        update()
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) { startLocation() }
    override fun onProviderDisabled(provider: String) {}

    private fun update() {
        val loc = lastFix ?: return
        val now = SystemClock.elapsedRealtime()

        val wl = weatherLoc
        if (!weatherBusy && now >= weatherNext && (wl == null || loc.distanceTo(wl) > WEATHER_DIST || now - weatherAt > WEATHER_TTL)) {
            fetchWeather(loc, now)
        }
        val al = addrLoc
        if (!addrBusy && now >= addrNext && (al == null ||
                (loc.distanceTo(al) > ADDR_DIST && now - addrAt > ADDR_MIN_GAP) ||
                now - addrAt > ADDR_TTL)
        ) {
            fetchAddress(loc, now)
        }
    }

    private fun fetchWeather(loc: Location, stamp: Long) {
        weatherBusy = true
        weatherNext = stamp + 30_000L
        io.execute {
            val r = runCatching { Api.weather(loc.latitude, loc.longitude) }
            ui.post {
                weatherBusy = false
                r.onSuccess { w ->
                    weatherLoc = loc
                    weatherAt = stamp
                    weatherNext = 0L
                    weatherCard.show(w)
                    prefs.edit().putInt("t", w.temp).putInt("c", w.code).putBoolean("d", w.isDay)
                        .putInt("f", w.feels).putInt("w", w.wind)
                        .putInt("hi", w.hi).putInt("lo", w.lo).putLong("ts", w.at).apply()
                }.onFailure { weatherCard.showError("Brak danych") }
            }
        }
    }

    private fun fetchAddress(loc: Location, stamp: Long) {
        addrBusy = true
        addrNext = stamp + 1_500L
        io.execute {
            val r = runCatching { Api.address(this, loc.latitude, loc.longitude) }
            ui.post {
                addrBusy = false
                r.onSuccess { a ->
                    addrLoc = loc
                    addrAt = stamp
                    hasAddress = true
                    val st = if (Regex("^\\d+[\\p{L}/\\d]*$").matches(a.street.trim()) && (a.city.isNotEmpty() || lastCity.isNotEmpty())) (a.city.ifEmpty { lastCity }) + " " + a.street.trim() else a.street
                    addressCard.show(st, if (a.city.isNotEmpty() && a.street.startsWith(a.city, ignoreCase = true)) "" else a.city)
                    val wc = a.city.ifEmpty { a.street }
                    weatherCard.setCity(wc)
                    if (lastCity.isNotEmpty() && wc != lastCity) {
                        // nowa miejscowość: odśwież też pogodę, żeby nazwa i temperatura były z tego samego miejsca
                        weatherLoc = null
                        weatherNext = 0L
                    }
                    lastCity = wc
                    prefs.edit().putString("street", a.street).putString("city", a.city)
                        .putString("wcity", wc).apply()
                }                .onFailure { addrNext = SystemClock.elapsedRealtime() + 10_000L }
            }
        }
    }
}
