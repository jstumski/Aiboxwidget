package pl.aibox.widget

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.view.KeyEvent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import pl.aibox.widget.ui.PlayerCard
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Łączy PlayerCard z dowolną aplikacją audio. Źródła danych, w kolejności:
 * 1. aktywna sesja multimedialna (pełne dane, okładka, sterowanie),
 * 2. powiadomienie odtwarzacza (tytuł, okładka, przyciski z powiadomienia),
 * 3. klasyczne rozgłoszenia "metachanged" (sam tytuł i wykonawca).
 */
class MediaBridge(private val ctx: Context, private val card: PlayerCard) : PlayerCard.Listener {

    private class NoteInfo(val title: String, val text: String, val icon: Bitmap?)

    private class NoteSrc(
        val pkg: String, val title: String, val text: String, val icon: Bitmap?,
        val prev: PendingIntent?, val play: PendingIntent?, val next: PendingIntent?,
        val playing: Boolean, val content: PendingIntent?
    )

    private class Bcast(val artist: String, val track: String, val playing: Boolean)

    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val component = ComponentName(ctx, MediaListenerService::class.java)
    private val msm = ctx.getSystemService(MediaSessionManager::class.java)

    private var controller: MediaController? = null
    private var noteSrc: NoteSrc? = null
    private var bcast: Bcast? = null
    private var started = false
    private var needAccess = false
    private var receiverOn = false
    private var uriKey: String? = null
    private var uriBmp: Bitmap? = null

