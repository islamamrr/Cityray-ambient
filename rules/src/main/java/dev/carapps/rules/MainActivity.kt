package dev.carapps.rules

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.carapps.car.CarDecode

/**
 * The settings screen: status and permissions, the rule list, the music app choice, the one-time
 * adb commands, and a live log. Built in code, sized for the Cityray's tall 13" screen.
 */
class MainActivity : Activity() {

    private lateinit var store: RuleStore
    private lateinit var rules: MutableList<Rule>
    private lateinit var statusText: TextView
    private lateinit var permsBox: LinearLayout
    private lateinit var rulesBox: LinearLayout
    private lateinit var musicButton: Button
    private lateinit var dreamButton: Button
    private lateinit var logText: TextView
    private val main = Handler(Looper.getMainLooper())

    private val refresher = object : Runnable {
        override fun run() {
            renderStatus()
            main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = RuleStore(this)
        rules = store.load().toMutableList()

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(48))
        }
        col.addView(text("Car Rules", 34f, bold = true))
        col.addView(text("Opens apps by itself when the screen sits idle or the car changes state. Reads car data only.", 17f, MUTED))

        // Master switch
        val master = Switch(this).apply {
            text = "Rules running"
            textSize = 22f
            setTextColor(FG)
            isChecked = store.serviceOn
            setPadding(0, dp(16), 0, dp(8))
            setOnCheckedChangeListener { _, on ->
                store.serviceOn = on
                if (on) RulesService.start(this@MainActivity) else RulesService.stop(this@MainActivity)
            }
        }
        col.addView(master)

        col.addView(header("Status"))
        statusText = text("", 18f, FG)
        col.addView(card(statusText))

        col.addView(header("Permissions"))
        permsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(card(permsBox))

        col.addView(header("Rules"))
        rulesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(rulesBox)
        col.addView(button("+  Add rule") { editRule(null) })

        col.addView(header("Music app"))
        col.addView(text("Requests for \"the music app\" from other apps go here.", 16f, MUTED))
        musicButton = button("") {
            pickApp("Music app") { pkg -> store.musicPackage = pkg; renderPickers() }
        }
        col.addView(musicButton)

        col.addView(header("Screensaver (optional)"))
        col.addView(text("If you turn on the screensaver route with adb, it opens this app:", 16f, MUTED))
        dreamButton = button("") {
            pickApp("Screensaver opens") { pkg -> store.dreamPackage = pkg; renderPickers() }
        }
        col.addView(dreamButton)

