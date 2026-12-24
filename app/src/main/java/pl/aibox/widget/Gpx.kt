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

    /** Zapis do Pobrane/GPX (Android 10+ bez dodatkowych uprawnień). */
    fun export(ctx: Context, t: Trip, pts: List<Pt>): Boolean = try {
        val bytes = build(t, pts).toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName(t))
                put(MediaStore.MediaColumns.MIME_TYPE, "application/gpx+xml")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GPX")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
            if (uri == null) false
            else {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                true
            }
        } else {
            val dir = File(ctx.getExternalFilesDir(null), "GPX")
            dir.mkdirs()
            File(dir, fileName(t)).writeBytes(bytes)
            true
        }
    } catch (_: Exception) {
        false
    }
}