    private val poll = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 2_000L)
        }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list ?: emptyList()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = render()
        override fun onPlaybackStateChanged(state: PlaybackState?) { refresh() }
        override fun onSessionDestroyed() { ui.post { refresh() } }
    }

    private val bcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, i: Intent) {
            val track = i.getStringExtra("track") ?: i.getStringExtra("title") ?: ""
            val artist = i.getStringExtra("artist") ?: ""
            val playing = if (i.hasExtra("playing")) i.getBooleanExtra("playing", true) else true
            if (track.isNotBlank() || artist.isNotBlank()) {
                bcast = Bcast(artist, track, playing)
                render()
            }
        }
    }

    init { card.listener = this }

    private fun hasAccess(): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            ?: return false
        return flat.split(":").any { ComponentName.unflattenFromString(it)?.packageName == ctx.packageName }
    }

    private fun noAccess() {
        needAccess = true
        card.showMessage("Dotknij, aby nadać dostęp do powiadomień")
    }

    fun start() {
        registerBroadcasts()
        if (!hasAccess()) {
            // bez dostępu działają tylko rozgłoszenia
            needAccess = true
            if (bcast == null) noAccess()
            return
        }
        needAccess = false
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component)
            started = true
        } catch (_: SecurityException) {
            noAccess(); return
        }
        MediaListenerService.onChanged = { ui.post { refresh() } }
        if (MediaListenerService.instance == null) {
            try { NotificationListenerService.requestRebind(component) } catch (_: Exception) {}
        }
        refresh()
        ui.removeCallbacks(poll)
        ui.postDelayed(poll, 2_000L)
    }

    fun stop() {
        ui.removeCallbacks(poll)
        MediaListenerService.onChanged = null
        if (started) {
            try { msm.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
            started = false
        }
        controller?.unregisterCallback(callback)
        controller = null
        if (receiverOn) {
            try { ctx.unregisterReceiver(bcastReceiver) } catch (_: Exception) {}
            receiverOn = false
        }
    }

    fun destroy() {
        stop()
        io.shutdown()
        coverIo.shutdown()
    }

    private fun registerBroadcasts() {
        if (receiverOn) return
        val f = IntentFilter().apply {
            for (a in listOf(
                "com.android.music.metachanged", "com.android.music.playstatechanged",
                "com.android.music.playbackcomplete", "com.android.music.queuechanged",
                "com.htc.music.metachanged", "com.miui.player.metachanged",
                "com.sec.android.app.music.metachanged", "fm.last.android.metachanged"
            )) addAction(a)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(bcastReceiver, f, Context.RECEIVER_EXPORTED)
            } else {
                ctx.registerReceiver(bcastReceiver, f)
            }
            receiverOn = true
        } catch (_: Exception) {}
    }

    private fun refresh() {
        try {
            var list = msm.getActiveSessions(component)
            if (list.isEmpty()) list = notificationSessions()
            pick(list)
        } catch (_: SecurityException) {
            noAccess()
        }
    }

    @Suppress("DEPRECATION")
    private fun notificationSessions(): List<MediaController> {
        val notes = activeNotes()
        return notes.mapNotNull { n ->
            try {
                val tok = n.notification.extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
                if (tok != null) MediaController(ctx, tok) else null
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun activeNotes(): List<StatusBarNotification> {
        val svc = MediaListenerService.instance ?: return emptyList()
        return try { svc.activeNotifications?.toList() ?: emptyList() } catch (_: Exception) { emptyList() }
    }

    private fun isMediaNote(n: StatusBarNotification): Boolean {
        val nt = n.notification
        return nt.category == Notification.CATEGORY_TRANSPORT ||
            nt.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            (nt.extras.getString(Notification.EXTRA_TEMPLATE) ?: "").endsWith("MediaStyle")
    }

    private fun diagnose(): String {
        if (MediaListenerService.instance == null) return ""
        val notes = activeNotes()
        val media = notes.filter { isMediaNote(it) }
        val names = media.map { it.packageName }.distinct().take(6).joinToString(", ")
        return "sesje: 0 · powiadomienia: ${notes.size} · audio: ${media.size}" +
            if (names.isNotEmpty()) " ($names)" else ""
    }

    private fun isPlaying(c: MediaController): Boolean {
        val s = c.playbackState?.state
        return s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
    }

    private fun pick(list: List<MediaController>) {
        val sp = ctx.getSharedPreferences("cache", Context.MODE_PRIVATE)
        if (list.isNotEmpty()) {
            val seen = sp.getStringSet("seen_pkgs", emptySet()) ?: emptySet()
            val now = seen + list.map { it.packageName }
            if (now.size != seen.size) sp.edit().putStringSet("seen_pkgs", now.toSet()).apply()
        }
        val prefPkg = sp.getString("pref_pkg", "") ?: ""
        val c = (if (prefPkg.isNotBlank()) list.firstOrNull { it.packageName == prefPkg } else null)
            ?: list.firstOrNull { isPlaying(it) }
            ?: list.firstOrNull { it.sessionToken == controller?.sessionToken }
            ?: list.firstOrNull()
        if (c?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = c
            c?.registerCallback(callback)
            uriKey = null
            uriBmp = null
        }
        render()
    }

    private fun text(m: MediaMetadata?, vararg keys: String): String {
        if (m == null) return ""
        for (k in keys) {
            val v = m.getString(k)
            if (!v.isNullOrBlank()) return v
        }
        return ""
    }

    private fun render() {
        val c = controller
        if (c == null) {
            renderFallback()
            return
        }
        noteSrc = null
        val m = c.metadata
        val st = c.playbackState

        var title = text(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        var artist = text(
            m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
            MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_ALBUM
        )

        // zbierz wszystkie możliwe źródła obrazu i wybierz pierwsze, które nie jest logo stacji
        val cands = ArrayList<Bitmap?>()
        cands += m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        cands += m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        cands += m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        for (k in listOf(
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
        )) {
            val u = m?.getString(k).orEmpty()
            if (u.isNotBlank()) cands += uriBitmap(u)
        }
        m?.description?.let { d ->
            cands += d.iconBitmap
            d.iconUri?.toString()?.takeIf { it.isNotBlank() }?.let { cands += uriBitmap(it) }
        }
        val real = cands.filterNotNull()
        var bmp: Bitmap? = real.firstOrNull { !looksLikeLogo(it) } ?: real.firstOrNull()
        var srcLabel = if (bmp == null) "" else if (looksLikeLogo(bmp)) "logo stacji" else "aplikacja"

        if (title.isBlank() || artist.isBlank() || bmp == null || looksLikeLogo(bmp)) {
            val note = notificationOf(c.packageName)
            if (note != null) {
                if (title.isBlank()) title = note.title
                if (artist.isBlank()) artist = note.text
                val ni = note.icon
                if (ni != null && (bmp == null || (looksLikeLogo(bmp) && !looksLikeLogo(ni)))) {
                    bmp = ni
                    srcLabel = if (looksLikeLogo(ni)) "logo stacji" else "powiadomienie"
                }
            }
        }
        val origArtist = artist
        val origTitle = title
        val tcv = trackCoverFor(artist, title, bmp)
        if (tcv != null) {
            bmp = tcv.bmp; srcLabel = tcv.source
            title = tcv.track; artist = tcv.artist
        }
        val junk = Regex("^[A-Z0-9]+(_[A-Z0-9]+)+$").matches(title.trim())
        if (junk) { title = "Na antenie"; artist = "" }
        val stationCands = listOf(
            c.queueTitle?.toString().orEmpty(),
            text(m, MediaMetadata.METADATA_KEY_ALBUM),
            text(m, MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION),
            origArtist, origTitle
        )
        val station = pickStation(stationCands, title, artist)
        card.station = station
        if (title.isBlank()) title = appLabel(c.packageName)
        card.coverSource = srcLabel

        val actions = st?.actions ?: 0L
        val skipMask = PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT
        val fb = if ((actions and skipMask) != skipMask) {
            try { notificationSource(c.packageName) } catch (_: Exception) { null }
        } else null
        card.show(
            title, artist, bmp, isPlaying(c),
            (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L || fb?.prev != null,
            (actions and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L || fb?.next != null
        )
    }

    private val uriCache = HashMap<String, Bitmap?>()
    private val uriBusy = HashSet<String>()

    private fun uriBitmap(uri: String): Bitmap? {
        if (uriCache.containsKey(uri)) return uriCache[uri]
        if (uriBusy.add(uri)) {
            io.execute {
                val b = decode(uri)
                ui.post {
                    if (uriCache.size > 20) uriCache.clear()
                    uriCache[uri] = b
                    uriBusy.remove(uri)
                    render()
                }
            }
        }
        return null
    }

    class Cover(val bmp: Bitmap, val artist: String, val track: String, val source: String = "iTunes")

    private class CEntry(val c: Cover?, val until: Long)

    private val covers = HashMap<String, CEntry>()
    private val coverBusy = HashMap<String, Long>()
    private val coverIo = Executors.newFixedThreadPool(2)
    @Volatile private var wantKey = ""
    private val coverStatus = HashMap<String, String>()
    private val coverFails = HashMap<String, Int>()

    /** Czy obraz wygląda na logo stacji: jednolite tło na całym brzegu. */
    private fun looksLikeLogo(b: Bitmap): Boolean = try {
        val pts = ArrayList<Int>()
        for (i in 0..11) {
            val fx = (b.width - 1) * i / 11
            val fy = (b.height - 1) * i / 11
            pts += b.getPixel(fx, 0); pts += b.getPixel(fx, b.height - 1)
            pts += b.getPixel(0, fy); pts += b.getPixel(b.width - 1, fy)
        }
        val r = pts.sumOf { Color.red(it) } / pts.size
        val g = pts.sumOf { Color.green(it) } / pts.size
        val bl = pts.sumOf { Color.blue(it) } / pts.size
        pts.all {
            Math.abs(Color.red(it) - r) < 30 && Math.abs(Color.green(it) - g) < 30 && Math.abs(Color.blue(it) - bl) < 30
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Okładka utworu z iTunes, gdy aplikacja podaje tylko logo stacji (lub nic).
     * Zwraca bitmapę albo null (wtedy zostaje to, co dała aplikacja). Wynik dociąga się w tle.
     */
    /** Kandydaci (wykonawca, tytuł): podział "A - B" na pierwszym i ostatnim myślniku oraz pola wprost. */
    private fun coverPairs(artist: String, title: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        fun split(f: String) {
            val parts = f.split(Regex("\\s+[-–—|•~]\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                out += parts[0] to parts[1]
                if (parts.size > 2) {
                    out += parts[1] to parts[2]
                    out += parts[0] to parts.drop(1).joinToString(" - ")
                    out += parts.dropLast(1).joinToString(" - ") to parts.last()
                }
            }
        }
        // oba pola bywa "A - B" (np. nazwa stacji w jednym, utwór w drugim): sprawdzamy oba
        split(artist)
        split(title)
        if (artist.isNotBlank() && title.isNotBlank()) out += artist.trim() to title.trim()
        return out.filter { it.first.length >= 2 && it.second.length >= 2 }.distinct().take(3)
    }

    private fun trackCoverFor(artist: String, title: String, src: Bitmap?): Cover? {
        val sp = ctx.getSharedPreferences("cache", Context.MODE_PRIVATE)
        if (!sp.getBoolean("itunes", true)) return null
        val first = sp.getBoolean("itunes_first", true)
        if (!first && src != null && !looksLikeLogo(src)) return null
        val pairs = coverPairs(artist, title)
        if (pairs.isEmpty()) return null
        val key = pairs.joinToString("|") { it.first + "~" + it.second }
        wantKey = key
        val now = System.currentTimeMillis()
        covers[key]?.let { if (now < it.until) return it.c }
        val busySince = coverBusy[key]
        if (busySince != null && now - busySince > 8_000L) coverBusy.remove(key)
        if (coverBusy[key] == null) {
            coverBusy[key] = now
            coverStatus[key] = "szukam…"
            coverIo.execute {
                if (wantKey != key) {
                    ui.post { coverBusy.remove(key) }
                    return@execute
                }
                var res: Cover? = null
                var failed = false
                for ((idx, xy) in pairs.withIndex()) {
                    val (x, y) = xy
                    if (wantKey != key) break
                    try {
                        val h = Api.trackCover(x, y, idx == 0) { wantKey != key }
                        if (h != null) {
                            val b = decode(h.url)
                            if (b != null) { res = Cover(b, h.artist, h.track, h.source); break }
                            failed = true
                        }
                    } catch (_: Throwable) {
                        failed = true
                    }
                }
                ui.post {
                    if (covers.size > 15) covers.clear()
                    val t = System.currentTimeMillis()
                    val fc = if (failed) (coverFails[key] ?: 0) + 1 else 0
                    coverFails[key] = fc
                    coverStatus[key] = if (res != null) "ok" else if (failed) "błąd sieci" else "brak w iTunes"
                    covers[key] = CEntry(res, if (res != null) Long.MAX_VALUE else t + (if (failed) minOf(3_000L * fc, 15_000L) else 45_000L))
                    coverBusy.remove(key)
                    render()
                }
            }
        }
        return null
    }

    private fun nrm(x: String) = x.lowercase().filter { it.isLetterOrDigit() }

    /** Nazwa stacji: pierwszy kandydat różny od tytułu i wykonawcy (bez separatora " - ", nie techniczny). */
    private fun pickStation(cands: List<String>, title: String, artist: String): String {
        val t = nrm(title)
        val a = nrm(artist)
        for (x in cands) {
            val v = x.trim()
            if (v.isBlank() || v.contains(" - ") || Regex("^[A-Z0-9]+(_[A-Z0-9]+)+$").matches(v)) continue
            val n = nrm(v)
            if (n.isEmpty() || n == t || n == a) continue
            if (t.contains(n) || a.contains(n) || n.contains(t) && t.isNotEmpty() || n.contains(a) && a.isNotEmpty()) continue
            return v
        }
        return ""
    }

    private fun renderFallback() {
        val ns = notificationSource()
        noteSrc = ns
        if (ns != null) {
            val tc = trackCoverFor(ns.text, ns.title, ns.icon)
            card.coverSource = if (tc != null) tc.source else if (ns.icon == null) "" else if (looksLikeLogo(ns.icon!!)) "logo stacji" else "powiadomienie"
            card.station = if (tc != null) pickStation(listOf(ns.text, ns.title), tc.track, tc.artist) else ""
            card.show(
                tc?.track ?: ns.title.ifBlank { appLabel(ns.pkg) }, tc?.artist ?: ns.text, tc?.bmp ?: ns.icon, ns.playing,
                ns.prev != null, ns.next != null
            )
            return
        }
        val b = bcast
        if (b != null) {
            card.show(b.track.ifBlank { "Odtwarzanie" }, b.artist, null, b.playing, false, false)
            return
        }
        if (needAccess) {
            card.showMessage("Dotknij, aby nadać dostęp do powiadomień")
            return
        }
        card.showMessage(
            if (MediaListenerService.instance == null)
                "Usługa powiadomień nie działa. Wyłącz i włącz dostęp dla AIBOX widget."
            else
                "Brak aktywnej sesji audio\n" + diagnose()
        )
    }

    private fun appLabel(pkg: String): String = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg
    }

    // ---- okładki z URI ----

    private fun loadUri(uri: String) {
        io.execute {
            val b = decode(uri)
            ui.post {
                if (uri == uriKey) {
                    uriBmp = b
                    render()
                }
            }
        }
    }

    private fun decode(uri: String): Bitmap? {
        return try {
            val raw: ByteArray = if (uri.startsWith("http", true)) {
                val c = URL(uri).openConnection() as HttpURLConnection
                c.connectTimeout = 4_000
                c.readTimeout = 4_000
                try { c.inputStream.readBytes() } finally { c.disconnect() }
            } else {
                ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() } ?: return null
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 600) sample *= 2
            BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Exception) {
            null
        }
    }

    // ---- powiadomienia ----

    private fun largeIcon(n: StatusBarNotification): Bitmap? = try {
        n.notification.getLargeIcon()?.loadDrawable(ctx)?.let { toBitmap(it) }
    } catch (_: Exception) {
        null
    }

    private fun notificationOf(pkg: String): NoteInfo? {
        val notes = activeNotes()
        val n = notes.firstOrNull { it.packageName == pkg && isMediaNote(it) }
            ?: notes.firstOrNull { it.packageName == pkg }
            ?: return null
        val ex = n.notification.extras
        return NoteInfo(
            ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            largeIcon(n)
        )
    }

    /** Źródło z samego powiadomienia: dane + przyciski (PendingIntent) rozpoznane po nazwach lub kolejności. */
    private fun notificationSource(pkg: String? = null): NoteSrc? {
        val n = activeNotes().firstOrNull { isMediaNote(it) && (pkg == null || it.packageName == pkg) } ?: return null
        val nt = n.notification
        val ex = nt.extras
        val acts = nt.actions ?: emptyArray()

        var prev: Int? = null
        var play: Int? = null
        var next: Int? = null
        for ((i, a) in acts.withIndex()) {
            val t = a.title?.toString()?.lowercase().orEmpty()
            when {
                Regex("prev|poprzed|back|rewind|wstecz").containsMatchIn(t) -> if (prev == null) prev = i
                Regex("next|nast|skip|forward|dalej").containsMatchIn(t) -> if (next == null) next = i
                Regex("play|pause|odtw|pauz|stop|start|wstrzym").containsMatchIn(t) -> if (play == null) play = i
            }
        }
        if (play == null) {
            val compact = ex.getIntArray(Notification.EXTRA_COMPACT_ACTIONS)?.toList().orEmpty()
            when (compact.size) {
                0 -> if (acts.size == 3) { prev = 0; play = 1; next = 2 } else if (acts.isNotEmpty()) play = 0
                1 -> play = compact[0]
                2 -> { play = compact[0]; next = compact[1] }
                else -> { prev = compact[0]; play = compact[1]; next = compact[2] }
            }
        }
        fun pi(i: Int?): PendingIntent? = if (i != null && i in acts.indices) acts[i].actionIntent else null
        val playTitle = play?.let { acts.getOrNull(it)?.title?.toString()?.lowercase() }.orEmpty()
        val playing = when {
            Regex("pause|pauz|wstrzym|stop").containsMatchIn(playTitle) -> true
            Regex("play|odtw|start").containsMatchIn(playTitle) -> false
            else -> true
        }
        return NoteSrc(
            n.packageName,
            ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_SUB_TEXT))
                ?.toString().orEmpty(),
            largeIcon(n), pi(prev), pi(play), pi(next), playing, nt.contentIntent
        )
    }

    private fun toBitmap(d: Drawable): Bitmap {
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: 256
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: 256
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(b))
        return b
    }

    // ---- sterowanie ----

    private fun send(pi: PendingIntent?) {
        try { pi?.send() } catch (_: Exception) {}
    }

    /** Klawisz multimedialny: najpierw przez sesję aplikacji, potem globalnie przez AudioManager. */
    private fun key(code: Int, viaControls: (MediaController) -> Unit) {
        val c = controller
        // aplikacje bez SKIP w sesji (np. Replaio): użyj przycisków z powiadomienia
        if (c != null && (code == KeyEvent.KEYCODE_MEDIA_NEXT || code == KeyEvent.KEYCODE_MEDIA_PREVIOUS)) {
            val flag = if (code == KeyEvent.KEYCODE_MEDIA_NEXT) PlaybackState.ACTION_SKIP_TO_NEXT
            else PlaybackState.ACTION_SKIP_TO_PREVIOUS
            if (((c.playbackState?.actions ?: 0L) and flag) == 0L) {
                val ns = try { notificationSource(c.packageName) } catch (_: Exception) { null }
                val pi = if (code == KeyEvent.KEYCODE_MEDIA_NEXT) ns?.next else ns?.prev
                if (pi != null) { send(pi); return }
            }
        }
        try {
            if (c != null) {
                val ok = c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)) and
                    c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                if (!ok) viaControls(c)
                return
            }
        } catch (_: Exception) {
            try { c?.let(viaControls) } catch (_: Exception) {}
            return
        }
        val pi = when (code) {
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> noteSrc?.prev
            KeyEvent.KEYCODE_MEDIA_NEXT -> noteSrc?.next
            else -> noteSrc?.play
        }
        if (pi != null) { send(pi); return }
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        } catch (_: Exception) {}
    }

    override fun onPrev() = key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) { it.transportControls.skipToPrevious() }

    override fun onNext() = key(KeyEvent.KEYCODE_MEDIA_NEXT) { it.transportControls.skipToNext() }

    override fun onPlayPause() {
        val c = controller
        if (c == null) {
            key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {}
            return
        }
        try {
            val tc = c.transportControls
            if (isPlaying(c)) {
                val acts = c.playbackState?.actions ?: 0L
                // radio internetowe często ma tylko STOP, bez PAUSE
                if ((acts and PlaybackState.ACTION_PAUSE) == 0L && (acts and PlaybackState.ACTION_STOP) != 0L) tc.stop()
                else tc.pause()
            } else {
                tc.play()
            }
        } catch (_: Exception) {
            key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {}
        }
    }

    /** Dotknięcie tła lub komunikatu: ustawienia dostępu albo otwarcie aplikacji źródłowej. */
    override fun onOpenSource() {
        try {
            if (needAccess && controller == null && noteSrc == null) {
                ctx.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return
            }
            val pkg = controller?.packageName ?: noteSrc?.pkg ?: return
            val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                send(noteSrc?.content)
            }
        } catch (_: Exception) {}
    }
}
