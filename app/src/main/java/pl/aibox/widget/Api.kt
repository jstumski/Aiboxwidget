package pl.aibox.widget

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

data class WeatherData(
    val temp: Int, val code: Int, val isDay: Boolean,
    val feels: Int = temp, val wind: Int = 0,
    val hi: Int = temp, val lo: Int = temp,
    val at: Long = System.currentTimeMillis()
)
data class AddressData(val street: String, val city: String)

object Api {

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 3_000
        c.readTimeout = 3_000
        c.setRequestProperty("User-Agent", "AiboxWidget/1.0 (Android)")
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    private fun f(v: Double) = String.format(Locale.US, "%.5f", v)

    fun weather(lat: Double, lon: Double): WeatherData {
        val j = JSONObject(
            get(
                "https://api.open-meteo.com/v1/forecast?latitude=${f(lat)}&longitude=${f(lon)}" +
                    "&current=temperature_2m,apparent_temperature,wind_speed_10m,weather_code,is_day" +
                    "&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto"
            )
        )
        val cur = j.getJSONObject("current")
        val t = cur.getDouble("temperature_2m")
        val daily = j.optJSONObject("daily")
        val hi = daily?.optJSONArray("temperature_2m_max")?.optDouble(0, t) ?: t
        val lo = daily?.optJSONArray("temperature_2m_min")?.optDouble(0, t) ?: t
        return WeatherData(
            t.roundToInt(),
            cur.getInt("weather_code"),
            cur.optInt("is_day", 1) == 1,
            cur.optDouble("apparent_temperature", t).roundToInt(),
            cur.optDouble("wind_speed_10m", 0.0).roundToInt(),
            hi.roundToInt(),
            lo.roundToInt()
        )
    }

    /** Najpierw Geocoder systemowy (backend Google), a gdy go nie ma lub zawiedzie, Nominatim. */
    @Suppress("DEPRECATION")
    fun address(ctx: android.content.Context, lat: Double, lon: Double): AddressData {
        try {
            if (android.location.Geocoder.isPresent()) {
                val list = android.location.Geocoder(ctx, Locale("pl", "PL")).getFromLocation(lat, lon, 5).orEmpty()
                val first = list.firstOrNull()
                // rondo, most, wiadukt itp. w pierwszych wynikach: pokaż samą nazwę obiektu
                val special = Regex("(?i)\\b(rondo|most|wiadukt|tunel|estakada|węzeł|skrzyżowanie)\\b")
                for (r in list.take(2)) {
                    val name = listOf(r.thoroughfare, r.featureName, r.getAddressLine(0)?.substringBefore(","))
                        .firstOrNull { !it.isNullOrBlank() && special.containsMatchIn(it) }
                    if (name != null) {
                        val city = (r.locality ?: r.subAdminArea ?: r.adminArea).orEmpty()
                        return AddressData(name.trim(), city)
                    }
                }
                // preferuj wynik z numerem domu (pierwszy bywa samą ulicą)
                val a = list.firstOrNull { !it.thoroughfare.isNullOrEmpty() && !it.subThoroughfare.isNullOrEmpty() } ?: first
                if (a != null) {
                    val road = a.thoroughfare.orEmpty()
                    var nr = a.subThoroughfare.orEmpty()
                    if (nr.isEmpty() && road.isNotEmpty()) {
                        // numer bywa tylko w pełnej linii adresu: "Ulica 10, 00-001 Miasto"
                        val line = a.getAddressLine(0).orEmpty().substringBefore(",")
                        if (line.startsWith(road)) nr = line.removePrefix(road).trim().takeIf { it.any(Char::isDigit) }.orEmpty()
                    }
                    val city = (a.locality ?: a.subAdminArea ?: a.adminArea).orEmpty()
                    var street = "$road $nr".trim()
                    // wieś bez ulic: sam numer to za mało, pokaż "Miejscowość numer"
                    if (road.isEmpty() && nr.isNotEmpty()) {
                        val place = listOf(a.subLocality, a.locality, city).firstOrNull { !it.isNullOrBlank() }
                            ?: list.firstNotNullOfOrNull { r -> listOf(r.locality, r.subLocality, r.subAdminArea).firstOrNull { !it.isNullOrBlank() } }
                        street = if (place.isNullOrBlank()) nr else "$place $nr"
                    }
                    var cityOut = city
                    if (street.isEmpty()) {
                        street = (a.subLocality ?: a.featureName ?: city).orEmpty()
                        if (street == city) cityOut = ""
                    }
                    if (street.isNotEmpty()) return AddressData(street, cityOut)
                }
            }
        } catch (_: Exception) {}
        return nominatim(lat, lon)
    }

