package dev.carapps.ambient

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import dev.carapps.ambient.scene.Weather
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Live weather from Open-Meteo (free, no key), refreshed every 20 minutes while the screen is
 * shown. Also asks Open-Meteo's air-quality service for desert dust, so a real khamsin shows
 * as a dust storm. Results are kept for 3 hours, so a short drop in the connection doesn't
 * change the sky.
 *
 * Location: the device's last known location when the app is allowed to read it, otherwise
 * Cairo.
 */
class WeatherFeed(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val onUpdate: (Live?) -> Unit,
) {
    data class Live(val weather: Weather, val tempC: Float, val windKmh: Float, val fetchedAt: Long, val place: String)

    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var busy = false

    private val refresh = object : Runnable {
        override fun run() {
            if (!running) return
            fetch()
            main.postDelayed(this, REFRESH_MS)
        }
    }

    /** The last good reading, if it's recent enough to trust. */
    fun cached(): Live? {
        val at = prefs.getLong("wx_at", 0L)
        if (System.currentTimeMillis() - at > MAX_AGE_MS) return null
        val name = prefs.getString("wx_kind", null) ?: return null
        val kind = runCatching { Weather.valueOf(name) }.getOrNull() ?: return null
        return Live(kind, prefs.getFloat("wx_temp", Float.NaN), prefs.getFloat("wx_wind", 10f), at, prefs.getString("wx_place", "") ?: "")
    }

    fun start() {
        if (running) return
        running = true
        onUpdate(cached())
        val age = System.currentTimeMillis() - prefs.getLong("wx_at", 0L)
        main.postDelayed(refresh, if (age > REFRESH_MS) 1500L else REFRESH_MS - age)
    }

    fun stop() {
        running = false
        main.removeCallbacks(refresh)
    }

    /** Fetch now, e.g. after the user turned live weather on. */
    fun refreshNow() {
        main.removeCallbacks(refresh)
        if (running) main.post(refresh)
    }

    private fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun fetch() {
        if (busy || !online()) return
        busy = true
        val (lat, lon, place) = location()
        thread(name = "weather", isDaemon = true) {
            val result = runCatching {
                val q = String.format(Locale.US, "latitude=%.3f&longitude=%.3f", lat, lon)
                val wx = JSONObject(get("https://api.open-meteo.com/v1/forecast?$q&current=temperature_2m,weather_code,cloud_cover,wind_speed_10m"))
                    .getJSONObject("current")
                var kind = Weather.fromWmo(wx.optInt("weather_code", 0), wx.optInt("cloud_cover", -1))
                // Dust: above ~150 µg/m³ the sky over Cairo turns orange.
                val dust = runCatching {
                    JSONObject(get("https://air-quality-api.open-meteo.com/v1/air-quality?$q&current=dust"))
                        .getJSONObject("current").optDouble("dust", 0.0)
                }.getOrDefault(0.0)
                if (dust > 150 && !kind.wet && kind != Weather.SNOW) kind = Weather.DUST
                Live(kind, wx.optDouble("temperature_2m", Double.NaN).toFloat(), wx.optDouble("wind_speed_10m", 10.0).toFloat(), System.currentTimeMillis(), place)
            }.getOrNull()
            main.post {
                busy = false
                if (result != null) {
                    prefs.edit()
                        .putLong("wx_at", result.fetchedAt)
                        .putString("wx_kind", result.weather.name)
                        .putFloat("wx_temp", result.tempC)
                        .putFloat("wx_wind", result.windKmh)
                        .putString("wx_place", result.place)
                        .apply()
                    if (running) onUpdate(result)
                }
            }
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "CarAmbient")
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun location(): Triple<Double, Double, String> {
        val lm = context.getSystemService(LocationManager::class.java)
        val allowed = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (lm != null && allowed) {
            var best: Location? = null
            for (p in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
                val l = try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } ?: continue
                if (best == null || l.time > best.time) best = l
            }
            best?.let { return Triple(it.latitude, it.longitude, "here") }
        }
        return Triple(CAIRO_LAT, CAIRO_LON, "Cairo")
    }

    companion object {
        const val REFRESH_MS = 20 * 60 * 1000L
        const val MAX_AGE_MS = 3 * 60 * 60 * 1000L
        const val CAIRO_LAT = 30.04
        const val CAIRO_LON = 31.24
    }
}
