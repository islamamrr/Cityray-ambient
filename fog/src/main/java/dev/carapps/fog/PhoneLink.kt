package dev.carapps.fog

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Takes positions from the "Ambient GPS" app on the phone, over Bluetooth. The head unit has no
 * working GPS: its receiver never sees a satellite.
 *
 * The phone connects to this listener (RFCOMM) and sends one [PhoneFix] line per position.
 * After [stop] it can't be started again. Use it through [PhoneGps], which shares one per app.
 */
internal class PhoneLink(private val service: UUID, private val onFix: (Location) -> Unit) {

    enum class State { WAITING, CONNECTED, BLUETOOTH_OFF, NO_BLUETOOTH, FAILED }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = true
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var client: BluetoothSocket? = null
    @Volatile var state = State.WAITING
        private set
    @Volatile private var phoneName = ""
    @Volatile private var problem = ""
    @Volatile private var lines = 0
    @Volatile private var lastLine = ""
    @Volatile private var lastAt = 0L

    fun start() {
        thread(name = "phone-link", isDaemon = true) { loop() }
    }

    fun stop() {
        running = false
        runCatching { client?.close() }
        runCatching { server?.close() }
    }

    private fun loop() {
        while (running) {
            val bt = BluetoothAdapter.getDefaultAdapter()
            if (bt == null) { state = State.NO_BLUETOOTH; return }
            if (!bt.isEnabled) { state = State.BLUETOOTH_OFF; pause(); continue }
            try {
                bt.listenUsingInsecureRfcommWithServiceRecord("Ambient GPS", service).use { s ->
                    server = s
                    while (running) {
                        state = State.WAITING
                        s.accept().use { read(it) }
                    }
                }
            } catch (e: Exception) {
                // Bluetooth was switched off, or the listener was closed by stop().
                if (running) {
                    problem = (e.message ?: e.javaClass.simpleName).take(80)
                    state = State.FAILED
                    pause()
                }
            }
        }
    }

    private fun read(socket: BluetoothSocket) {
        client = socket
        phoneName = runCatching { socket.remoteDevice.name }.getOrNull() ?: "phone"
        state = State.CONNECTED
        try {
            val input = socket.inputStream.bufferedReader()
            while (running) {
                val line = input.readLine() ?: break
                val fix = PhoneFix.parse(line) ?: continue
                lines++
                lastLine = line.trim()
                lastAt = SystemClock.elapsedRealtime()
                val loc = toLocation(fix)
                main.post { if (running) onFix(loc) }
            }
        } catch (e: Exception) {
            // The phone went out of range or its app stopped; go back to waiting.
        } finally {
            client = null
        }
    }

    /** For the "Places" screen. */
    fun diagnostics(): String {
        val bt = BluetoothAdapter.getDefaultAdapter()
        val paired = runCatching { bt?.bondedDevices?.joinToString { it.name ?: it.address } }.getOrNull()
        val status = when (state) {
            State.WAITING -> "waiting for the phone" + (if (phoneName.isEmpty()) "" else " (last: $phoneName)")
            State.CONNECTED -> "connected to $phoneName"
            State.BLUETOOTH_OFF -> "Bluetooth is off"
            State.NO_BLUETOOTH -> "this head unit has no Android Bluetooth"
            State.FAILED -> "listening failed: $problem"
        }
        return listOf(
            "Phone link: $status",
            "Bluetooth: " + when { bt == null -> "none"; bt.isEnabled -> "on"; else -> "off" } + (paired?.let { ", paired: $it" } ?: ""),
            "Positions from the phone: $lines" +
                (if (lastAt > 0) ", last ${(SystemClock.elapsedRealtime() - lastAt) / 1000} s ago ($lastLine)" else ""),
        ).joinToString("\n")
    }

    private fun toLocation(f: PhoneFix) = Location(PROVIDER).apply {
        latitude = f.lat
        longitude = f.lon
        accuracy = f.accuracyM
        time = f.timeMs
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        f.speedMps?.let { speed = it }
        f.bearing?.let { bearing = it }
    }

    private fun pause() = runCatching { Thread.sleep(10_000) }

    companion object {
        const val PROVIDER = "phone"
    }
}
