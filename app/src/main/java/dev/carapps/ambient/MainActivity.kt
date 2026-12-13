package dev.carapps.ambient

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import dev.carapps.car.CarDecode
import dev.carapps.car.ParkWatcher
import dev.carapps.ambient.scene.Px
import dev.carapps.ambient.scene.RoadTripScene
import dev.carapps.ambient.scene.Weather

class MainActivity : Activity() {

    private lateinit var ambient: AmbientView
    private lateinit var media: MediaWatcher
    private lateinit var park: ParkWatcher
    private lateinit var car: CarWatcher
    private lateinit var trip: TripMeter
    private lateinit var prayers: PrayerTimes
    private lateinit var places: Places
    private lateinit var feed: WeatherFeed
    private lateinit var prefs: SharedPreferences
    private var lastGear = CarDecode.Gear.UNKNOWN
    private var live: WeatherFeed.Live? = null
    private var carTempC = Float.NaN
    private val main = Handler(Looper.getMainLooper())
    private val weatherTick = object : Runnable {
        override fun run() {
            applyWeather()
            main.postDelayed(this, 60_000L)
        }
    }
    private val infoTick = object : Runnable {
        override fun run() {
            updateInfo()
            main.postDelayed(this, 5_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        prefs = getSharedPreferences("ambient", MODE_PRIVATE)

        ambient = AmbientView(this)
        // Road trip is the default look; a theme picked by swiping is remembered.
        ambient.themeIndex = prefs.getInt("theme", 3)
        ambient.dimmed = prefs.getBoolean("dim", false)
        ambient.landscape = prefs.getInt("landscape", -1)
        setContentView(ambient)

        feed = WeatherFeed(this, prefs) { l ->
            live = l
            applyWeather()
        }

        // Optionally leave the screen when the car shifts out of Park, so the driver sees the
        // normal UI. Only a P -> other change triggers it, so a wrong reading can't lock the app out.
        park = ParkWatcher(this) { gear ->
            if (prefs.getBoolean("leave_on_drive", false) && lastGear == CarDecode.Gear.P && gear != CarDecode.Gear.P && gear != CarDecode.Gear.UNKNOWN) {
                moveTaskToBack(true)
            }
            lastGear = gear
        }

        trip = TripMeter(prefs)
        car = CarWatcher(this) { st ->
            val tempChanged = st.tempC != carTempC && !(st.tempC.isNaN() && carTempC.isNaN())
            carTempC = st.tempC
            ambient.carSaysDark = st.dark
            ambient.car = st
            trip.update(st.speedKmh, st.odometerKm, System.currentTimeMillis())
            if (tempChanged) applyWeather()
        }
        places = Places(this, prefs) { p ->
            ambient.placeName = p.name
            ambient.placeAtMs = System.currentTimeMillis()
        }
        prayers = PrayerTimes(prefs, { feed.location() }) { updateInfo() }

        media = MediaWatcher(this) { np -> ambient.setNowPlaying(np, media.hasAccess()) }

        ambient.listener = object : AmbientView.Listener {
            override fun onThemeChanged(theme: Int) {
                prefs.edit().putInt("theme", theme).apply()
            }

            override fun onDimChanged(dimmed: Boolean) {
                prefs.edit().putBoolean("dim", dimmed).apply()
            }

            override fun onPlayPause() = media.playPause()
            override fun onNext() = media.next()
            override fun onPrevious() = media.previous()
            override fun onRequestAccess() = openListenerSettings()
            override fun onOpenSettings() = showSettings()
        }

        if (!prefs.getBoolean("hinted2", false)) {
            ambient.flashMessage("Tap the car  ·  Swipe the road  ·  Hold for settings", 8000)
            prefs.edit().putBoolean("hinted2", true).apply()
        }
        if (liveWeatherOn()) askForLocationOnce()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        media.start()
        park.start()
        car.start()
        places.start()
        prayers.start()
        if (liveWeatherOn()) feed.start()
        main.post(weatherTick)
        main.post(infoTick)
        ambient.invalidate()
    }

    override fun onPause() {
        media.stop()
        park.stop()
        car.stop()
        places.stop()
        prayers.stop()
        feed.stop()
        main.removeCallbacks(weatherTick)
        main.removeCallbacks(infoTick)
        lastGear = CarDecode.Gear.UNKNOWN
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // ---------- Prayer times and trip ----------

    private fun prayersOn() = prefs.getBoolean("prayers", true)

    private fun updateInfo() {
        val now = System.currentTimeMillis()
        val parts = ArrayList<String>()
        if (prayersOn()) {
            val since = prayers.secondsSinceLast(now)
            ambient.prayerAge = since
            val last = prayers.upcoming(now).lastOrNull { it.atMs <= now }
            if (last != null && since < 15 * 60) parts += "${last.name} now"
            else prayers.next(now)?.let { parts += "${it.name} ${clock(it.atMs)}" }
        } else ambient.prayerAge = Double.NaN
        val km = trip.km(now)
        if (!km.isNaN()) parts += "Trip " + (if (km < 100) String.format(java.util.Locale.US, "%.1f", km) else Math.round(km).toString()) + " km"
        ambient.infoLine = parts.joinToString("  ·  ")
    }

    private fun clock(ms: Long): String =
        android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(ms))

    // ---------- Weather ----------

    private fun liveWeatherOn() = prefs.getBoolean("live_weather", true)

    /**
     * Live weather wins when it's on and we have a recent reading. Otherwise the offline
     * choice: a fixed weather, or "Auto", a calm mix that changes every half hour.
     */
    private fun applyWeather() {
        val l = live
        if (liveWeatherOn() && l != null && System.currentTimeMillis() - l.fetchedAt < WeatherFeed.MAX_AGE_MS) {
            ambient.weather = l.weather
            ambient.windKmh = l.windKmh
            ambient.weatherSource = "live"
            ambient.outsideTempC = if (carTempC.isNaN()) l.tempC else carTempC
            return
        }
        ambient.weatherSource = ""
        ambient.outsideTempC = carTempC
        ambient.windKmh = 10f
        val choice = prefs.getString("offline_weather", "AUTO") ?: "AUTO"
        ambient.weather = if (choice == "AUTO") autoWeather() else runCatching { Weather.valueOf(choice) }.getOrDefault(Weather.CLEAR)
    }

    private fun autoWeather(): Weather {
        val block = (System.currentTimeMillis() / (30 * 60_000L)).toInt()
        val r = Px.rnd(block, 4242)
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val t = carTempC
        return when {
            !t.isNaN() && t < 2f && r < 0.4f -> Weather.SNOW
            r < 0.55f -> Weather.CLEAR
            r < 0.78f -> Weather.PARTLY_CLOUDY
            r < 0.9f -> Weather.CLOUDY
            r < 0.95f && hour in 5..9 -> Weather.FOG
            r < 0.98f && (t.isNaN() || t < 26f) -> Weather.DRIZZLE
            else -> Weather.PARTLY_CLOUDY
        }
    }

    private fun askForLocationOnce(force: Boolean = false) {
        // Asked again once in 0.7: places need the precise location, not just the rough one.
        if (!force && prefs.getBoolean("asked_location2", false)) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) return
        prefs.edit().putBoolean("asked_location2", true).apply()
        runCatching {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 7)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) {
            places.stop(); places.start()
            feed.refreshNow()
        }
    }

