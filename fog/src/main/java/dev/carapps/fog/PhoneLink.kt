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
 * Takes positions from the "Ambient GPS" app on the phone, over Bluetooth, the same way the
 * Ambient app does. The head unit has no working GPS: its receiver never sees a satellite.
 *
 * The phone connects to this listener (RFCOMM) and sends one [PhoneFix] line per position.
 * Fog of War has its own service id, so it and Ambient can both be connected at once.
 * Use one PhoneLink per recording: after [stop] it can't be started again.
 */
class PhoneLink(private val onFix: (Location) -> Unit) {

    enum class State { WAITING, CONNECTED, BLUETOOTH_OFF, NO_BLUETOOTH, FAILED }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = true
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var client: BluetoothSocket? = null
    @Volatile var state = State.WAITING
        private set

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
                bt.listenUsingInsecureRfcommWithServiceRecord("Fog of War GPS", UUID_FOG).use { s ->
                    server = s
                    while (running) {
                        state = State.WAITING
                        s.accept().use { read(it) }
                    }
                }
            } catch (e: Exception) {
                // Bluetooth was switched off, or the listener was closed by stop().
                if (running) { state = State.FAILED; pause() }
            }
        }
    }

    private fun read(socket: BluetoothSocket) {
        client = socket
        state = State.CONNECTED
        try {
            val lines = socket.inputStream.bufferedReader()
            while (running) {
                val fix = PhoneFix.parse(lines.readLine() ?: break) ?: continue
                val loc = toLocation(fix)
                main.post { if (running) onFix(loc) }
            }
        } catch (e: Exception) {
            // The phone went out of range or its app stopped; go back to waiting.
        } finally {
            client = null
        }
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

        /** Must match the Fog of War id in the phone app's Link.kt. */
        val UUID_FOG: UUID = UUID.fromString("b7d0a3e6-41c9-4f27-8d5a-93e1c6f2084d")
    }
}
