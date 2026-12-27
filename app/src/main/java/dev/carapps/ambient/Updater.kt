package dev.carapps.ambient

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Gets new versions from the "ambient-latest" release on GitHub. The release carries a small
 * ambient.json (made from app/release.json by the Build APK workflow) and the APK it describes.
 * It reads the files themselves and not GitHub's API, whose hourly limit is shared by everybody
 * behind the same mobile network.
 */
class Updater(context: Context) {

    class Release(val versionCode: Int, val versionName: String, val title: String, val teaser: String, val apk: String, val size: Long, val sha256: String)

    sealed class Answer {
        class Newer(val release: Release) : Answer()
        object UpToDate : Answer()
        class Failed(val why: String) : Answer()
    }

    /** How an install is going. After [NeedsPermission] and [Blocked] the APK is downloaded and kept. */
    sealed class Step {
        class Downloading(val percent: Int) : Step()
        object Installing : Step()
        object NeedsPermission : Step()
        class Blocked(val why: String) : Step()
        class Failed(val why: String) : Step()
        object Cancelled : Step()
    }

    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val file get() = File(context.cacheDir, "update.apk")
    @Volatile private var busy = false

    @Suppress("DEPRECATION")
    val installedCode: Int get() = context.packageManager.getPackageInfo(context.packageName, 0).versionCode
    val installedName: String get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"

    /** Asks what the newest version is; [onAnswer] runs on the main thread. */
    fun check(onAnswer: (Answer) -> Unit) {
        thread(name = "update-check", isDaemon = true) {
            val a = try {
                val r = parse(open("$BASE/ambient.json").let { c -> c.inputStream.bufferedReader().use { it.readText() } })
                if (r.versionCode > installedCode) Answer.Newer(r) else Answer.UpToDate
            } catch (e: Exception) {
                Answer.Failed(plain(e))
            }
            main.post { onAnswer(a) }
        }
    }

    /** Downloads [r], checks that it arrived whole, and hands it to Android, which asks before updating. */
    fun install(r: Release, onStep: (Step) -> Unit) {
        if (busy) return
        busy = true
        fun say(s: Step) = main.post { onStep(s) }
        thread(name = "update", isDaemon = true) {
            try {
                if (!file.exists() || hash(file) != r.sha256) download(r) { say(Step.Downloading(it)) }
                if (hash(file) != r.sha256) { file.delete(); say(Step.Failed("the download was damaged. Try again.")); return@thread }
                say(Step.Installing)
                if (!context.packageManager.canRequestPackageInstalls()) say(Step.NeedsPermission)
                else commit(::say)
            } catch (e: Exception) {
                say(Step.Failed(plain(e)))
            } finally {
                busy = false
            }
        }
    }

    /** Android's own switch for letting this app install updates. */
    fun permissionScreen() = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))

    /** Puts the downloaded APK in Downloads, for the file explorer. Returns its name, or null. */
    fun saveForFileExplorer(r: Release): String? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !file.exists()) return null
        val name = r.apk
        val all = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        context.contentResolver.delete(all, MediaStore.Downloads.DISPLAY_NAME + "=?", arrayOf(name))
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = context.contentResolver.insert(all, v) ?: return null
        context.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        name
    }.getOrNull()

    // ---------- Inside ----------

    private fun download(r: Release, onPercent: (Int) -> Unit) {
        val part = File(context.cacheDir, "update.part")
        val c = open("$BASE/${r.apk}")
        var last = -1
        c.inputStream.use { input ->
            part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var got = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    got += n
                    val p = if (r.size > 0) (got * 100 / r.size).toInt().coerceAtMost(100) else 0
                    if (p != last) { last = p; onPercent(p) }
                }
            }
        }
        file.delete()
        check(part.renameTo(file)) { "there is no room to save it" }
    }

    private fun commit(say: (Step) -> Unit) {
        val installer = context.packageManager.packageInstaller
        // Leftovers of an earlier try that was never answered.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) })
        installer.openSession(id).use { s ->
            s.openWrite("sekka.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            listen(id, say)
            val i = Intent(ACTION_RESULT).setPackage(context.packageName)
            // Android fills in the result, so the intent has to be changeable (the default before Android 12).
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(context, id, i, flags).intentSender)
        }
    }

    private fun listen(id: Int, say: (Step) -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != id) return
                when (val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        val shown = ask != null && runCatching { context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                        if (shown) return // the real answer comes in a second broadcast
                        say(Step.Blocked("it has no installer window"))
                    }
                    PackageInstaller.STATUS_FAILURE_ABORTED -> say(Step.Cancelled)
                    PackageInstaller.STATUS_SUCCESS -> {}
                    else -> say(Step.Blocked(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "code $status"))
                }
                runCatching { context.unregisterReceiver(this) }
            }
        }
        context.registerReceiver(receiver, IntentFilter(ACTION_RESULT), null, main)
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        useCaches = false
        val code = responseCode
        if (code != 200) { disconnect(); throw java.io.IOException(if (code == 404) "no update has been published yet" else "GitHub answered $code") }
    }

    companion object {
        private const val BASE = "https://github.com/islamamrr/cityray-ambient/releases/download/ambient-latest"
        private const val ACTION_RESULT = "dev.carapps.ambient.INSTALL_RESULT"
        /** PendingIntent.FLAG_MUTABLE, which only has a name from Android 12. */
        private const val MUTABLE = 0x02000000

        internal fun parse(text: String): Release = JSONObject(text).run {
            Release(getInt("versionCode"), getString("versionName"), optString("title"), optString("teaser"), getString("apk"), optLong("size"), getString("sha256"))
        }

        internal fun hash(f: File): String {
            val d = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s -> val buf = ByteArray(64 * 1024); while (true) { val n = s.read(buf); if (n < 0) break; d.update(buf, 0, n) } }
            return d.digest().joinToString("") { "%02x".format(it) }
        }

        private fun plain(e: Exception) = when (e) {
            is java.net.UnknownHostException, is java.net.ConnectException -> "no internet"
            is java.net.SocketTimeoutException -> "the connection is too slow"
            is javax.net.ssl.SSLException -> "no secure connection. Check the clock and time zone on the car screen."
            else -> e.message ?: e.javaClass.simpleName
        }
    }
}
