package dev.carapps.fog

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.util.Log

/**
 * Records while the car drives, even with another app (say, navigation) on screen.
 * A foreground service with a quiet notification, as Android requires for location in the
 * background. It reads GPS and the car's gear and speed; it never changes anything in the car.
 */
class RecorderService : Service() {

    private var lm: LocationManager? = null
    private var listening = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = Fog.onLocation(location)
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated in Android 10")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Fog.init(this)
        startForeground(NOTIFICATION_ID, notification())
        Fog.useCar()
        Fog.recording = true
        startLocation()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!listening) startLocation()
        return START_STICKY
    }

    override fun onDestroy() {
        lm?.removeUpdates(listener)
        listening = false
        Fog.recording = false
        Fog.breakLine()
        Fog.releaseCar()
        Fog.save()
        super.onDestroy()
    }

    private fun startLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "No location permission; stopping")
            stopSelf()
            return
        }
        val m = getSystemService(LocationManager::class.java) ?: return
        lm = m
        // The head unit has a real GPS. Fall back to whatever else exists on other devices.
        val providers = m.allProviders
        val use = listOf(LocationManager.GPS_PROVIDER, "fused", LocationManager.NETWORK_PROVIDER)
            .filter { it in providers }
            .take(1)
            .ifEmpty { providers.filter { it != LocationManager.PASSIVE_PROVIDER }.take(1) }
        for (p in use) {
            try {
                m.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
                m.getLastKnownLocation(p)?.let { Fog.onLocation(it) }
                listening = true
            } catch (e: SecurityException) {
                Log.w(TAG, "Location refused for $p", e)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "No provider $p", e)
            }
        }
        if (!listening) Log.w(TAG, "No location provider; providers=$providers")
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Recording drives", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shown while Fog of War lifts the fog along your drives"
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Fog of War")
            .setContentText("Lifting the fog along your drive")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "FogRecorder"
        private const val CHANNEL = "recording"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            context.startForegroundService(Intent(context, RecorderService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RecorderService::class.java))
        }
    }
}
