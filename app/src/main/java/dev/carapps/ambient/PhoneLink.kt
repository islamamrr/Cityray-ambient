package dev.carapps.ambient

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothServerSocket
import android.os.Handler
import android.os.Looper
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Takes the position from the "Ambient GPS" app on Islam's phone, over Bluetooth.
 *
 * The head unit has no working GPS. The phone is already paired with the car for audio, so the
 * phone app opens a Bluetooth socket (RFCOMM) to this listener and sends one line per fix:
 * "lat,lon,accuracy_m,epoch_ms\n". Any number of connections, one at a time.
 */
class PhoneLink(private val onFix: (lat: Double, lon: Double, accuracy: Float) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile var status = "not started"
        private set
    @Volatile private var lastLine = ""
    @Volatile private var lastAt = 0L
    @Volatile private var lines = 0
    @Volatile private var phoneName = ""

    fun start() {
        if (running) return
        running = true
        thread(name = "phone-link", isDaemon = true) { loop() }
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
    }

    private fun loop() {
        while (running) {
            val bt = BluetoothAdapter.getDefaultAdapter()
            if (bt == null) { status = "this head unit has no Android Bluetooth"; return }
            if (!bt.isEnabled) { status = "Bluetooth is off"; sleep(10_000); continue }
            try {
                val s = bt.listenUsingInsecureRfcommWithServiceRecord("Ambient GPS", UUID_GPS)
                server = s
                status = "waiting for the phone"
                while (running) {
                    val sock = s.accept()
                    phoneName = runCatching { sock.remoteDevice.name }.getOrNull() ?: "phone"
                    status = "connected to $phoneName"
                    try {
                        sock.inputStream.bufferedReader().forEachLine { line ->
                            if (!running) return@forEachLine
                            val p = line.trim().split(',')
                            val lat = p.getOrNull(0)?.toDoubleOrNull() ?: return@forEachLine
                            val lon = p.getOrNull(1)?.toDoubleOrNull() ?: return@forEachLine
                            val acc = p.getOrNull(2)?.toFloatOrNull() ?: 20f
                            lines++; lastAt = System.currentTimeMillis(); lastLine = line.trim()
                            main.post { onFix(lat, lon, acc) }
                        }
                    } catch (_: Exception) {
                    } finally {
                        runCatching { sock.close() }
                    }
                    status = "waiting for the phone (last: $phoneName)"
                }
            } catch (e: Exception) {
                status = "listening failed: " + (e.message ?: e.javaClass.simpleName).take(80)
                runCatching { server?.close() }
                server = null
                sleep(10_000)
            }
        }
    }

    private fun sleep(ms: Long) = runCatching { Thread.sleep(ms) }

    fun diagnostics(): String {
        val bt = BluetoothAdapter.getDefaultAdapter()
        val paired = runCatching { bt?.bondedDevices?.joinToString { it.name ?: it.address } }.getOrNull()
        return listOf(
            "Phone link: $status",
            "Bluetooth: " + when { bt == null -> "none"; bt.isEnabled -> "on"; else -> "off" } + (paired?.let { ", paired: $it" } ?: ""),
            "Positions from the phone: $lines" + (if (lastAt > 0) ", last ${(System.currentTimeMillis() - lastAt) / 1000} s ago ($lastLine)" else ""),
        ).joinToString("\n")
    }

    companion object {
        /** Shared with the phone app. */
        val UUID_GPS: UUID = UUID.fromString("6c1f3b52-8a4e-4c1b-9f3e-2d7a5e0c9b41")

        fun line(lat: Double, lon: Double, acc: Float, t: Long) = String.format(Locale.US, "%.6f,%.6f,%.0f,%d\n", lat, lon, acc, t)
    }
}
