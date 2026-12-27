package dev.carapps.ambientgps

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * While the car is connected: reads the phone's GPS every second and sends the fixes to the
 * Ambient and Fog of War apps on the head unit over Bluetooth, each on its own connection, as
 * "lat,lon,accuracy_m,epoch_ms,speed_mps,bearing_deg\n". The last two are empty when unknown.
 */
class GpsService : Service() {

    private lateinit var lm: LocationManager
    @Volatile private var running = false
    @Volatile private var latest: Location? = null

    /** One app on the head unit. Its lines go out in order on its own thread, so a stuck app can't hold up the other. */
    private inner class Target(val name: String, val uuid: UUID, val minGapMs: Long) {
        @Volatile private var socket: BluetoothSocket? = null
        @Volatile private var out: OutputStream? = null
        private val writer = Executors.newSingleThreadExecutor()
        @Volatile private var lastQueued = 0L
        val connected: Boolean get() = out != null

        @SuppressLint("MissingPermission")
        fun connect(bt: BluetoothAdapter, address: String): Boolean {
            val s = try {
                bt.getRemoteDevice(address).createInsecureRfcommSocketToServiceRecord(uuid)
            } catch (e: Exception) {
                return false
            }
            return try {
                s.connect()
                socket = s
                out = s.outputStream
                // The service may have stopped while this was connecting.
                if (!running) close()
                running
            } catch (e: Exception) {
                runCatching { s.close() }
                false
            }
        }

        fun send(l: Location, force: Boolean = false) {
            val o = out ?: return
            val now = SystemClock.elapsedRealtime()
            if (!force && now - lastQueued < minGapMs) return
            lastQueued = now
            val bytes = line(l).toByteArray()
            runCatching {
                writer.execute {
                    try {
                        o.write(bytes); o.flush()
                        Link.sent++
                    } catch (e: Exception) {
                        if (out === o) close()
                        showStatus()
                    }
                }
            }
        }

        fun close() {
            runCatching { socket?.close() }
            socket = null; out = null
        }

        fun shutdown() {
            close()
            writer.shutdownNow()
        }
    }

    // Fog of War wants every fix, to follow the road closely; Ambient only needs one now and then.
    private val targets = listOf(
        Target("Ambient", Link.UUID_AMBIENT, 2500L),
        Target("Fog of War", Link.UUID_FOG, 0L),
    )

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            // GPS wins; a network fix only fills in until GPS has one.
            val cur = latest
            if (l.provider != LocationManager.GPS_PROVIDER && cur != null && cur.provider == LocationManager.GPS_PROVIDER &&
                l.time - cur.time < 30_000) return
            latest = l
            Link.lastFix = String.format(Locale.US, "%.5f, %.5f (± %.0f m)", l.latitude, l.longitude, l.accuracy)
            targets.forEach { it.send(l) }
        }
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onCreate() {
        super.onCreate()
        lm = getSystemService(LocationManager::class.java)
        startForeground(1, notification("Sending your location to the car"))
        running = true
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            runCatching { lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 20f, listener, Looper.getMainLooper()) }
        } catch (e: SecurityException) {
            Link.status = "Location isn't allowed. Open the app and allow it."
            stopSelf()
            return
        }
        thread(name = "car-link", isDaemon = true) { linkLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        runCatching { lm.removeUpdates(listener) }
        targets.forEach { it.shutdown() }
        Link.status = "Stopped."
        super.onDestroy()
    }

    /**
     * Keeps a connection open to each app that is running on the head unit, one attempt at a time
     * because Bluetooth lookups don't overlap well. Repeats the latest fix to keep the links alive.
     */
    private fun linkLoop() {
        val bt = BluetoothAdapter.getDefaultAdapter()
        while (running) {
            val addr = Link.carAddress(this)
            if (bt == null || !bt.isEnabled || addr == null) {
                Link.status = if (addr == null) "Pick your car in the app." else "Bluetooth is off."
                pause(10_000); continue
            }
            for (t in targets) {
                if (!running || t.connected) continue
                runCatching { bt.cancelDiscovery() }
                if (t.connect(bt, addr)) latest?.let { t.send(it, force = true) }
                showStatus()
            }
            pause(10_000)
            latest?.let { l -> targets.forEach { it.send(l) } }
        }
    }

    private fun showStatus() {
        if (!running) return
        val on = targets.filter { it.connected }
        val car = Link.carName(this) ?: "the car"
        Link.status = if (on.isEmpty()) "Car not answering yet (is Ambient or Fog of War open on the screen?). Trying again…"
        else "Connected to $car: " + on.joinToString(" and ") { it.name } + "."
    }

    private fun line(l: Location): String {
        val speed = if (l.hasSpeed()) String.format(Locale.US, "%.1f", l.speed) else ""
        val bearing = if (l.hasBearing()) String.format(Locale.US, "%.0f", l.bearing) else ""
        return String.format(Locale.US, "%.6f,%.6f,%.0f,%d,%s,%s\n", l.latitude, l.longitude,
            if (l.hasAccuracy()) l.accuracy else 20f, l.time, speed, bearing)
    }

    private fun pause(ms: Long) = runCatching { Thread.sleep(ms) }

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("gps", "Location to the car", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "gps")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Ambient GPS")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        fun start(c: Context) {
            runCatching { c.startForegroundService(Intent(c, GpsService::class.java)) }
                .onFailure { Link.status = "Couldn't start: ${it.message}" }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, GpsService::class.java))
        }
    }
}