    // ---------- Checks and places ----------

    /** A dialog whose text keeps changing while it is open. */
    private fun liveText(title: String, onShow: (android.widget.TextView) -> Unit, onClose: () -> Unit = {}): AlertDialog {
        val tv = android.widget.TextView(this).apply {
            setPadding(48, 24, 48, 24)
            textSize = 15f
            setTextIsSelectable(true)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(tv) }
        val d = dialog().setTitle(title).setView(scroll).setPositiveButton("Close", null).create()
        d.setOnDismissListener { onClose() }
        d.show()
        onShow(tv)
        return d
    }

    private fun checkInternet() {
        val (lat, lon, place) = feed.location()
        val lines = ArrayList<String>()
        lines += "Testing now…"
        val shownNow = "The scene shows now: ${ambient.weather.label}, " +
            (if (ambient.weatherSource == "live") "from the live reading" else "from the offline choice") +
            (live?.let { " (last live reading ${clock(it.fetchedAt)}: ${it.weather.label})" } ?: " (no live reading yet)")
        liveText("Internet and data", { tv ->
            fun show() { tv.text = (lines + listOf("", shownNow, "Weather: ${feed.status.ifEmpty { "no try yet" }}", "Prayer times: ${prayers.status.ifEmpty { "nothing downloaded yet" }}")).joinToString("\n\n") }
            show()
            ConnectionCheck.run(this, lat, lon, place, { line ->
                if (lines.firstOrNull() == "Testing now…") lines.clear()
                lines += line
                show()
            }) {
                lines += "Done. Live weather and prayer times will refresh now."
                show()
                feed.refreshNow()
                prayers.stop(); prayers.start()
            }
        })
    }

