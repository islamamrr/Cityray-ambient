package dev.carapps.ambient

import android.content.SharedPreferences

/**
 * How far this trip has gone. A trip starts when the car moves after standing still for more
 * than two hours. Uses the car's odometer when it shares one, so the count stays right even
 * while the screen was showing another app; otherwise adds up the speed while we watch.
 */
class TripMeter(private val prefs: SharedPreferences) {

    private var km = prefs.getFloat("trip_km", 0f).toDouble()
    private var odoStart = prefs.getFloat("trip_odo0", -1f).toDouble()
    private var lastMove = prefs.getLong("trip_moved", 0L)
    private var lastAt = 0L
    private var lastSaved = 0L

    /** Told about every bit of road covered, in km. */
    var onDrive: (Double) -> Unit = {}

    /** The trip so far in km, or NaN when there is no recent trip to show. */
    fun km(now: Long): Double = if (lastMove > 0 && now - lastMove < GAP_MS && km >= 0.1) km else Double.NaN

    fun update(speedKmh: Float, odometerKm: Double, now: Long) {
        val moving = !speedKmh.isNaN() && speedKmh > 2f
        if (moving && now - lastMove > GAP_MS) {
            km = 0.0
            odoStart = if (odometerKm.isNaN()) -1.0 else odometerKm
        }
        val before = km
        if (!odometerKm.isNaN() && odoStart < 0 && moving) odoStart = odometerKm - km
        if (!odometerKm.isNaN() && odoStart >= 0) {
            val d = odometerKm - odoStart
            if (d >= km - 0.5) km = max0(d)
        } else if (!speedKmh.isNaN() && lastAt > 0) {
            val dt = (now - lastAt) / 1000.0
            if (dt in 0.0..5.0) km += speedKmh * dt / 3600.0
        }
        if (km > before) onDrive(km - before)
        lastAt = now
        if (moving) lastMove = now
        if (now - lastSaved > 15_000) {
            lastSaved = now
            prefs.edit().putFloat("trip_km", km.toFloat()).putFloat("trip_odo0", odoStart.toFloat())
                .putLong("trip_moved", lastMove).apply()
        }
    }

    private fun max0(d: Double) = if (d < 0) 0.0 else d

    companion object {
        const val GAP_MS = 2 * 60 * 60 * 1000L
    }
}
