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
 * shows a welcome sign by the road. Places are saved on the head unit (app preferences, JSON).
 * Needs only location permission: GPS works without internet.
 */
class Places(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val onArrive: (Place) -> Unit,
) {
    data class Place(val name: String, val lat: Double, val lon: Double, val radiusM: Float, val note: String = "", val savedAt: Long = 0L)

    private val lm = context.getSystemService(LocationManager::class.java)
    private var running = false
    private val inside = HashSet<String>()

    companion object {
        /** The latest fix from any source, for the weather and prayer times. */
        @Volatile var latest: Location? = null
    }

    /** The latest fix, or null before the first. */
    var last: Location? = null
        private set

    /** The place we are in now, and when we got there. */
    var current: Place? = null
        private set
    var arrivedAt = 0L
        private set

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) { fixes++; update(l) }
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private val handler = android.os.Handler(Looper.getMainLooper())
    private val providerNotes = LinkedHashMap<String, String>()
    private var fixes = 0
    private var satsSeen = 0
    private var satsUsed = 0
    private var gnssStarted = false
    private var nmeaLines = 0
    private var lastNmea = ""

    /** Satellites the GPS chip reports, to tell "no antenna" apart from "no fix yet". */
    private val gnss = object : android.location.GnssStatus.Callback() {
        override fun onStarted() { gnssStarted = true }
        override fun onSatelliteStatusChanged(status: android.location.GnssStatus) {
            satsSeen = status.satelliteCount
            satsUsed = (0 until status.satelliteCount).count { status.usedInFix(it) }
        }
    }
    private val nmea = android.location.OnNmeaMessageListener { msg, _ ->
        nmeaLines++
        if (msg.startsWith("\$GPGGA") || msg.startsWith("\$GNGGA") || msg.startsWith("\$GPRMC") || msg.startsWith("\$GNRMC")) lastNmea = msg.trim().take(70)
    }

    /** What the head unit's location service is doing, for the Places screen. */
    fun diagnostics(): String {
        val lines = ArrayList<String>()
        lines += "Permission: " + when {
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED -> "precise"
            allowed() -> "approximate only"
            else -> "not allowed"
        }
        if (lm == null) return (lines + "No location service on this device.").joinToString("\n")
        lines += "Location switched on: " + (runCatching { if (lm.isLocationEnabled) "yes" else "NO (turn it on in Android settings)" }.getOrDefault("?"))
        for (p in runCatching { lm.allProviders }.getOrDefault(emptyList())) {
            val on = runCatching { lm.isProviderEnabled(p) }.getOrDefault(false)
            val lk = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
            lines += "$p: " + (if (on) "on" else "off") +
                (lk?.let { ", last fix " + ((System.currentTimeMillis() - it.time) / 60000) + " min ago" } ?: ", no fix") +
                (providerNotes[p]?.let { ", $it" } ?: "")
        }
        lines += "Fixes received since start: $fixes (from the car's own GPS: $carFixes, from the phone: $phoneFixes)"
        lines += "GPS chip: " + (if (gnssStarted) "started" else "not started") + ", satellites seen $satsSeen, used $satsUsed"
        lines += "GPS sentences (NMEA): $nmeaLines" + (if (lastNmea.isNotEmpty()) ", last: $lastNmea" else "")
        return lines.joinToString("\n")
    }

    fun start() {
        if (running || lm == null || !allowed()) return
        running = true
        providerNotes.clear()
        // Ask every provider the head unit has, enabled or not: some report "off" but still deliver.
        for (p in runCatching { lm.allProviders }.getOrDefault(emptyList())) {
            try {
                lm.getLastKnownLocation(p)?.let { if (last == null || it.time > last!!.time) last = it }
                lm.requestLocationUpdates(p, 10_000L, 20f, listener, Looper.getMainLooper())
                providerNotes[p] = "listening"
            } catch (e: Exception) {
                providerNotes[p] = "refused (${e.javaClass.simpleName})"
            }
        }
        runCatching { lm.registerGnssStatusCallback(gnss, handler) }
        runCatching { lm.addNmeaListener(nmea, handler) }
        last?.let { update(it) }
        handler.post(pollLastKnown)
    }

    /** Some head units only fill in the last known location (from the navigation app); check it too. */
    private val pollLastKnown = object : Runnable {
        override fun run() {
            if (!running || lm == null) return
            for (p in runCatching { lm.allProviders }.getOrDefault(emptyList())) {
                val l = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
                if (last == null || l.time > last!!.time) { last = l; update(l) }
            }
            handler.postDelayed(this, 20_000L)
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacks(pollLastKnown)
        runCatching { lm?.removeUpdates(listener) }
        runCatching { lm?.unregisterGnssStatusCallback(gnss) }
        runCatching { lm?.removeNmeaListener(nmea) }
    }

    fun all(): List<Place> = saved()

    fun saved(): List<Place> = runCatching {
        val a = JSONArray(prefs.getString("places", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Place(o.getString("name"), o.getDouble("lat"), o.getDouble("lon"), o.optDouble("r", 300.0).toFloat(),
                o.optString("note", ""), o.optLong("at", 0L))
        }
    }.getOrDefault(emptyList())

    /** Saves the spot the car is at now under [name]. False when there is no fix yet. */
    fun saveHere(name: String, note: String = "", radiusM: Float = 300f): Boolean {
        val l = last ?: return false
        val list = saved().filter { it.name != name } + Place(name, l.latitude, l.longitude, radiusM, note, System.currentTimeMillis())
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
        list.forEach { a.put(JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon).put("r", it.radiusM.toDouble()).put("note", it.note).put("at", it.savedAt)) }
        prefs.edit().putString("places", a.toString()).apply()
    }

    fun distanceTo(p: Place): Float? {
        val l = last ?: return null
        val out = FloatArray(1)
        Location.distanceBetween(l.latitude, l.longitude, p.lat, p.lon, out)
        return out[0]
    }

    fun nearest(): Pair<Place, Float>? = all().mapNotNull { p -> distanceTo(p)?.let { p to it } }.minByOrNull { it.second }

    private var carFixes = 0
    private var phoneFixes = 0

    /** A position from the phone app, over Bluetooth. Wins over everything else. */
    fun fromPhone(lat: Double, lon: Double, accuracy: Float) {
        val loc = Location("phone").apply {
            latitude = lat; longitude = lon; this.accuracy = accuracy; time = System.currentTimeMillis()
        }
        phoneFixes++
        update(loc)
    }

    /** A position from the car's own GPS (through its signals), used when Android has none. */
    fun fromCar(lat: Double, lon: Double) {
        if (lat.isNaN() || lon.isNaN()) return
        val l = last
        if (l != null && l.provider != "car" && System.currentTimeMillis() - l.time < 60_000) return
        val loc = Location("car").apply {
            latitude = lat; longitude = lon; accuracy = 30f; time = System.currentTimeMillis()
        }
        carFixes++
        update(loc)
    }

    /** For testing from settings: pretend we just arrived at [p]. */
    fun simulate(p: Place) {
        current = p
        arrivedAt = System.currentTimeMillis()
        onArrive(p)
    }

    private fun update(l: Location) {
        // The phone's fixes win while they keep coming.
        val prev = last
        if (prev != null && prev.provider == "phone" && l.provider != "phone" && System.currentTimeMillis() - prev.time < 30_000) return
        last = l
        latest = l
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
}
