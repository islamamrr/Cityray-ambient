package dev.carapps.installer

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Phone app that installs APKs on the Cityray head unit with button presses:
 * the Termux guide's steps (telnet android.local, ls /storage, pm install) without Termux,
 * and with every result read back from the car.
 */
class MainActivity : Activity() {

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var shell: TelnetShell? = null
    private var usbId: String? = null
    private var apkDir: String? = null
    private var apks: List<String> = emptyList()

    private lateinit var hostField: EditText
    private lateinit var folderField: EditText
    private lateinit var status: TextView
    private lateinit var log: TextView
    private lateinit var logScroll: ScrollView
    private val buttons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        say("Join the car's Wi-Fi hotspot, plug the USB stick into the car, then press 1.")
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.execute { shell?.close() }
        worker.shutdown()
    }

    // ---- Steps ----------------------------------------------------------------------------

    private fun connect() = task("Connecting") {
        shell?.close()
        shell = null
        val s = TelnetShell.connect(this, hostField.text.toString().trim().ifEmpty { "android.local" })
        val id = s.run("id")
        shell = s
        log("Connected to ${s.address.hostAddress}\n${id.output}")
        if (!id.output.contains("uid=0")) log("Note: this shell isn't root, so installs may fail.")
        "Connected ✅"
    }

    private fun findApps() = task("Looking for the USB stick") {
        val s = need()
        val listing = s.run("ls /storage").output
        log("/storage: ${listing.replace('\n', ' ')}")
        val ids = USB_ID.findAll(listing).map { it.value }.distinct().toList()
        if (ids.isEmpty()) error("No USB stick found. Plug it into the car (try the other port), wait 10 s and press 2 again.")

        val folder = folderField.text.toString().trim().trim('/')
        // Use the first stick that has the folder; with no folder name, the stick's top level.
        for (id in ids) {
            val dir = if (folder.isEmpty()) "/storage/$id" else "/storage/$id/$folder"
            val found = s.run("ls -1 \"$dir\"").output.lines()
                .map { it.trim() }
                .filter { it.endsWith(".apk", ignoreCase = true) && !it.startsWith(".") }
            if (found.isNotEmpty()) {
                usbId = id
                apkDir = dir
                apks = found.sorted()
                log("Found ${found.size} apps in $dir:\n" + apks.joinToString("\n") { "  • $it" })
                return@task "USB $id: ${found.size} apps ✅"
            }
        }
        error("No .apk files in folder \"$folder\" on ${ids.joinToString()}. Check the folder name, or clear it to use the stick's top level.")
    }

    private fun pickAndInstall() {
        if (apks.isEmpty()) {
            say("Press 2 first to find the apps.")
            return
        }
        val labels = apks.map { if (risky(it)) "$it  (not recommended)" else it }.toTypedArray()
        val checked = BooleanArray(apks.size) { !risky(apks[it]) }
        AlertDialog.Builder(this)
            .setTitle("Apps to install")
            .setMultiChoiceItems(labels, checked) { _, which, on -> checked[which] = on }
            .setPositiveButton("Install") { _, _ ->
                val chosen = apks.filterIndexed { i, _ -> checked[i] }
                if (chosen.isNotEmpty()) install(chosen)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun install(chosen: List<String>) = task("Installing") {
        val s = need()
        val dir = apkDir ?: error("Press 2 first.")
        val failed = mutableListOf<String>()
        chosen.forEachIndexed { i, apk ->
            setStatus("Installing ${i + 1} / ${chosen.size}: $apk")
            log("Installing $apk ...")
            // Big APKs straight from USB can take a while; wait for the real answer.
            val r = s.run("pm install -r -g \"$dir/$apk\"", timeoutMs = 300_000)
            val answer = r.output.lines().lastOrNull { it.isNotBlank() } ?: "(no answer)"
            val good = r.ok && r.output.contains("Success")
            log(if (good) "  ✅ $answer" else "  ❌ ${r.output.ifBlank { answer }}${if (r.exitCode == null) " (timed out)" else ""}")
            if (!good) failed += apk
        }
        if (failed.isEmpty()) "All ${chosen.size} installed ✅ Restart the screen (5)."
        else "${chosen.size - failed.size} of ${chosen.size} installed. Failed: ${failed.joinToString()}"
    }

    /**
     * The optional "fix_accessibility" script, run directly instead of saved to /sdcard.
     * It only adds services and doze exemptions for apps that are installed, and keeps the
     * services that are already on, instead of replacing the whole list.
     */
    private fun fixAccessibility() = task("Turning on accessibility services") {
        val s = need()
        val installed = s.run("pm list packages").output.lines()
            .map { it.removePrefix("package:").trim() }.toSet()
        val current = s.run("settings get secure enabled_accessibility_services").output.trim()
            .takeUnless { it == "null" || it.isEmpty() }
            ?.split(':')?.filter { it.isNotBlank() } ?: emptyList()
        val wanted = ACCESSIBILITY_SERVICES.filter { it.substringBefore('/') in installed }
        val merged = (current + wanted).distinct()
        if (wanted.isEmpty()) log("None of the accessibility apps are installed.")
        else {
            s.run("settings put secure enabled_accessibility_services ${merged.joinToString(":")}")
            s.run("settings put secure accessibility_enabled 1")
            log("Accessibility on for:\n" + wanted.joinToString("\n") { "  • ${it.substringBefore('/')}" })
        }
        val exempt = DOZE_WHITELIST.filter { it in installed }
        exempt.forEach { s.run("dumpsys deviceidle whitelist +$it") }
        if (exempt.isNotEmpty()) log("Kept awake in the background: ${exempt.joinToString()}")
        START_AFTER.filter { it in installed }.forEach {
            s.run("monkey -p $it -c android.intent.category.LAUNCHER 1")
        }
        "Done ✅ Run this again if it stops working after a restart."
    }

    private fun restart() {
        AlertDialog.Builder(this)
            .setMessage("Restart the car screen now? Only do this while parked.")
            .setPositiveButton("Restart") { _, _ ->
                task("Restarting") {
                    val s = need()
                    // No answer comes back: the screen goes down mid-command.
                    runCatching { s.run("reboot", timeoutMs = 3000) }
                    s.close()
                    shell = null
                    "Restarting. Wait for the screen, then open App Launcher under Three-party application."
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- Plumbing -------------------------------------------------------------------------

    private fun need(): TelnetShell = shell ?: error("Press 1 to connect first.")

    private fun risky(apk: String): Boolean {
        val name = apk.lowercase()
        return RISKY.any { name.contains(it) }
    }

    /** Runs [block] off the main thread; its return value or error goes to the status line. */
    private fun task(what: String, block: () -> String) {
        setBusy(true)
        say("$what…")
        worker.execute {
            val result = try {
                block()
            } catch (e: Exception) {
                if (e !is IllegalStateException) {
                    shell?.close()
                    shell = null
                }
                log("Error: ${e.message}")
                "❌ ${e.message}"
            }
            main.post {
                say(result)
                setBusy(false)
            }
        }
    }

    private fun setStatus(text: String) = main.post { say(text) }

    private fun say(text: String) {
        status.text = text
    }

    private fun log(text: String) = main.post {
        log.append(text + "\n\n")
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun setBusy(busy: Boolean) = buttons.forEach { it.isEnabled = !busy }

    private fun buildUi(): LinearLayout {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "Car Installer"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        })
        hostField = field("Car address", "android.local")
        folderField = field("Folder on the USB stick (empty = top level)", "CR26")
        root.addView(hostField)
        root.addView(folderField)

        root.addView(button("1. Connect to car") { connect() })
        root.addView(button("2. Find USB and apps") { findApps() })
        root.addView(button("3. Install apps") { pickAndInstall() })
        root.addView(button("4. Fix accessibility (optional)") { fixAccessibility() })
        root.addView(button("5. Restart car screen") { restart() })

        status = TextView(this).apply {
            textSize = 16f
            setPadding(0, pad, 0, pad / 2)
        }
        root.addView(status)

        log = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
            setTextColor(Color.LTGRAY)
        }
        logScroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(20, 24, 28))
            setPadding(pad / 2, pad / 2, pad / 2, pad / 2)
            addView(log)
        }
        root.addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        return root
    }

    private fun field(hint: String, value: String) = EditText(this).apply {
        this.hint = hint
        setText(value)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        setOnClickListener { onClick() }
        buttons += this
    }

    companion object {
        /** USB volumes show up in /storage as XXXX-XXXX. */
        private val USB_ID = Regex("\\b[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}\\b")

        /** Unticked by default: the platform-signed Settings app can leave the screen stuck. */
        private val RISKY = listOf("settings", "stealth")

        private val ACCESSIBILITY_SERVICES = listOf(
            "com.iflytek.cutefly.speechclient.hmi/com.iflytek.autofly.access.service.AccessibilityServices",
            "com.geely.screengestureservice/com.geely.screengestureservice.appservice.AppWatcherService",
            "nu.back.button/nu.back.button.service.BackButtonService",
            "com.salat.camrec/com.salat.camrec.presentation.AutoLaunchAccessibilityService",
            "com.cityray.edge/com.cityray.edge.CityRayAccessibilityService",
            "com.salat.gbinder/com.salat.gbinder.GInputBridgeAccessibilityService",
        )

        private val DOZE_WHITELIST = listOf(
            "nu.back.button",
            "com.andrerinas.headunitrevived",
            "com.salat.gbinder",
            "com.google.android.inputmethod.latin",
            "com.salat.camrec",
            "com.cityray.edge",
        )

        /** The script opens gbinder so its services start. Stealth is left out on purpose. */
        private val START_AFTER = listOf("com.salat.gbinder")
    }
}
