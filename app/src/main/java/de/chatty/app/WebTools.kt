package de.chatty.app

import android.text.Html
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Kostenlose Live-Abfragen ohne API-Schlüssel:
 *  - Wetter: Open-Meteo
 *  - Websuche: DuckDuckGo, Rückfall Wikipedia
 *  - Nachrichten: Google News RSS
 *  - Webseite lesen
 */
object WebTools {

    private const val UA = "Mozilla/5.0 (Linux; Android 14; Tablet) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String, timeout: Int = 12000): String {
        var u = url
        var redirects = 0
        while (true) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 10000
            c.readTimeout = timeout
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept-Language", "de-DE,de;q=0.9,en;q=0.8")
            try {
                val code = c.responseCode
                if (code in 301..308 && redirects < 5) {
                    val loc = c.getHeaderField("Location") ?: throw Exception("Weiterleitung ohne Ziel")
                    u = URL(URL(u), loc).toString()
                    redirects++
                    continue
                }
                if (code >= 400) throw Exception("HTTP $code")
                return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                c.disconnect()
            }
        }
    }

    private fun stripHtml(s: String): String =
        Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    /** Führt eine Abfrage aus und gibt kompakten Text für die KI zurück. */
    fun run(a: JSONObject, lang: String): String = try {
        when (a.optString("type")) {
            "weather" -> weather(a.optString("place").ifBlank { Prefs.homeCity }, lang)
            "search" -> search(a.optString("query"), lang)
            "news" -> news(a.optString("query"), lang)
            "read_url" -> readUrl(a.optString("url"))
            else -> "Unbekannte Abfrage."
        }
    } catch (e: Exception) {
        "Die Abfrage ist fehlgeschlagen (${e.message}). Sag dem Nutzer ehrlich, dass die Information gerade nicht abrufbar ist."
    }

    // ------------------------------------------------------------------
    // Wetter
    // ------------------------------------------------------------------

    fun weather(place: String, lang: String): String {
        if (place.isBlank()) return "Kein Ort bekannt. Frage den Nutzer nach seinem Ort und empfiehl, ihn in den Einstellungen unter „Persönlichkeit → Wohnort“ einzutragen."
        val geoLang = if (lang in listOf("de", "en", "tr", "ar", "fr", "es", "it")) lang else "de"
        val name = place.substringBefore(",").trim()
        val geo = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=${enc(name)}&count=5&language=$geoLang&format=json"))
        val results = geo.optJSONArray("results") ?: return "Den Ort „$place“ habe ich nicht gefunden."
        // Wenn ein Land/Region angegeben wurde, passenden Treffer bevorzugen
        val hint = place.substringAfter(",", "").trim().lowercase()
        var r = results.getJSONObject(0)
        if (hint.isNotEmpty()) {
            for (i in 0 until results.length()) {
                val o = results.getJSONObject(i)
                val txt = (o.optString("country") + " " + o.optString("admin1") + " " + o.optString("country_code")).lowercase()
                if (txt.contains(hint)) { r = o; break }
            }
        }
        val lat = r.getDouble("latitude")
        val lon = r.getDouble("longitude")
        val label = listOf(r.optString("name"), r.optString("admin1"), r.optString("country")).filter { it.isNotBlank() }.distinct().joinToString(", ")

        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m,wind_gusts_10m,is_day" +
            "&hourly=temperature_2m,precipitation_probability,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,sunrise,sunset,uv_index_max,wind_speed_10m_max" +
            "&timezone=auto&forecast_days=7&forecast_hours=24"
        val w = JSONObject(get(url))
        val cur = w.getJSONObject("current")
        val sb = StringBuilder()
        sb.append("Wetter für $label (Quelle Open-Meteo).\n")
        sb.append("Jetzt (${cur.optString("time").substringAfter("T")} Ortszeit): ")
        sb.append("${fmt(cur.optDouble("temperature_2m"))} °C, gefühlt ${fmt(cur.optDouble("apparent_temperature"))} °C, ")
        sb.append("${code(cur.optInt("weather_code"))}, Wind ${fmt(cur.optDouble("wind_speed_10m"))} km/h (Böen ${fmt(cur.optDouble("wind_gusts_10m"))}), ")
        sb.append("Luftfeuchte ${cur.optInt("relative_humidity_2m")} %, Niederschlag ${fmt(cur.optDouble("precipitation"))} mm.\n")

        val hourly = w.optJSONObject("hourly")
        if (hourly != null) {
            val t = hourly.getJSONArray("time")
            val temp = hourly.getJSONArray("temperature_2m")
            val pp = hourly.getJSONArray("precipitation_probability")
            val wc = hourly.getJSONArray("weather_code")
            sb.append("Nächste Stunden: ")
            var i = 0
            while (i < t.length()) {
                sb.append("${t.getString(i).substringAfter("T")} ${fmt(temp.optDouble(i))} °C ${code(wc.optInt(i))} Regen ${pp.optInt(i)} %; ")
                i += 3
            }
            sb.append("\n")
        }

        val d = w.getJSONObject("daily")
        val days = d.getJSONArray("time")
        val inFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val outFmt = SimpleDateFormat("EEEE d.M.", Locale.GERMANY)
        sb.append("Vorhersage:\n")
        for (i in 0 until days.length()) {
            val day = try { outFmt.format(inFmt.parse(days.getString(i))!!) } catch (_: Exception) { days.getString(i) }
            sb.append("- $day: ${code(d.getJSONArray("weather_code").optInt(i))}, ")
            sb.append("${fmt(d.getJSONArray("temperature_2m_min").optDouble(i))} bis ${fmt(d.getJSONArray("temperature_2m_max").optDouble(i))} °C, ")
            sb.append("Regenwahrscheinlichkeit ${d.getJSONArray("precipitation_probability_max").optInt(i)} %, ")
            sb.append("Niederschlag ${fmt(d.getJSONArray("precipitation_sum").optDouble(i))} mm, ")
            sb.append("Wind bis ${fmt(d.getJSONArray("wind_speed_10m_max").optDouble(i))} km/h, ")
            sb.append("UV ${fmt(d.getJSONArray("uv_index_max").optDouble(i))}, ")
            sb.append("Sonne ${d.getJSONArray("sunrise").optString(i).substringAfter("T")}–${d.getJSONArray("sunset").optString(i).substringAfter("T")}\n")
        }
        return sb.toString()
    }

    private fun fmt(v: Double): String = if (v.isNaN()) "?" else String.format(Locale.GERMANY, "%.0f", v)

    private fun code(c: Int): String = when (c) {
        0 -> "klar"
        1 -> "überwiegend klar"
        2 -> "teilweise bewölkt"
        3 -> "bedeckt"
        45, 48 -> "Nebel"
        51, 53, 55 -> "Nieselregen"
        56, 57 -> "gefrierender Nieselregen"
        61 -> "leichter Regen"
        63 -> "Regen"
        65 -> "starker Regen"
        66, 67 -> "gefrierender Regen"
        71 -> "leichter Schneefall"
        73 -> "Schneefall"
        75 -> "starker Schneefall"
        77 -> "Schneegriesel"
        80 -> "leichte Regenschauer"
        81 -> "Regenschauer"
        82 -> "heftige Regenschauer"
        85, 86 -> "Schneeschauer"
        95 -> "Gewitter"
        96, 99 -> "Gewitter mit Hagel"
        else -> "Wettercode $c"
    }

    // ------------------------------------------------------------------
    // Websuche
    // ------------------------------------------------------------------

    fun search(query: String, lang: String): String {
        if (query.isBlank()) return "Leere Suchanfrage."
        val sb = StringBuilder("Suchergebnisse für „$query“:\n")
        var found = 0
        try {
            val region = when (lang) { "de" -> "de-de"; "tr" -> "tr-tr"; "ar" -> "xa-ar"; "en" -> "us-en"; else -> "wt-wt" }
            val html = get("https://html.duckduckgo.com/html/?q=${enc(query)}&kl=$region")
            val blocks = html.split("class=\"result__body").drop(1)
            for (b in blocks) {
                if (found >= 6) break
                val title = Regex("class=\"result__a\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)?.let { stripHtml(it) } ?: continue
                val snippet = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)?.let { stripHtml(it) } ?: ""
                var link = Regex("class=\"result__a\" href=\"([^\"]+)\"").find(b)?.groupValues?.get(1) ?: ""
                Regex("uddg=([^&]+)").find(link)?.let { link = java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") }
                if (link.contains("duckduckgo.com/y.js")) continue // Werbung
                found++
                sb.append("$found. $title – $snippet [$link]\n")
            }
        } catch (_: Exception) {
        }
        if (found < 2) {
            val wl = if (lang in listOf("de", "en", "tr", "ar")) lang else "de"
            try {
                sb.append(wikipedia(query, wl))
                found++
            } catch (_: Exception) {
            }
        }
        if (found == 0) return "Die Suche hat nichts ergeben."
        sb.append("\nWenn die Ausschnitte nicht reichen, kannst du eine der Seiten mit read_url lesen.")
        return sb.toString()
    }

    private fun wikipedia(query: String, lang: String): String {
        val s = JSONObject(get("https://$lang.wikipedia.org/w/api.php?action=query&list=search&srsearch=${enc(query)}&format=json&srlimit=3&utf8=1"))
        val hits = s.getJSONObject("query").getJSONArray("search")
        if (hits.length() == 0) return ""
        val title = hits.getJSONObject(0).getString("title")
        val e = JSONObject(get("https://$lang.wikipedia.org/w/api.php?action=query&prop=extracts&exintro=1&explaintext=1&redirects=1&format=json&titles=${enc(title)}"))
        val pages = e.getJSONObject("query").getJSONObject("pages")
        val page = pages.getJSONObject(pages.keys().next())
        return "Wikipedia „$title“: " + page.optString("extract").take(1500) + "\n"
    }

    // ------------------------------------------------------------------
    // Nachrichten
    // ------------------------------------------------------------------

    fun news(query: String, lang: String): String {
        val (hl, gl) = when (lang) {
            "en" -> "en-US" to "US"
            "tr" -> "tr" to "TR"
            "ar" -> "ar" to "EG"
            else -> "de" to "DE"
        }
        val ceid = "$gl:${hl.substringBefore("-")}"
        val url = if (query.isBlank()) "https://news.google.com/rss?hl=$hl&gl=$gl&ceid=$ceid"
        else "https://news.google.com/rss/search?q=${enc(query)}&hl=$hl&gl=$gl&ceid=$ceid"
        val xml = get(url)
        val items = xml.split("<item>").drop(1).take(10)
        if (items.isEmpty()) return "Keine aktuellen Nachrichten gefunden."
        val sb = StringBuilder(if (query.isBlank()) "Aktuelle Schlagzeilen (Google News):\n" else "Aktuelle Nachrichten zu „$query“ (Google News):\n")
        items.forEachIndexed { i, it ->
            val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(it)?.groupValues?.get(1)?.let { t -> stripHtml(t.replace("<![CDATA[", "").replace("]]>", "")) } ?: return@forEachIndexed
            val date = Regex("<pubDate>(.*?)</pubDate>").find(it)?.groupValues?.get(1) ?: ""
            sb.append("${i + 1}. $title ($date)\n")
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------
    // Webseite lesen
    // ------------------------------------------------------------------

    fun readUrl(url: String): String {
        if (!url.startsWith("http")) return "Ungültige Adresse."
        var html = get(url, 15000)
        html = html.replace(Regex("(?is)<(script|style|noscript|svg|nav|footer|header)[^>]*>.*?</\\1>"), " ")
        val text = stripHtml(html)
        return "Inhalt von $url (gekürzt):\n" + text.take(5000)
    }
}
