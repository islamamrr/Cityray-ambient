package dev.carapps.ambientgps

import android.content.Context
import java.util.UUID

/** Shared settings and live status between the screen, the receiver and the service. */
object Link {
    /** Must match PhoneLink.UUID_GPS in the Ambient app on the head unit. */
    val UUID_GPS: UUID = UUID.fromString("6c1f3b52-8a4e-4c1b-9f3e-2d7a5e0c9b41")

    @Volatile var status = "Not running."
    @Volatile var sent = 0
    @Volatile var lastFix = ""

    private fun prefs(c: Context) = c.getSharedPreferences("gps", Context.MODE_PRIVATE)

    fun carAddress(c: Context): String? = prefs(c).getString("car", null)
    fun carName(c: Context): String? = prefs(c).getString("car_name", null)
    fun setCar(c: Context, address: String, name: String) =
        prefs(c).edit().putString("car", address).putString("car_name", name).apply()

    fun autoStart(c: Context): Boolean = prefs(c).getBoolean("auto", true)
    fun setAutoStart(c: Context, on: Boolean) = prefs(c).edit().putBoolean("auto", on).apply()
}
