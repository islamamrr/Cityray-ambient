package dev.carapps.rules

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A short in-memory log of what the service did, shown in the app so tests in the car are readable. */
object RulesLog {
    private const val MAX = 60
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val main = Handler(Looper.getMainLooper())
    var onChange: (() -> Unit)? = null

    @Synchronized
    fun add(text: String) {
        lines.addFirst(fmt.format(Date()) + "  " + text)
        while (lines.size > MAX) lines.removeLast()
        main.post { onChange?.invoke() }
    }

    @Synchronized
    fun all(): List<String> = lines.toList()
}

/** Live status from the service, for the status card. */
object RulesStatus {
    @Volatile var running = false
    @Volatile var carConnected = false
    @Volatile var carError: String? = null
    @Volatile var gear = "?"
    @Volatile var ignition = "?"
    @Volatile var touchWatcher = false
    @Volatile var idleSeconds = 0L
    @Volatile var foreground: String? = null
}
