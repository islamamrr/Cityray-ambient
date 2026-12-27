package dev.carapps.ambient

import android.app.Activity
import android.app.AlertDialog

/** The windows of "Check for updates": looking, what is new, the download, and Android's own question. */
class UpdateScreen(private val activity: Activity, private val updater: Updater) {

    private var open: AlertDialog? = null
    private var turn = 0 // an answer to a window that was closed is ignored

    fun check() {
        val mine = say("Check for updates", "Looking for a new version…", "Close" to {})
        updater.check { a ->
            if (mine != turn || gone()) return@check
            when (a) {
                is Updater.Answer.Newer -> offer(a.release)
                Updater.Answer.UpToDate -> say("You're up to date", "Version ${updater.installedName} is the newest.", "Close" to {})
                is Updater.Answer.Failed -> say("Couldn't check", sentence(a.why), "Close" to {}, "Try again" to ::check)
            }
        }
    }

    internal fun offer(r: Updater.Release) {
        val mb = if (r.size > 0) "\n\nIt is a ${"%.1f".format(java.util.Locale.US, r.size / 1e6)} MB download." else ""
        say("Version ${r.versionName}: ${r.title}", r.teaser + mb, "Later" to {}, "Update now" to { install(r) })
    }

    private fun install(r: Updater.Release) {
        val mine = say("Version ${r.versionName}", "Starting the download…", "Hide" to {})
        updater.install(r) { s -> if (!gone()) step(r, s, mine) }
    }

    private fun step(r: Updater.Release, s: Updater.Step, mine: Int) {
        when (s) {
            is Updater.Step.Downloading -> if (mine == turn) open?.setMessage("Downloading, ${s.percent}%")
            Updater.Step.Installing -> if (mine == turn) open?.setMessage("Android will ask you to confirm. Your settings and album stay.")
            Updater.Step.NeedsPermission -> say(
                "One switch first", "Android wants your permission for this app to install its own updates. Switch it on, come back, and tap Update now.",
                "Later" to {}, "Open the switch" to {
                    val shown = runCatching { activity.startActivity(updater.permissionScreen()) }.isSuccess
                    if (shown) offer(r) else byHand(r, "This screen doesn't have that switch.")
                },
            )
            is Updater.Step.Blocked -> byHand(r, "The car screen wouldn't install it from here (${s.why}).")
            is Updater.Step.Failed -> say("Couldn't update", sentence(s.why), "Close" to {}, "Try again" to { install(r) })
            Updater.Step.Cancelled -> say("Not updated", "You can do it any time from here.", "Close" to {})
        }
    }

    /** The way that always works: the file explorer. */
    private fun byHand(r: Updater.Release, why: String) {
        val name = updater.saveForFileExplorer(r)
        say("Install it by hand", if (name != null) "$why\n\nIt is saved in Downloads as $name. Open it with the file explorer." else "$why\n\nIt couldn't be saved in Downloads either.", "Close" to {})
    }

    private fun gone() = activity.isFinishing || activity.isDestroyed

    private fun sentence(s: String) = s.replaceFirstChar { it.uppercase() }.trimEnd('.') + "."

    /** Swaps the window for a new one and returns its turn. */
    private fun say(title: String, body: String, no: Pair<String, () -> Unit>, yes: Pair<String, () -> Unit>? = null): Int {
        runCatching { open?.dismiss() }
        val mine = ++turn
        open = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setMessage(body)
            .setNegativeButton(no.first) { _, _ -> no.second() }
            .apply { if (yes != null) setPositiveButton(yes.first) { _, _ -> yes.second() } }
            .setOnDismissListener { if (mine == turn) { turn++; open = null } }
            .show()
        return mine
    }
}
