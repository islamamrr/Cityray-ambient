package dev.carapps.installer

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** What one shell command printed, and its exit code (null if it never finished). */
data class ShellResult(val output: String, val exitCode: Int?) {
    val ok get() = exitCode == 0
}

/**
 * The head unit's telnet shell (port 23, no password), the same one Kamel's installer and the
 * Termux guide use. Unlike Kamel's app, every command waits for its end marker, so we see what
 * the car really printed and the exit code.
 */
class TelnetShell private constructor(
    private val socket: Socket,
    val address: InetAddress,
) : Closeable {

    private val input: InputStream = socket.getInputStream()
    private val output: OutputStream = socket.getOutputStream()
    private val text = StringBuilder()
    private var counter = 0

    init {
        socket.soTimeout = READ_SLICE_MS
        // The banner and first prompt.
        readFor(1500)
    }

    /** Runs [command] and waits up to [timeoutMs] for it to finish. */
    @Synchronized
    fun run(command: String, timeoutMs: Long = 30_000): ShellResult {
        val n = ++counter
        // The marker is split in the command so the shell's echo of this line can't match it.
        val line = "$command; echo \"__E\"\"ND${n}__\" \$?\r\n"
        text.setLength(0)
        output.write(line.toByteArray(Charsets.UTF_8))
        output.flush()

        val marker = Regex("__END${n}__ (\\d+)")
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            readFor(READ_SLICE_MS.toLong())
            val found = marker.find(text)
            if (found != null) {
                val body = text.substring(0, found.range.first)
                return ShellResult(clean(body), found.groupValues[1].toInt())
            }
            if (socket.isClosed) break
        }
        return ShellResult(clean(text.toString()), null)
    }

    override fun close() {
        runCatching { socket.close() }
    }

    /** Reads whatever arrives for [ms], answering telnet option requests along the way. */
    private fun readFor(ms: Long) {
        val end = System.currentTimeMillis() + ms
        val buf = ByteArray(4096)
        val data = ByteArrayOutputStream()
        while (System.currentTimeMillis() < end) {
            val n = try {
                input.read(buf)
            } catch (_: SocketTimeoutException) {
                break
            }
            if (n < 0) {
                socket.close()
                break
            }
            stripTelnet(buf, n, data)
            if (input.available() == 0) break
        }
        if (data.size() > 0) text.append(data.toString(Charsets.UTF_8.name()))
    }

    private var iacState = 0
    private var iacCommand = 0

    /** Removes telnet IAC sequences; refuses every option except echo and suppress-go-ahead. */
    private fun stripTelnet(buf: ByteArray, n: Int, out: ByteArrayOutputStream) {
        for (i in 0 until n) {
            val b = buf[i].toInt() and 0xFF
            when (iacState) {
                0 -> if (b == IAC) iacState = 1 else out.write(b)
                1 -> when (b) {
                    IAC -> { out.write(IAC); iacState = 0 }
                    DO, DONT, WILL, WONT -> { iacCommand = b; iacState = 2 }
                    SB -> iacState = 3
                    else -> iacState = 0
                }
                2 -> {
                    reply(iacCommand, b)
                    iacState = 0
                }
                3 -> if (b == IAC) iacState = 4
                4 -> iacState = if (b == SE) 0 else 3
            }
        }
    }

    private fun reply(command: Int, option: Int) {
        val answer = when (command) {
            DO -> WONT
            WILL -> if (option == OPT_ECHO || option == OPT_SGA) DO else DONT
            else -> return
        }
        runCatching { output.write(byteArrayOf(IAC.toByte(), answer.toByte(), option.toByte())) }
    }

    private fun clean(raw: String): String = raw
        .replace(ANSI, "")
        .replace("\r", "")
        .lines()
        .filterNot { it.contains("\"__E\"\"ND") }
        .map { it.replace(PROMPT, "") }
        .joinToString("\n")
        .trim()

    companion object {
        private const val READ_SLICE_MS = 400
        private const val IAC = 255
        private const val DONT = 254
        private const val DO = 253
        private const val WONT = 252
        private const val WILL = 251
        private const val SB = 250
        private const val SE = 240
        private const val OPT_ECHO = 1
        private const val OPT_SGA = 3
        private val ANSI = Regex("\u001B\\[[0-9;?]*[A-Za-z]")
        private val PROMPT = Regex("^:?/[^ ]* [#$] ?")

        /**
         * Connects over the Wi-Fi network (the car's hotspot), even when the phone also has
         * mobile data. Tries [host] first, then the hotspot's gateway, which is the head unit.
         */
        fun connect(context: Context, host: String, port: Int = 23): TelnetShell {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val wifi: Network? = cm.allNetworks.firstOrNull {
                cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            val candidates = mutableListOf<InetAddress>()
            runCatching { candidates += (wifi?.getAllByName(host) ?: InetAddress.getAllByName(host)) }
            if (wifi != null) {
                cm.getLinkProperties(wifi)?.routes
                    ?.firstOrNull { it.isDefaultRoute && it.gateway != null }
                    ?.gateway?.let { if (it !in candidates) candidates += it }
            }
            if (candidates.isEmpty()) error("Can't find the car. Is the phone on the car's Wi-Fi hotspot?")

            var last: Exception? = null
            for (address in candidates) {
                try {
                    val socket = wifi?.socketFactory?.createSocket() ?: Socket()
                    socket.connect(InetSocketAddress(address, port), 5000)
                    return TelnetShell(socket, address)
                } catch (e: Exception) {
                    last = e
                }
            }
            error("The car refused telnet on port $port (${last?.message}). Tried ${candidates.joinToString { it.hostAddress ?: "?" }}.")
        }
    }
}
