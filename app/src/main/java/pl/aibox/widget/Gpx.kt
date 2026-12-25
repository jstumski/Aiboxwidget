package pl.aibox.widget

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Gpx {

    fun build(t: Trip, pts: List<Pt>): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val sb = StringBuilder(pts.size * 110 + 400)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"AIBOX widget\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("<trk><name>").append(iso.format(Date(t.start))).append("</name><trkseg>\n")
        for (p in pts) {
            sb.append(
                String.format(
                    Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\"><ele>%.1f</ele><time>%s</time></trkpt>\n",
                    p.lat, p.lon, p.alt, iso.format(Date(p.t))
                )
            )
        }
        sb.append("</trkseg></trk>\n</gpx>\n")
        return sb.toString()
    }

    fun fileName(t: Trip): String =
        "trasa_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(t.start)) + ".gpx"

    fun buildCsv(pts: List<Pt>): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val sb = StringBuilder(pts.size * 60 + 100)
        sb.append("czas,szerokosc,dlugosc,wysokosc_m,predkosc_kmh\n")
        for (p in pts) {
            sb.append(String.format(Locale.US, "%s,%.6f,%.6f,%.1f,%.1f\n", iso.format(Date(p.t)), p.lat, p.lon, p.alt, p.spd * 3.6f))
        }
        return sb.toString()
    }

    /** Zapis do Pobrane/<folder> (Android 10+ bez dodatkowych uprawnień). */
    private fun save(ctx: Context, folder: String, name: String, mime: String, bytes: ByteArray): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + folder)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
            if (uri == null) false
            else {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                true
            }
        } else {
            val dir = File(ctx.getExternalFilesDir(null), folder)
            dir.mkdirs()
            File(dir, name).writeBytes(bytes)
            true
        }
    } catch (_: Exception) {
        false
    }

    fun export(ctx: Context, t: Trip, pts: List<Pt>): Boolean =
        save(ctx, "GPX", fileName(t), "application/gpx+xml", build(t, pts).toByteArray(Charsets.UTF_8))

    fun exportCsv(ctx: Context, t: Trip, pts: List<Pt>): Boolean =
        save(ctx, "GPX", fileName(t).removeSuffix(".gpx") + ".csv", "text/csv", buildCsv(pts).toByteArray(Charsets.UTF_8))

    /** Systemowe okno "Udostępnij" dla pliku (wywołać z wątku UI). */
    fun share(ctx: Context, name: String, mime: String, bytes: ByteArray): Boolean = try {
        val dir = File(ctx.cacheDir, "share")
        dir.mkdirs()
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3_600_000L) it.delete() }
        File(dir, name).writeBytes(bytes)
        val uri = android.net.Uri.parse("content://pl.aibox.widget.share/" + android.net.Uri.encode(name))
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = mime
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            putExtra(android.content.Intent.EXTRA_SUBJECT, name)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(android.content.Intent.createChooser(send, "Udostępnij").addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (_: Exception) {
        false
    }

    fun zipAll(trips: List<Trip>, pts: (Trip) -> List<Pt>): ByteArray {
        val bo = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bo).use { z ->
            for (t in trips) {
                z.putNextEntry(java.util.zip.ZipEntry(fileName(t)))
                z.write(build(t, pts(t)).toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return bo.toByteArray()
    }

    private fun parseTime(s: String): Long? = try {
        java.time.OffsetDateTime.parse(s.trim()).toInstant().toEpochMilli()
    } catch (_: Exception) {
        try { java.time.Instant.parse(s.trim()).toEpochMilli() } catch (_: Exception) { null }
    }

    /** Czyta GPX; zwraca osobną listę punktów dla każdego <trk> (a przy braku <trk> dla <rte>). */
    fun parse(input: java.io.InputStream): List<List<Pt>> {
        val out = ArrayList<List<Pt>>()
        val parser = android.util.Xml.newPullParser()
        parser.setInput(input, null)
        var cur = ArrayList<Pt>()
        var lat = Double.NaN
        var lon = Double.NaN
        var ele = 0.0
        var time: Long? = null
        var inPt = false
        var tag = ""
        var seq = 0L
        var ev = parser.eventType
        while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (ev) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> {
                    tag = parser.name
                    if (tag == "trkpt" || tag == "rtept") {
                        inPt = true
                        lat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: Double.NaN
                        lon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: Double.NaN
                        ele = 0.0
                        time = null
                    }
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> if (inPt) {
                    if (tag == "ele") ele = parser.text.trim().toDoubleOrNull() ?: 0.0
                    else if (tag == "time") time = parseTime(parser.text)
                }
                org.xmlpull.v1.XmlPullParser.END_TAG -> {
                    val n = parser.name
                    if (n == "trkpt" || n == "rtept") {
                        if (!lat.isNaN() && !lon.isNaN()) {
                            val t = time ?: (seq * 2000L)
                            seq++
                            cur.add(Pt(t, lat, lon, ele, 0f))
                        }
                        inPt = false
                    } else if (n == "trk" || n == "rte") {
                        if (cur.size >= 2) out.add(cur)
                        cur = ArrayList()
                    }
                    tag = ""
                }
            }
            ev = parser.next()
        }
        if (cur.size >= 2) out.add(cur)
        return out
    }
}
