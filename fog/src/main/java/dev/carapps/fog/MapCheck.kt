package dev.carapps.fog

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLException
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Finds out why the map isn't loading: tries the internet and one real map picture, step by
 * step, and says what failed. The picture is of the whole world, so it gives nothing away.
 */
object MapCheck {

    /** [verdict] fits on one line; [details] is meant for a photo of the screen. */
    class Report(val ok: Boolean, val verdict: String, val details: String)

    private class Step(val ok: Boolean, val text: String, val error: Throwable? = null)

    @Volatile private var running = false

    /** Runs in the background; [done] is called on the main thread. False if one is already running. */
    fun run(context: Context, done: (Report) -> Unit): Boolean {
        if (running) return false
        running = true
        WebTrust.install()
        val app = context.applicationContext
        thread(name = "map-check", isDaemon = true) {
            val r = try {
                check(app)
            } catch (e: Exception) {
                Report(false, "The check itself failed", describe(e))
            } finally {
                running = false
            }
            Log.i("FogMap", r.verdict + ". " + r.details.replace("\n\n", " | "))
            Handler(Looper.getMainLooper()).post { done(r) }
        }
        return true
    }

    /** The real time minus the screen's, from the last server that answered. */
    @Volatile private var clockGap: Long? = null

    private fun noteTime(h: HttpURLConnection) {
        val date = h.date
        if (date > 0) clockGap = date - System.currentTimeMillis()
    }

    private fun check(c: Context): Report {
        clockGap = null
        val network = network(c)
        val dns = step {
            "found, " + InetAddress.getAllByName(HOST).take(3).joinToString { it.hostAddress ?: "?" }
        }
        val map = step { picture(c) }
        val other = step {
            val h = open("https://www.gstatic.com/generate_204", c)
            try { "answers (${h.responseCode})".also { noteTime(h) } } finally { h.disconnect() }
        }
        val now = System.currentTimeMillis()
        val clock = ScreenClock.problem(clockGap?.let { now + it }, now,
            TimeZone.getDefault().getOffset(now) / 3_600_000.0, Fog.lastFix?.longitude)
        val clockWrong = abs(clockGap ?: 0L) > 10 * 60_000L
        val verdict = when {
            map.ok && clockWrong -> "The map server works, but the screen's clock is wrong"
            map.ok -> "The map server works"
            !network.ok && !other.ok -> "The screen has no internet"
            !other.ok -> "Connected, but the internet doesn't answer"
            map.error is SSLException && clockWrong -> "The screen's clock is wrong, which blocks the map"
            map.error is SSLException -> "The secure connection to the map server failed"
            !dns.ok -> "The map server's address can't be found"
            else -> "Internet works, but the map server refuses"
        }
        val utc = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        return Report(
            map.ok, verdict,
            listOfNotNull(
                clock,
                "Network: ${network.text}",
                "Map server address: ${dns.text}",
                "Map picture: ${map.text}",
                "Another site: ${other.text}",
                "Screen's clock: $utc UTC, zone ${TimeZone.getDefault().id}",
            ).joinToString("\n\n"),
        )
    }

    private fun network(c: Context): Step {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return Step(false, "none")
        val kind = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "wired"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth"
            else -> "other"
        }
        val valid = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return Step(valid, kind + if (valid) ", internet confirmed" else ", internet not confirmed")
    }

    private fun picture(c: Context): String {
        val start = System.currentTimeMillis()
        val h = open("https://$HOST/0/0/0.png", c)
        try {
            val code = h.responseCode
            noteTime(h)
            if (code != 200) error("server answered $code ${h.responseMessage ?: ""}")
            val bytes = h.inputStream.use { it.readBytes() }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: error("got ${bytes.size} bytes of ${h.contentType}, not a picture")
            return "loaded, ${bytes.size / 1024} KB in ${System.currentTimeMillis() - start} ms"
        } finally {
            h.disconnect()
        }
    }

    private fun open(url: String, c: Context) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        useCaches = false
        setRequestProperty("User-Agent", c.packageName)
    }

    private fun step(block: () -> String): Step = try {
        Step(true, block())
    } catch (e: Exception) {
        Step(false, "failed. " + describe(e), e)
    }

    /** The error and what caused it, since the useful part is often the cause. */
    private fun describe(e: Throwable): String =
        generateSequence(e) { it.cause }.take(4).map { it.javaClass.simpleName + ": " + (it.message ?: "").take(160) }
            .distinct().joinToString(" ← ")

    private const val HOST = "tile.openstreetmap.org"
}
