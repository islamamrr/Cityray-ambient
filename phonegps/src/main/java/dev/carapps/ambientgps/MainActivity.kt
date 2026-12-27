package dev.carapps.ambientgps

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

/** Setup screen: pick the car, allow location "all the time", see what is being sent. */
class MainActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var perms: TextView
    private lateinit var allowBtn: Button

    private val tick = object : Runnable {
        override fun run() { refresh(); main.postDelayed(this, 1000L) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        col.addView(TextView(this).apply {
            text = "Sends this phone's location to the Ambient and Fog of War apps in the car, over Bluetooth. " +
                "It starts by itself when the car's Bluetooth connects and stops when it disconnects."
            textSize = 16f
        })

        perms = TextView(this).apply { textSize = 15f; setPadding(0, pad, 0, 0) }
        col.addView(perms)
        allowBtn = Button(this).apply { setOnClickListener { askNext() } }
        col.addView(allowBtn)

        col.addView(TextView(this).apply { text = "Your car:"; textSize = 15f; setPadding(0, pad, 0, 0) })
        val group = RadioGroup(this)
        val bt = BluetoothAdapter.getDefaultAdapter()
        val devices = runCatching { bt?.bondedDevices?.sortedBy { it.name ?: "" } }.getOrNull().orEmpty()
        val chosen = Link.carAddress(this)
        for (d in devices) {
            val rb = RadioButton(this).apply {
                text = (d.name ?: d.address)
                id = android.view.View.generateViewId()
                isChecked = d.address == chosen
                setOnClickListener { Link.setCar(this@MainActivity, d.address, d.name ?: d.address) }
            }
            group.addView(rb)
        }
        if (devices.isEmpty()) group.addView(TextView(this).apply { text = "No paired Bluetooth devices found." })
        col.addView(group)

        col.addView(CheckBox(this).apply {
            text = "Start by itself when the car connects"
            isChecked = Link.autoStart(this@MainActivity)
            setOnCheckedChangeListener { _, on -> Link.setAutoStart(this@MainActivity, on) }
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START }
        row.addView(Button(this).apply { text = "Start now"; setOnClickListener { GpsService.start(this@MainActivity) } })
        row.addView(Button(this).apply { text = "Stop"; setOnClickListener { GpsService.stop(this@MainActivity) } })
        col.addView(row)

        status = TextView(this).apply { textSize = 15f; setPadding(0, pad, 0, 0) }
        col.addView(status)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() { super.onResume(); main.post(tick) }
    override fun onPause() { main.removeCallbacks(tick); super.onPause() }

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun refresh() {
        val fine = has(Manifest.permission.ACCESS_FINE_LOCATION)
        val always = Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        perms.text = when {
            !fine -> "Step 1: allow location."
            !always -> "Step 2: set location to \"Allow all the time\", so it works with the screen off."
            else -> "Location: allowed all the time. ✓"
        }
        allowBtn.text = when { !fine -> "Allow location"; !always -> "Open location settings"; else -> "Location settings" }
        status.text = "Status: ${Link.status}\nPositions sent: ${Link.sent}" +
            (if (Link.lastFix.isNotEmpty()) "\nLast position: ${Link.lastFix}" else "")
    }

    private fun askNext() {
        when {
            !has(Manifest.permission.ACCESS_FINE_LOCATION) ->
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
            else -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }
}
