package dev.carapps.ambient

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * The five daily prayer times. Fetched from the internet (aladhan.com, Egyptian General
 * Authority of Survey method) a month at a time and saved, so the car keeps last month's
 * download when it has no internet. With nothing saved yet, the times are calculated here with
 * the same method, which agrees with the published times to a minute or two.
 */
class PrayerTimes(
    private val prefs: SharedPreferences,
    private val location: () -> Triple<Double, Double, String>,
    private val onUpdate: () -> Unit,
) {
    class Prayer(val name: String, val atMs: Long)

    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var busy = false

    var status = ""
        private set

    private val refresh = object : Runnable {
        override fun run() {
            if (!running) return
            fetchIfNeeded()
            main.postDelayed(this, if (failures == 0) 6 * 60 * 60 * 1000L else 10 * 60 * 1000L)
        }
    }
    private var failures = 0

    fun start() {
        if (running) return
        running = true
        main.postDelayed(refresh, 3000L)
    }

    fun stop() {
        running = false
        main.removeCallbacks(refresh)
    }

    /** Today's and tomorrow's prayers, in order. */
    fun upcoming(nowMs: Long): List<Prayer> {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val out = ArrayList<Prayer>()
        for (dayOffset in 0..1) {
            val c = cal.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, dayOffset)
            out += day(c)
        }
        return out
    }

    /** The next prayer after [nowMs]. */
    fun next(nowMs: Long): Prayer? = upcoming(nowMs).firstOrNull { it.atMs > nowMs }

    /** Seconds since the latest prayer time today, or NaN before the first. */
    fun secondsSinceLast(nowMs: Long): Double {
        val last = upcoming(nowMs).lastOrNull { it.atMs <= nowMs } ?: return Double.NaN
        return (nowMs - last.atMs) / 1000.0
    }

    private fun day(c: Calendar): List<Prayer> {
        val key = String.format(Locale.US, "pt_%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        val saved = prefs.getString(key, null)
        val d = c.get(Calendar.DAY_OF_MONTH)
        val line = saved?.split(';')?.getOrNull(d - 1)
        val minutes = line?.split(',')?.mapNotNull { hm ->
            val p = hm.trim().split(':')
            if (p.size == 2) (p[0].toIntOrNull() ?: return@mapNotNull null) * 60 + (p[1].toIntOrNull() ?: return@mapNotNull null) else null
        }?.takeIf { it.size == 5 } ?: calculate(c)
        val midnight = (c.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return NAMES.indices.map { Prayer(NAMES[it], midnight + minutes[it] * 60_000L) }
    }

    private fun fetchIfNeeded() {
        if (busy) return
        val (lat, lon, _) = location()
        val now = Calendar.getInstance()
        val months = (0..1).map { k -> (now.clone() as Calendar).apply { add(Calendar.MONTH, k) } }
        val movedFar = abs(prefs.getFloat("pt_lat", 999f) - lat) > 0.5 || abs(prefs.getFloat("pt_lon", 999f) - lon) > 0.5
        val missing = months.filter { m ->
            movedFar || prefs.getString(String.format(Locale.US, "pt_%04d-%02d", m.get(Calendar.YEAR), m.get(Calendar.MONTH) + 1), null) == null
        }
        if (missing.isEmpty()) {
            if (status.isEmpty()) status = "saved for this month and next"
            return
        }
        busy = true
        thread(name = "prayer", isDaemon = true) {
            val got = HashMap<String, String>()
            var error: Throwable? = null
            for (m in missing) {
                val y = m.get(Calendar.YEAR); val mo = m.get(Calendar.MONTH) + 1
                try {
                    val path = String.format(Locale.US, "api.aladhan.com/v1/calendar/%d/%d?latitude=%.3f&longitude=%.3f&method=5", y, mo, lat, lon)
                    val data = JSONObject(get(path)).getJSONArray("data")
                    val days = (0 until data.length()).joinToString(";") { i ->
                        val t = data.getJSONObject(i).getJSONObject("timings")
                        NAMES.joinToString(",") { n -> t.getString(n).take(5) }
                    }
                    got[String.format(Locale.US, "pt_%04d-%02d", y, mo)] = days
                } catch (e: Throwable) {
                    error = e
                }
            }
            main.post {
                busy = false
                val time = java.text.SimpleDateFormat("d MMM HH:mm", Locale.US).format(java.util.Date())
                if (got.isNotEmpty()) {
                    val e = prefs.edit()
                    got.forEach { (k, v) -> e.putString(k, v) }
                    e.putFloat("pt_lat", lat.toFloat()).putFloat("pt_lon", lon.toFloat()).apply()
                }
                if (error == null) {
                    failures = 0
                    status = "downloaded $time"
                } else {
                    failures++
                    status = "download failed $time (${error?.javaClass?.simpleName}); using " +
                        (if (got.isNotEmpty() || !movedFar) "saved times" else "calculated times")
                }
                onUpdate()
            }
        }
    }

    private fun get(hostAndPath: String): String = try {
        get1("https://$hostAndPath")
    } catch (e: Exception) {
        try { get1("http://$hostAndPath") } catch (_: Exception) { throw e }
    }

    private fun get1(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "CarAmbient")
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /**
     * Fallback: Egyptian General Authority of Survey method (Fajr 19.5°, Isha 17.5°, Asr when a
     * shadow equals its object plus its noon shadow). Minutes after local midnight.
     */
    private fun calculate(c: Calendar): List<Int> {
        val (lat, lon, _) = location()
        val y = c.get(Calendar.YEAR); val m = c.get(Calendar.MONTH) + 1; val d = c.get(Calendar.DAY_OF_MONTH)
        val tz = TimeZone.getDefault().getOffset(c.timeInMillis) / 3_600_000.0
        // Julian day at noon, sun position from the standard low-precision formulas.
        val a = (14 - m) / 12
        val yy = y + 4800 - a
        val mm = m + 12 * a - 3
        val jd = d + (153 * mm + 2) / 5 + 365 * yy + yy / 4 - yy / 100 + yy / 400 - 32045 - 0.5
        val n = jd - 2451545.0
        val g = rad(357.529 + 0.98560028 * n)
        val q = 280.459 + 0.98564736 * n
        val l = rad(q + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = rad(23.439 - 0.00000036 * n)
        val ra = deg(atan2(cos(e) * sin(l), cos(l))) / 15
        val decl = asin(sin(e) * sin(l))
        val eqt = norm24(q / 15 - norm24(ra))
        val noon = 12 + tz - lon / 15 - (if (eqt > 12) eqt - 24 else eqt)
        val phi = rad(lat)
        fun hourAngle(altDeg: Double): Double {
            val v = (sin(rad(altDeg)) - sin(phi) * sin(decl)) / (cos(phi) * cos(decl))
            return deg(acos(v.coerceIn(-1.0, 1.0))) / 15
        }
        val asrAlt = deg(atan(1 / (1 + tan(abs(phi - decl)))))
        val hours = listOf(
            noon - hourAngle(-19.5),
            noon + 2.0 / 60, // Dhuhr, a couple of minutes after the sun crosses
            noon + hourAngle(asrAlt),
            noon + hourAngle(-0.833) + 1.0 / 60,
            noon + hourAngle(-17.5),
        )
        return hours.map { (it * 60).toInt() }
    }

    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI
    private fun norm24(h: Double) = ((h % 24) + 24) % 24

    companion object {
        val NAMES = listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")
    }
}
