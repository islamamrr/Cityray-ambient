package dev.carapps.ambient

import android.content.SharedPreferences
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The UTC offset that matches the clock on the screen, for working out sunrise and sunset.
 *
 * Head units are often left on a factory time zone (China, +8) with the clock set by hand to the
 * local time. The wall clock is then right but the device's offset is wrong, and the sun maths
 * puts sunset at about 23:00 in Cairo. So the place's own offset wins: from the last live weather
 * reading (Open-Meteo answers with it), otherwise from the longitude when the device's offset is
 * clearly wrong for where the car is.
 */
object SunClock {
    const val KEY = "wx_utc_off"

    fun deviceHours(now: Long): Double = TimeZone.getDefault().getOffset(now) / 3_600_000.0

    fun hours(prefs: SharedPreferences, lon: Double, now: Long): Double {
        if (prefs.contains(KEY)) return prefs.getInt(KEY, 7200) / 3600.0
        val dev = deviceHours(now)
        val guess = (lon / 15).roundToInt().toDouble()
        return if (abs(dev - guess) > 1.5) guess else dev
    }

    fun describe(prefs: SharedPreferences, lon: Double, now: Long): String {
        val tz = TimeZone.getDefault()
        val dev = deviceHours(now)
        val used = hours(prefs, lon, now)
        val from = if (prefs.contains(KEY)) "from the live weather for this place" else "guessed from the longitude"
        val note = if (abs(dev - used) > 0.01) " The head unit's time zone looks wrong for here, so the scene ignores it." else ""
        return "Time zone: the head unit says ${tz.id} (UTC${fmt(dev)}). The sky uses UTC${fmt(used)}, $from.$note"
    }

    private fun fmt(h: Double): String = String.format(Locale.US, "%+.1f", h).removeSuffix(".0")
}