    private fun checkSignals() {
        car.startHunt()
        var ticker: Runnable? = null
        liveText("Car signals", { tv ->
            ticker = object : Runnable {
                override fun run() {
                    tv.text = "Move a window, honk, use the wipers, lights or indicators: what changes shows below.\n\n" +
                        car.diagnostics() + "\n\nCHANGED SINCE THIS OPENED\n" + car.huntReport()
                    main.postDelayed(this, 500L)
                }
            }
            main.post(ticker!!)
        }, onClose = {
            ticker?.let { main.removeCallbacks(it) }
            car.stopHunt()
        })
    }

    private fun showPlaces() {
        val list = places.all()
        val here = places.last
        val fmt = java.util.Locale.US
        val head = when {
            !places.allowed() -> "Location not allowed. Tap 'Allow location'."
            here == null -> "Waiting for a location fix."
            else -> String.format(fmt, "You are at %.5f, %.5f (± %.0f m, %s ago).", here.latitude, here.longitude,
                here.accuracy, ago(here.time))
        } + (places.nearest()?.let { (p, d) -> "\nNearest place: ${p.name}, ${km(d)}." } ?: "")
        val rows = list.map { p -> p.name + (places.distanceTo(p)?.let { "  ·  " + km(it) } ?: "") + (if (p.builtIn) "" else "  (yours)") }
        val actions = listOf("Save this spot as a place…", "Allow location") + rows.map { "Try: $it" }
        dialog().setTitle("Places")
            .setMessage(head + "\n\nWhen the car reaches a place, a welcome sign comes by. Tap a place to see it now.")
            .setPositiveButton("Close", null)
            .setNeutralButton("Save this spot") { _, _ -> saveSpot() }
            .setNegativeButton("Places…") { _, _ ->
                dialog().setTitle("Places").setItems(actions.drop(1).toTypedArray()) { _, which ->
                    if (which == 0) askForLocationOnce(force = true)
                    else {
                        val p = list[which - 1]
                        if (p.builtIn) places.simulate(p)
                        else dialog().setTitle(p.name).setItems(arrayOf("Show its sign now", "Remove it")) { _, w ->
                            if (w == 0) places.simulate(p) else places.remove(p.name)
                        }.show()
                    }
                }.show()
            }
            .show()
    }