        col.addView(header("One-time adb setup"))
        col.addView(text(ADB_SETUP, 15f, FG, mono = true).apply { setTextIsSelectable(true) })
        col.addView(button("Copy commands") {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("adb", ADB_SETUP))
            toast("Copied")
        })

        col.addView(header("Log"))
        logText = text("", 14f, MUTED, mono = true)
        col.addView(card(logText))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG)
            addView(col)
        }
        setContentView(scroll)

        renderRules()
        renderPickers()
        if (store.serviceOn) RulesService.start(this)
    }

    override fun onResume() {
        super.onResume()
        RulesLog.onChange = { renderLog() }
        renderLog()
        renderPerms()
        main.post(refresher)
        // A permission may have just been granted in Settings: let the service retry the overlay.
        if (store.serviceOn) RulesService.start(this, RulesService.ACTION_REFRESH)
    }

    override fun onPause() {
        RulesLog.onChange = null
        main.removeCallbacks(refresher)
        super.onPause()
    }

    // ---- Rendering -------------------------------------------------------------------------

    private fun renderStatus() {
        val s = RulesStatus
        val fg = s.foreground?.let { Apps.label(this, it) } ?: "unknown (needs usage access)"
        statusText.text = buildString {
            append("Service: ").append(if (s.running) "running" else "stopped").append('\n')
            append("Car data: ").append(
                if (s.carConnected) "connected" else (s.carError ?: "not connected")
            ).append('\n')
            append("Gear: ").append(s.gear).append("    Ignition: ").append(s.ignition).append('\n')
            append("Touch watcher: ").append(if (s.touchWatcher) "on" else "off").append('\n')
            append("Idle for: ").append(Rule.formatSeconds(s.idleSeconds.toInt())).append('\n')
            append("In front: ").append(fg)
        }
    }

    private fun renderPerms() {
        permsBox.removeAllViews()
        val pm = getSystemService(PowerManager::class.java)
        permRow(
            "Draw over other apps",
            "Needed to notice touches and to open apps from the background.",
            Settings.canDrawOverlays(this),
        ) {
            startSafely(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        permRow(
            "Ignore battery optimisation",
            "Makes it less likely the head unit stops the service.",
            pm.isIgnoringBatteryOptimizations(packageName),
        ) {
            @Suppress("BatteryLife")
            startSafely(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        permRow(
            "Usage access",
            "Lets rules see which app is in front, so they skip apps you listed and don't reopen what's showing.",
            Apps.hasUsageAccess(this),
        ) {
            startSafely(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }

    private fun permRow(title: String, why: String, granted: Boolean, open: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text((if (granted) "✓  " else "✗  ") + title, 19f, if (granted) OK else WARN, bold = true))
        texts.addView(text(why, 15f, MUTED))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!granted) row.addView(button("Open") { open() })
        permsBox.addView(row)
    }

    private fun renderRules() {
        rulesBox.removeAllViews()
        if (rules.isEmpty()) rulesBox.addView(text("No rules yet.", 17f, MUTED))
        for (r in rules) {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val sw = Switch(this).apply {
                text = r.trigger.label
                textSize = 20f
                setTextColor(FG)
                isChecked = r.enabled
                setOnCheckedChangeListener { _, on -> replace(r.copy(enabled = on)) }
            }
            box.addView(sw)
            box.addView(text(r.summary { Apps.label(this, it) }, 16f, MUTED))
            if (r.skipWhenInFront.isNotEmpty()) {
                box.addView(text("Not over: " + r.skipWhenInFront.joinToString { Apps.label(this, it) }, 15f, MUTED))
            }
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(button("Edit") { editRule(r) })
            actions.addView(button("Test in 10 s") {
                RulesService.start(this, RulesService.ACTION_TEST) {
                    putExtra(RulesService.EXTRA_PKG, r.targetPackage)
                    putExtra(RulesService.EXTRA_DELAY, 10)
                }
                toast("Go to another app now. ${Apps.label(this, r.targetPackage)} should open in 10 s.")
            })
            box.addView(actions)
            rulesBox.addView(card(box))
        }
    }

    private fun renderPickers() {
        musicButton.text = Apps.label(this, store.musicPackage)
        dreamButton.text = Apps.label(this, store.dreamPackage)
    }

    private fun renderLog() {
        logText.text = RulesLog.all().joinToString("\n").ifEmpty { "Nothing yet." }
    }

    // ---- Editing ---------------------------------------------------------------------------

    private fun replace(r: Rule) {
        val i = rules.indexOfFirst { it.id == r.id }
        if (i >= 0) rules[i] = r else rules += r
        store.save(rules)
        renderRules()
    }

    private fun editRule(existing: Rule?) {
        var draft = existing ?: Rule(
            id = "r" + System.currentTimeMillis(),
            trigger = Trigger.GEAR_TO,
            gear = CarDecode.Gear.D,
            targetPackage = store.musicPackage,
        )
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }

        form.addView(label("When"))
        val triggerSpin = spinner(Trigger.entries.map { it.label }, draft.trigger.ordinal)
        form.addView(triggerSpin)

        val idleLabel = label("Seconds without a touch")
        val idleField = number(draft.idleSeconds)
        val gearLabel = label("Gear")
        val gears = listOf(CarDecode.Gear.P, CarDecode.Gear.R, CarDecode.Gear.N, CarDecode.Gear.D)
        val gearSpin = spinner(gears.map { it.name }, gears.indexOf(draft.gear).coerceAtLeast(0))
        form.addView(idleLabel); form.addView(idleField)
        form.addView(gearLabel); form.addView(gearSpin)

        fun showTriggerFields() {
            val t = Trigger.entries[triggerSpin.selectedItemPosition]
            val idle = if (t == Trigger.IDLE) View.VISIBLE else View.GONE
            val gear = if (t == Trigger.GEAR_TO) View.VISIBLE else View.GONE
            idleLabel.visibility = idle; idleField.visibility = idle
            gearLabel.visibility = gear; gearSpin.visibility = gear
        }
        triggerSpin.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) = showTriggerFields()
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        showTriggerFields()

        form.addView(label("Only if"))
        val condSpin = spinner(GearCondition.entries.map { it.label }, draft.condition.ordinal)
        form.addView(condSpin)

        form.addView(label("Open"))
        val appButton = button(Apps.label(this, draft.targetPackage)) {}
        appButton.setOnClickListener {
            pickApp("Open which app?") { pkg ->
                draft = draft.copy(targetPackage = pkg)
                appButton.text = Apps.label(this, pkg)
            }
        }
        form.addView(appButton)

        form.addView(label("Wait first (seconds)"))
        val delayField = number(draft.delaySeconds)
        form.addView(delayField)

        val play = CheckBox(this).apply {
            text = "Then press Play"
            textSize = 18f
            isChecked = draft.pressPlay
        }
        form.addView(play)

        form.addView(label("Don't open over these apps"))
        val skipButton = button(skipText(draft.skipWhenInFront)) {}
        skipButton.setOnClickListener {
            pickApps(draft.skipWhenInFront) { set ->
                draft = draft.copy(skipWhenInFront = set)
                skipButton.text = skipText(set)
            }
        }
        form.addView(skipButton)

        val dlg = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "New rule" else "Edit rule")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Save") { _, _ ->
                val t = Trigger.entries[triggerSpin.selectedItemPosition]
                replace(
                    draft.copy(
                        trigger = t,
                        idleSeconds = idleField.text.toString().toIntOrNull()?.coerceIn(15, 3600) ?: 90,
                        gear = gears[gearSpin.selectedItemPosition],
                        condition = GearCondition.entries[condSpin.selectedItemPosition],
                        delaySeconds = delayField.text.toString().toIntOrNull()?.coerceIn(0, 120) ?: 0,
                        pressPlay = play.isChecked,
                    )
                )
            }
            .setNegativeButton("Cancel", null)
        if (existing != null) {
            dlg.setNeutralButton("Delete") { _, _ ->
                rules.removeAll { it.id == existing.id }
                store.save(rules)
                renderRules()
            }
        }
        dlg.show()
    }

    private fun skipText(set: Set<String>) =
        if (set.isEmpty()) "None" else set.joinToString { Apps.label(this, it) }

    private fun pickApp(title: String, onPick: (String) -> Unit) {
        val apps = Apps.launchable(this)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(apps.map { it.label }.toTypedArray()) { _, i -> onPick(apps[i].pkg) }
            .show()
    }

    private fun pickApps(current: Set<String>, onDone: (Set<String>) -> Unit) {
        val apps = Apps.launchable(this)
        val checked = apps.map { it.pkg in current }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle("Don't open over")
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Done") { _, _ ->
                onDone(apps.filterIndexed { i, _ -> checked[i] }.map { it.pkg }.toSet())
            }
            .show()
    }

    // ---- Small view helpers ----------------------------------------------------------------

    private fun startSafely(i: Intent) {
        runCatching { startActivity(i) }.onFailure {
            toast("This screen isn't available on the head unit. Use the adb commands below.")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float, color: Int = FG, bold: Boolean = false, mono: Boolean = false) =
        TextView(this).apply {
            text = s
            textSize = size
            setTextColor(color)
            typeface = when {
                mono -> Typeface.MONOSPACE
                bold -> Typeface.DEFAULT_BOLD
                else -> Typeface.DEFAULT
            }
            setPadding(0, dp(2), 0, dp(2))
        }

    private fun header(s: String) = text(s, 24f, ACCENT, bold = true).apply { setPadding(0, dp(28), 0, dp(8)) }

    private fun label(s: String) = text(s, 16f, Color.GRAY).apply { setPadding(0, dp(12), 0, 0) }

    private fun card(child: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        background = GradientDrawable().apply {
            setColor(CARD)
            cornerRadius = dp(14).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(12) }
        addView(child)
    }

    private fun button(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        textSize = 18f
        isAllCaps = false
        minHeight = dp(56)
        setOnClickListener { onClick() }
    }

    private fun spinner(items: List<String>, selected: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected)
    }

    private fun number(v: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(v.toString())
        textSize = 18f
    }

    companion object {
        private val BG = Color.parseColor("#0B0F18")
        private val CARD = Color.parseColor("#161C2A")
        private val FG = Color.parseColor("#E8ECF4")
        private val MUTED = Color.parseColor("#8E98AD")
        private val ACCENT = Color.parseColor("#FF5A36")
        private val OK = Color.parseColor("#5BD68A")
        private val WARN = Color.parseColor("#FFB547")

        /** Same commands as rules/README.md. */
        val ADB_SETUP = """
            # 1. Open apps from the background + see touches
            adb shell appops set dev.carapps.rules SYSTEM_ALERT_WINDOW allow
            # 2. Keep the service alive
            adb shell dumpsys deviceidle whitelist +dev.carapps.rules
            adb shell cmd appops set dev.carapps.rules RUN_IN_BACKGROUND allow
            adb shell cmd appops set dev.carapps.rules RUN_ANY_IN_BACKGROUND allow
            # 3. See which app is in front (optional)
            adb shell appops set dev.carapps.rules GET_USAGE_STATS allow
            # 4. Start it once (later it starts at boot)
            adb shell am start -n dev.carapps.rules/.MainActivity
        """.trimIndent()
    }
}