    class CoverHit(val url: String, val artist: String, val track: String)

    private fun clean(s: String): String =
        s.replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
            .replace(Regex("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s.*$"), "")
            .replace(Regex("(?i)\\s*-\\s*(remaster(ed)?|radio edit|single version|mono|stereo|extended|club mix|remix|version|edit).*$"), "")
            .replace(Regex("(?i)\\b(https?://\\S+|www\\.\\S+|\\S+\\.(pl|com|fm|eu|net)\\b)"), " ")
            .replace(Regex("(?i)\\b(nowo[sś][cć]|premiera|hit|live|hd|official (video|audio)|lyrics?|video|audio)\\b"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim(' ', '-', '|', '~', '•', '–', '—', '/', ':')

    private fun norm(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace("ł", "l").filter { it.isLetterOrDigit() && it.code < 128 }

    /**
     * Szuka okładki w iTunes Search (bez klucza). Kolejność wykonawca/tytuł nie ma znaczenia
     * (radia podają raz "Wykonawca - Tytuł", raz "Tytuł - Wykonawca"): wynik jest dopasowany w obie strony,
     * a zwrócone nazwy wykonawcy i utworu są już we właściwej kolejności.
     */
    fun trackCover(x: String, y: String, deep: Boolean = true, cancelled: () -> Boolean = { false }): CoverHit? {
        val a = clean(x)
        val b = clean(y)
        val na = norm(a)
        val nb = norm(b)
        if (na.length < 2 || nb.length < 2) return null
        fun parts(s: String): List<String> =
            (listOf(s) + s.split(Regex("(?i)\\s*(,|&|/|\\bx\\b|\\bi\\b|\\band\\b|\\bfeat\\.?|\\bft\\.?|\\bz\\b)\\s*")))
                .map { norm(it) }.filter { it.length >= 2 }.distinct()
        fun m(p: String, q2: String): Boolean {
            if (p == q2) return true
            val sh = minOf(p.length, q2.length)
            val lo = maxOf(p.length, q2.length)
            return sh >= 4 && sh * 100 / lo >= 55 && (p.contains(q2) || q2.contains(p))
        }
        fun mAny(rs: List<String>, q: List<String>) = rs.any { r -> q.any { m(r, it) } }
        val pa = parts(a)
        val pb = parts(b)
        val steps = if (deep) listOf("PL" to "$a $b", "US" to "$a $b", "PL" to b, "PL" to a) else listOf("PL" to "$a $b", "US" to "$a $b")
        var err: Throwable? = null
        for ((country, term) in steps) {
            if (cancelled()) return null
            try {
                val q = java.net.URLEncoder.encode(term, "UTF-8")
                val arr = JSONObject(get("https://itunes.apple.com/search?term=$q&entity=song&limit=25&country=$country"))
                    .optJSONArray("results") ?: continue
                for (i in 0 until arr.length()) {
                    val r = arr.getJSONObject(i)
                    val ra = parts(r.optString("artistName"))
                    val rt = listOf(norm(clean(r.optString("trackName"))), norm(r.optString("trackName"))).filter { it.length >= 2 }
                    if (ra.isEmpty() || rt.isEmpty()) continue
                    val ok = (mAny(ra, pa) && mAny(rt, pb)) || (mAny(ra, pb) && mAny(rt, pa))
                    if (ok) {
                        val u = r.optString("artworkUrl100")
                        if (u.isNotEmpty()) {
                            return CoverHit(u.replace("100x100bb", "600x600bb"), r.optString("artistName"), clean(r.optString("trackName")).ifEmpty { r.optString("trackName") })
                        }
                    }
                }
            } catch (t: Throwable) {
                err = t
            }
        }
        // zapas: Deezer (bez klucza), gdy iTunes nic nie zwrócił lub nie odpowiada
        val dz = listOf("artist:\"$a\" track:\"$b\"", "artist:\"$b\" track:\"$a\"") + (if (deep) listOf("$a $b") else emptyList())
        for (term in dz) {
            if (cancelled()) return null
            try {
                val q = java.net.URLEncoder.encode(term, "UTF-8")
                val arr = JSONObject(get("https://api.deezer.com/search?q=$q&limit=15")).optJSONArray("data") ?: continue
                for (i in 0 until arr.length()) {
                    val r = arr.getJSONObject(i)
                    val an = r.optJSONObject("artist")?.optString("name") ?: ""
                    val tn = r.optString("title")
                    val ra = parts(an)
                    val rt = listOf(norm(clean(tn)), norm(tn)).filter { it.length >= 2 }
                    if (ra.isEmpty() || rt.isEmpty()) continue
                    val ok = (mAny(ra, pa) && mAny(rt, pb)) || (mAny(ra, pb) && mAny(rt, pa))
                    if (ok) {
                        val al = r.optJSONObject("album")
                        val u = al?.optString("cover_xl").orEmpty().ifEmpty { al?.optString("cover_big").orEmpty() }
                        if (u.isNotEmpty()) return CoverHit(u, an, clean(tn).ifEmpty { tn })
                    }
                }
            } catch (t: Throwable) {
                err = err ?: t
            }
        }
        if (err != null) throw err
        return null
    }

    private fun nominatim(lat: Double, lon: Double): AddressData {
        val j = JSONObject(
            get(
                "https://nominatim.openstreetmap.org/reverse?format=jsonv2&addressdetails=1&zoom=18" +
                    "&accept-language=pl&lat=${f(lat)}&lon=${f(lon)}"
            )
        )
        val a = j.optJSONObject("address") ?: return AddressData(j.optString("display_name"), "")

        fun first(vararg keys: String): String =
            keys.map { a.optString(it, "") }.firstOrNull { it.isNotEmpty() } ?: ""

        val road = first("road", "pedestrian", "footway", "path", "cycleway", "residential")
        val nr = a.optString("house_number", "")
        val city = first("city", "town", "village", "municipality", "suburb", "county")

        var street = "$road $nr".trim()
        if (road.isEmpty() && nr.isNotEmpty()) {
            val place = first("hamlet", "neighbourhood", "suburb", "village").ifEmpty { city }
            street = if (place.isEmpty()) nr else "$place $nr"
        }
        var cityOut = city
        if (street.isEmpty()) {
            street = first("neighbourhood", "suburb", "hamlet").ifEmpty { city }
            if (street == city) cityOut = ""
        }
        if (street.isEmpty()) street = j.optString("display_name")
        return AddressData(street, cityOut)
    }

    fun describe(code: Int): String = when (code) {
        0 -> "Bezchmurnie"
        1 -> "Pogodnie"
        2 -> "Małe zachmurzenie"
        3 -> "Pochmurno"
        45, 48 -> "Mgła"
        51, 53, 55, 56, 57 -> "Mżawka"
        61, 63, 65, 66, 67 -> "Deszcz"
        71, 73, 75, 77 -> "Śnieg"
        80, 81, 82 -> "Przelotny deszcz"
        85, 86 -> "Przelotny śnieg"
        95, 96, 99 -> "Burza"
        else -> "—"
    }
}
