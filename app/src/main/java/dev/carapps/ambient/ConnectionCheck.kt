package dev.carapps.ambient

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import dev.carapps.ambient.scene.Weather
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The "Check internet and data" button: tests the connection and asks both data services
 * right now, then reports exactly what came back, so a wrong sky can be traced to its cause.
 */
object ConnectionCheck {

    fun run(context: Context, lat: Double, lon: Double, place: String, onLine: (String) -> Unit, onDone: () -> Unit) {
        val main = Handler(Looper.getMainLooper())
        fun say(s: String) = main.post { onLine(s) }
        say("Android says: " + network(context))
        thread(name = "check", isDaemon = true) {
            // 1. Plain internet.
            say(step("Internet") { probe("http://connectivitycheck.gstatic.com/generate_204").let { "OK ($it)" } })
            say(step("Secure internet") { probe("https://www.google.com/generate_204").let { "OK ($it)" } })

            val q = String.format(Locale.US, "latitude=%.2f&longitude=%.2f", lat, lon)
            say("Location used: $place (" + String.format(Locale.US, "%.3f, %.3f", lat, lon) + ")")

            // 2. Weather, exactly as the app asks for it.
            say(step("Weather") {
                val (body, how) = fetch("api.open-meteo.com/v1/forecast?$q&current=temperature_2m,weather_code,cloud_cover,wind_speed_10m&timezone=auto")
                val c = JSONObject(body).getJSONObject("current")
                val code = c.optInt("weather_code", -1)
                val cloud = c.optInt("cloud_cover", -1)
                val kind = Weather.fromWmo(code, cloud)
                "OK over $how. Code $code, clouds $cloud%, ${c.optDouble("temperature_2m")}°, wind ${c.optDouble("wind_speed_10m")} km/h, " +
                    "measured ${c.optString("time")}. The scene would show: ${kind.label}"
            })
            say(step("Dust") {
                val (body, how) = fetch("air-quality-api.open-meteo.com/v1/air-quality?$q&current=dust")
                val d = JSONObject(body).getJSONObject("current").optDouble("dust", 0.0)
                "OK over $how. $d µg/m³" + if (d > 150) " (dust storm)" else ""
            })

            // 3. Prayer times for today.
            say(step("Prayer times") {
                val now = Calendar.getInstance()
                val date = String.format(Locale.US, "%02d-%02d-%04d", now.get(Calendar.DAY_OF_MONTH), now.get(Calendar.MONTH) + 1, now.get(Calendar.YEAR))
                val (body, how) = fetch("api.aladhan.com/v1/timings/$date?$q&method=5")
                val t = JSONObject(body).getJSONObject("data").getJSONObject("timings")
                "OK over $how. " + PrayerTimes.NAMES.joinToString(", ") { "$it ${t.getString(it).take(5)}" }
            })
            main.post(onDone)
        }
    }

    private fun network(context: Context): String {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return "unknown"
        val n = cm.activeNetwork ?: return "no network"
        val caps = cm.getNetworkCapabilities(n) ?: return "a network with no details"
        val kind = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "a network"
        }
        val ok = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return "$kind" + if (ok) ", internet confirmed" else ", internet not confirmed"
    }

    private inline fun step(name: String, block: () -> String): String {
        val t0 = System.currentTimeMillis()
        return try {
            val r = block()
            "✓ $name: $r  [${System.currentTimeMillis() - t0} ms]"
        } catch (e: Throwable) {
            "✗ $name: ${e.javaClass.simpleName}" + (e.message?.let { " (${it.take(90)})" } ?: "") + "  [${System.currentTimeMillis() - t0} ms]"
        }
    }

    private fun probe(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 6000
        try { return "HTTP ${c.responseCode}" } finally { c.disconnect() }
    }

    /** HTTPS first, then plain HTTP, like the app. Returns the body and which one worked. */
    private fun fetch(hostAndPath: String): Pair<String, String> = try {
        get("https://$hostAndPath") to "HTTPS"
    } catch (e: Exception) {
        try { get("http://$hostAndPath") to "HTTP (HTTPS failed: ${e.javaClass.simpleName})" } catch (_: Exception) { throw e }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "CarAmbient")
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
