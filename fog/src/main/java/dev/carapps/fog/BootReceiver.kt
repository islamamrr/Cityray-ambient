package dev.carapps.fog

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts recording when the head unit boots, if recording was on. Positions come from the phone
 * over Bluetooth, so this needs no location permission.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != ACTION_QUICKBOOT) return
        if (!Settings.recording(context)) return
        runCatching { RecorderService.start(context) }
    }

    companion object {
        private const val ACTION_QUICKBOOT = "android.intent.action.QUICKBOOT_POWERON"
    }
}

/** The app's few saved choices. */
object Settings {
    private fun prefs(c: Context) = c.getSharedPreferences("fog", Context.MODE_PRIVATE)

    fun recording(c: Context): Boolean = prefs(c).getBoolean("recording", true)
    fun setRecording(c: Context, on: Boolean) = prefs(c).edit().putBoolean("recording", on).apply()

    /** True once the separate app's roads have been brought over. */
    fun handedOver(c: Context): Boolean = prefs(c).getBoolean("handed_over", false)
    fun setHandedOver(c: Context) = prefs(c).edit().putBoolean("handed_over", true).apply()

    /** Last map view: lat, lon, zoom. Null before the first save. */
    fun camera(c: Context): DoubleArray? {
        val p = prefs(c)
        if (!p.contains("lat")) return null
        return doubleArrayOf(
            p.getFloat("lat", 0f).toDouble(),
            p.getFloat("lon", 0f).toDouble(),
            p.getFloat("zoom", 15f).toDouble(),
        )
    }

    fun setCamera(c: Context, lat: Double, lon: Double, zoom: Double) {
        prefs(c).edit().putFloat("lat", lat.toFloat()).putFloat("lon", lon.toFloat()).putFloat("zoom", zoom.toFloat()).apply()
    }
}