    private fun saveSpot() {
        if (places.last == null) {
            android.widget.Toast.makeText(this, "No location yet", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val input = android.widget.EditText(this).apply { hint = "Name, e.g. Home"; setSingleLine() }
        dialog().setTitle("Save this spot").setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "My place" }
                places.saveHere(name)
                android.widget.Toast.makeText(this, "Saved '$name'", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun km(m: Float) = if (m < 1000) "${Math.round(m)} m" else String.format(java.util.Locale.US, "%.1f km", m / 1000)

    private fun ago(t: Long): String {
        val s = (System.currentTimeMillis() - t) / 1000
        return when { s < 90 -> "$s s"; s < 5400 -> "${s / 60} min"; else -> "${s / 3600} h" }
    }

    // ---------- Settings (long-press anywhere) ----------

    private fun showSettings() {
        val offline = prefs.getString("offline_weather", "AUTO") ?: "AUTO"
        val offlineLabel = if (offline == "AUTO") "Auto" else runCatching { Weather.valueOf(offline).label }.getOrDefault("Auto")
        val land = prefs.getInt("landscape", -1)
        val l = live
        val liveNote = when {
            !liveWeatherOn() -> "Off"
            feed.status.isNotEmpty() -> "On, ${feed.status}"
            l != null -> "On (${l.weather.label}, ${l.place})"
            else -> "On (no reading yet)"
        }
        val items = arrayOf(
            "Live weather online: $liveNote",
            "Refresh weather now",
            "Weather when offline: $offlineLabel",
            "Landscape: " + (if (land < 0) "Changing every 20 min" else RoadTripScene.LANDSCAPE_NAMES[land]),
            "Dim the screen: " + (if (ambient.dimmed) "On" else "Off"),
            "Prayer times: " + (if (prayersOn()) "On" else "Off"),
            "Today's prayer times",
            "When I drive off: " + (if (prefs.getBoolean("leave_on_drive", false)) "Hide this screen" else "Keep showing it"),
            "Check internet and data",
            "Check car signals",
            "Places",
        )
        dialog()
            .setTitle("Ambient settings")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val on = !liveWeatherOn()
                        prefs.edit().putBoolean("live_weather", on).apply()
                        if (on) { askForLocationOnce(); feed.start(); feed.refreshNow() } else feed.stop()
                        applyWeather()
                        showSettings()
                    }
                    1 -> {
                        if (!liveWeatherOn()) prefs.edit().putBoolean("live_weather", true).apply()
                        android.widget.Toast.makeText(this, "Checking the weather…", android.widget.Toast.LENGTH_SHORT).show()
                        feed.refreshNow { s -> android.widget.Toast.makeText(this, "Weather $s", android.widget.Toast.LENGTH_LONG).show() }
                    }
                    2 -> pickOfflineWeather()
                    3 -> pickLandscape()
                    4 -> {
                        ambient.dimmed = !ambient.dimmed
                        prefs.edit().putBoolean("dim", ambient.dimmed).apply()
                    }
                    5 -> {
                        prefs.edit().putBoolean("prayers", !prayersOn()).apply()
                        updateInfo()
                        showSettings()
                    }
                    6 -> showText("Prayer times", prayers.upcoming(System.currentTimeMillis()).take(5)
                        .joinToString("\n") { "${it.name}   ${clock(it.atMs)}" } + "\n\n" +
                        (prayers.status.ifEmpty { "Not downloaded yet; calculated on the head unit." }))
                    7 -> {
                        prefs.edit().putBoolean("leave_on_drive", !prefs.getBoolean("leave_on_drive", false)).apply()
                        showSettings()
                    }
                    8 -> checkInternet()
                    9 -> checkSignals()
                    10 -> showPlaces()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun pickOfflineWeather() {
        val values = listOf("AUTO") + Weather.entries.map { it.name }
        val labels = (listOf("Auto (calm, changes every half hour)") + Weather.entries.map { it.label }).toTypedArray()
        val current = values.indexOf(prefs.getString("offline_weather", "AUTO")).coerceAtLeast(0)
        dialog()
            .setTitle("Weather when offline")
            .setSingleChoiceItems(labels, current) { d, which ->
                prefs.edit().putString("offline_weather", values[which]).apply()
                applyWeather()
                d.dismiss()
            }
            .show()
    }

    private fun pickLandscape() {
        val labels = (listOf("Changing every 20 minutes") + RoadTripScene.LANDSCAPE_NAMES).toTypedArray()
        val current = prefs.getInt("landscape", -1) + 1
        dialog()
            .setTitle("Landscape")
            .setSingleChoiceItems(labels, current) { d, which ->
                prefs.edit().putInt("landscape", which - 1).apply()
                ambient.landscape = which - 1
                d.dismiss()
            }
            .show()
    }

    private fun showText(title: String, text: String) {
        dialog().setTitle(title).setMessage(text).setPositiveButton("Close", null).show()
    }

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    private fun openListenerSettings() {
        val candidates = listOf(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
        ambient.flashMessage("Settings are locked here. Grant access over ADB (see README).", 6000)
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
    }
}
