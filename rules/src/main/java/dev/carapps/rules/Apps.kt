package dev.carapps.rules

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Process
import android.os.SystemClock
import android.view.KeyEvent

/** Opening apps, naming them, and finding which one is in front. */
object Apps {

    data class App(val pkg: String, val label: String)

    /** Every app with a launcher icon, sorted by name. */
    fun launchable(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0)
            .map { App(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
    }

    fun label(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrElse { "$pkg (not installed)" }

    fun isInstalled(ctx: Context, pkg: String): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    /**
     * Opens [pkg]'s launcher activity. From the background this only works when Android lets us
     * start activities from the background, which on Android 10+ means "draw over other apps"
     * is granted. Returns an error text, or null on success (as far as we can tell).
     */
    fun open(ctx: Context, pkg: String): String? {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return "$pkg is not installed"
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            ctx.startActivity(intent)
            null
        } catch (t: Throwable) {
            t.javaClass.simpleName + ": " + (t.message ?: "")
        }
    }

    /** Presses media Play once. It goes to whichever app owns the active media session. */
    fun pressPlay(ctx: Context) {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
    }

    /** True when "usage access" is granted, which [foreground] needs. */
    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private var cachedFg: String? = null
    private var cachedAt = 0L
    private var scannedTo = 0L

    /**
     * The package of the activity in front, or null if unknown (no usage access, or no activity
     * changes seen yet). Reads only the events since the last call, so it is cheap to call often.
     */
    fun foreground(ctx: Context): String? {
        if (!hasUsageAccess(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val from = if (scannedTo == 0L || now - scannedTo > 60 * 60_000L) now - 6 * 60 * 60_000L else scannedTo - 2_000L
        val events = runCatching { usm.queryEvents(from, now) }.getOrNull() ?: return cachedFg
        val e = UsageEvents.Event()
        var latest: String? = null
        var latestAt = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.timeStamp >= latestAt) {
                latest = e.packageName
                latestAt = e.timeStamp
            }
        }
        scannedTo = now
        if (latest != null && latestAt >= cachedAt) {
            cachedFg = latest
            cachedAt = latestAt
        }
        return cachedFg
    }

}
