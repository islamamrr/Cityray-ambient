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
import java.io.OutputStream
import java.util.Locale
import kotlin.concurrent.thread

/**
 * While the car is connected: reads the phone's GPS every few seconds and sends each fix to the
 * Ambient app on the head unit over Bluetooth, as "lat,lon,accuracy_m,epoch_ms\n".
 */
class GpsService : Service() {

    private lateinit var lm: LocationManager
    @Volatile private var running = false
    @Volatile private var latest: Location? = null
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var out: OutputStream? = null
    private val lock = Object()

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            // GPS wins; a network fix only fills in until GPS has one.
            val cur = latest
            if (l.provider != LocationManager.GPS_PROVIDER && cur != null && cur.provider == LocationManager.GPS_PROVIDER &&
                l.time - cur.time < 30_000) return
            latest = l
            Link.lastFix = String.format(Locale.US, "%.5f, %.5f (± %.0f m)", l.latitude, l.longitude, l.accuracy)
            send(l)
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
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3000L, 5f, listener, Looper.getMainLooper())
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
        closeSocket()
        Link.status = "Stopped."
        super.onDestroy()
    }

    /** Keeps a Bluetooth connection to the car open, and repeats the latest fix every 10 s. */
    private fun linkLoop() {
        val bt = BluetoothAdapter.getDefaultAdapter()
        while (running) {
            val addr = Link.carAddress(this)
            if (bt == null || !bt.isEnabled || addr == null) {
                Link.status = if (addr == null) "Pick your car in the app." else "Bluetooth is off."
                pause(10_000); continue
            }
            if (out == null) {
                try {
                    runCatching { bt.cancelDiscovery() }
                    val s = bt.getRemoteDevice(addr).createInsecureRfcommSocketToServiceRecord(Link.UUID_GPS)
                    s.connect()
                    synchronized(lock) { socket = s; out = s.outputStream }
                    Link.status = "Connected to ${Link.carName(this) ?: "the car"}."
                    latest?.let { send(it) }
                } catch (e: Exception) {
                    closeSocket()
                    Link.status = "Car not answering yet (is Ambient open on the screen?). Trying again…"
                    pause(15_000); continue
                }
            }
            pause(10_000)
            latest?.let { send(it) }
        }
    }

    private fun send(l: Location) {
        val o = out ?: return
        val line = String.format(Locale.US, "%.6f,%.6f,%.0f,%d\n", l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else 20f, l.time)
        thread(isDaemon = true) {
            synchronized(lock) {
                try {
                    o.write(line.toByteArray()); o.flush()
                    Link.sent++
                } catch (e: Exception) {
                    if (out === o) closeSocketLocked()
                    Link.status = "Lost the car. Reconnecting…"
                }
            }
        }
    }

    private fun closeSocket() = synchronized(lock) { closeSocketLocked() }

    private fun closeSocketLocked() {
        runCatching { socket?.close() }
        socket = null; out = null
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
