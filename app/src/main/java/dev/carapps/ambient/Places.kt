package dev.carapps.ambient

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Where the car is, and the places that should make something happen when it gets there.
 *
 * Location comes from the head unit (network and GPS, whichever it has). A place is a name,
 * a point and a radius; reaching one calls [onArrive] once, and leaving it (by twice its
 * radius) makes it ready to fire again. What each place does is open: for now the scene
 * shows a welcome sign by the road. Places are saved in the app's preferences as JSON.
 */
class Places(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val onArrive: (Place) -> Unit,
) {
    data class Place(val name: String, val lat: Double, val lon: Double, val radiusM: Float, val builtIn: Boolean = false)

    private val lm = context.getSystemService(LocationManager::class.java)
    private var running = false
    private val inside = HashSet<String>()

    /** The latest fix, or null before the first. */
    var last: Location? = null
        private set

    /** The place we are in now, and when we got there. */
    var current: Place? = null
        private set
    var arrivedAt = 0L
        private set

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) = update(l)
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun start() {
        if (running || lm == null || !allowed()) return
        running = true
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            try {
                lm.getLastKnownLocation(p)?.let { if (last == null || it.time > last!!.time) last = it }
                if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 15_000L, 30f, listener, Looper.getMainLooper())
            } catch (_: Exception) {
                // Not allowed for this provider, or the provider is missing.
            }
        }
        last?.let { update(it) }
    }

    fun stop() {
        running = false
        runCatching { lm?.removeUpdates(listener) }
    }

    fun all(): List<Place> = BUILT_IN + saved()

    fun saved(): List<Place> = runCatching {
        val a = JSONArray(prefs.getString("places", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Place(o.getString("name"), o.getDouble("lat"), o.getDouble("lon"), o.optDouble("r", 300.0).toFloat())
        }
    }.getOrDefault(emptyList())

    /** Saves the spot the car is at now under [name]. False when there is no fix yet. */
    fun saveHere(name: String, radiusM: Float = 300f): Boolean {
        val l = last ?: return false
        val list = saved().filter { it.name != name } + Place(name, l.latitude, l.longitude, radiusM)
        write(list)
        inside.add(name) // we are already here; fire next time we arrive
        return true
    }

    fun remove(name: String) {
        write(saved().filter { it.name != name })
        inside.remove(name)
    }

    private fun write(list: List<Place>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon).put("r", it.radiusM.toDouble())) }
        prefs.edit().putString("places", a.toString()).apply()
    }

    fun distanceTo(p: Place): Float? {
        val l = last ?: return null
        val out = FloatArray(1)
        Location.distanceBetween(l.latitude, l.longitude, p.lat, p.lon, out)
        return out[0]
    }

    fun nearest(): Pair<Place, Float>? = all().mapNotNull { p -> distanceTo(p)?.let { p to it } }.minByOrNull { it.second }

    /** For testing from settings: pretend we just arrived at [p]. */
    fun simulate(p: Place) {
        current = p
        arrivedAt = System.currentTimeMillis()
        onArrive(p)
    }

    private fun update(l: Location) {
        last = l
        // Ignore rough fixes for arrivals; they jump around by kilometres.
        if (l.hasAccuracy() && l.accuracy > 1500f) return
        for (p in all()) {
            val d = distanceTo(p) ?: continue
            if (d <= p.radiusM && inside.add(p.name)) {
                current = p
                arrivedAt = System.currentTimeMillis()
                onArrive(p)
            } else if (d > p.radiusM * 2 && inside.remove(p.name) && current?.name == p.name) {
                current = null
            }
        }
    }

    companion object {
        /** A few landmarks to show it working. What happens at each place is still to be decided. */
        val BUILT_IN = listOf(
            Place("Giza Pyramids", 29.9773, 31.1325, 1500f, true),
            Place("Cairo Tower", 30.0459, 31.2243, 600f, true),
            Place("Qaitbay Citadel", 31.2140, 29.8856, 700f, true),
            Place("Karnak Temple", 25.7188, 32.6573, 1000f, true),
        )
    }
}
