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
import dev.carapps.fog.Fog
import dev.carapps.fog.PhoneGps
import dev.carapps.fog.WebTrust
import dev.carapps.ambient.scene.Px
import dev.carapps.ambient.scene.Weather
import kotlin.math.abs

class MainActivity : Activity() {

    private lateinit var ambient: AmbientView
    private lateinit var media: MediaWatcher
    private lateinit var park: ParkWatcher
    private lateinit var car: CarWatcher
    private lateinit var trip: TripMeter
    private lateinit var extras: Extras
    private lateinit var prayers: PrayerTimes
    private lateinit var places: Places
    private val onPhone: (android.location.Location) -> Unit = { places.fromPhone(it.latitude, it.longitude, it.accuracy) }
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
    private val welcome = Runnable { welcome() }
    private val quietCheck = Runnable { quietCheck() }
    private val infoTick = object : Runnable {
        override fun run() {
            updateInfo()
            main.postDelayed(this, 5_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Before anything goes online: weather, updates and the map can fail on a wrong clock otherwise.
        WebTrust.install()
        prefs = getSharedPreferences("ambient", MODE_PRIVATE)

        ambient = AmbientView(this)
        // Road trip is the default look; a theme picked by swiping is remembered.
        // Remembered by name, because new worlds get slotted in between the old ones.
        val shown = AmbientView.THEME_NAMES.indexOf(prefs.getString("theme_name", null) ?: "")
        ambient.themeIndex = if (shown >= 0) shown else prefs.getInt("theme", AmbientView.ROAD).takeIf { it <= AmbientView.ROOF } ?: AmbientView.ROAD
        ambient.dimmed = prefs.getBoolean("dim", false)
        ambient.landscape = prefs.getInt("landscape", -1)
        setContentView(ambient)
        extras = Extras(this, prefs, ambient)
        extras.parked = { standingStill() }
        extras.openPart = { parts[it]?.invoke() }
        extras.apply()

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

        trip = TripMeter(prefs).also { it.onDrive = extras::onDrive }
        car = CarWatcher(this) { st ->
            val tempChanged = st.tempC != carTempC && !(st.tempC.isNaN() && carTempC.isNaN())
            carTempC = st.tempC
            ambient.carSaysDark = st.dark
            ambient.car = st
            if (ambient.playing && !standingStill()) ambient.stopGame()
            trip.update(st.speedKmh, st.odometerKm, System.currentTimeMillis())
            places.fromCar(st.lat, st.lon)
            if (tempChanged) applyWeather()
        }
        places = Places(this, prefs) { p ->
            ambient.placeName = p.name
            ambient.placeAtMs = System.currentTimeMillis()
        }
        prayers = PrayerTimes(prefs, { feed.location() }) { updateInfo() }
        // Stays listening while the app is open in the background too, so the phone keeps its link.
        PhoneGps.start(this, onPhone)
        // Clears the fog along the drive, whichever screen is showing.
        Fog.resumeRecording(this)

        media = MediaWatcher(this) { np -> ambient.setNowPlaying(np, media.hasAccess()) }

        ambient.listener = object : AmbientView.Listener {
            override fun onThemeChanged(theme: Int) {
                prefs.edit().putInt("theme", theme).putString("theme_name", AmbientView.THEME_NAMES[theme]).apply()
            }

            override fun onDimChanged(dimmed: Boolean) {
                prefs.edit().putBoolean("dim", dimmed).apply()
            }

            override fun onPlayPause() = media.playPause()
            override fun onNext() = media.next()
            override fun onPrevious() = media.previous()
            override fun onRequestAccess() = openListenerSettings()
            override fun onOpenSettings() = showSettings()
            override fun onSpotted(key: String) = extras.spotted(key)
            override fun onCarWiped(dust: Float) = extras.wiped(dust)
            override fun onGameOver(kind: Int, score: Int) = extras.gameOver(kind, score)
        }

        // The first car readings are in by then, so we know whether it is parked.
        main.postDelayed(welcome, 2_500L)
        if (!prefs.getBoolean("hinted3", false)) {
            ambient.flashMessage("Swipe for new worlds  ·  Tap the clock  ·  Hold for settings", 9000)
            prefs.edit().putBoolean("hinted3", true).apply()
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
        main.postDelayed(quietCheck, 20_000L)
        ambient.invalidate()
    }

    override fun onDestroy() {
        PhoneGps.stop(onPhone)
        main.removeCallbacks(welcome)
        super.onDestroy()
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
        main.removeCallbacks(quietCheck)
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
        val (lat, lon) = feed.location()
        ambient.sunOffsetH = SunClock.hours(prefs, lon, now)
        ambient.skyLat = lat
        ambient.skyLon = lon
        places.last?.let { ambient.hereLat = it.latitude; ambient.hereLon = it.longitude }
        ambient.pins = places.all().map { Triple(it.name, it.lat, it.lon) }
        extras.apply()
        val parts = ArrayList<String>()
        if (prayersOn()) {
            val since = prayers.secondsSinceLast(now)
            ambient.prayerAge = since
            val last = prayers.upcoming(now).lastOrNull { it.atMs <= now }
            ambient.maghribAge = if (last?.name == "Maghrib") since else Double.NaN
            if (last != null && since < 15 * 60) parts += "${last.name} now"
            else prayers.next(now)?.let { parts += "${it.name} ${clock(it.atMs)}" }
        } else { ambient.prayerAge = Double.NaN; ambient.maghribAge = Double.NaN }
        val km = trip.km(now)
        if (!km.isNaN()) parts += "Trip " + (if (km < 100) String.format(java.util.Locale.US, "%.1f", km) else Math.round(km).toString()) + " km"
        ambient.infoLine = parts.joinToString("  ·  ")
    }

    /** In Park, or with no speed; also true when there's no car to ask, as on a phone. */
    private fun standingStill(): Boolean {
        val k = ambient.car ?: return true
        return k.gear == CarDecode.Gear.P || k.speedKmh.isNaN() || k.speedKmh < 1f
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
            fun show() { tv.text = (lines + listOf("", shownNow, "Weather: ${feed.status.ifEmpty { "no try yet" }}", "Prayer times: ${prayers.status.ifEmpty { "nothing downloaded yet" }}", SunClock.describe(prefs, lon, System.currentTimeMillis()))).joinToString("\n\n") }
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
            !places.allowed() -> "Location isn't allowed yet. Tap 'Allow location'."
            here == null -> "Waiting for a location fix. GPS works without internet; it can take a minute outdoors."
            else -> String.format(fmt, "You are at %.5f, %.5f (± %.0f m, %s ago).", here.latitude, here.longitude, here.accuracy, ago(here.time))
        }
        val rows = list.map { p ->
            p.name + (places.distanceTo(p)?.let { "  ·  " + km(it) + " away" } ?: "") + (if (p.note.isNotEmpty()) "\n" + p.note else "")
        }
        val b = dialog().setTitle("Places")
            .setMessage(head + "\n\n" + (if (list.isEmpty()) "No places saved yet." else "Saved places:\n\n" + rows.joinToString("\n\n")) +
                "\n\nPHONE GPS (Ambient GPS app)\n" + PhoneGps.diagnostics() + "\n\nLOCATION SERVICE\n" + places.diagnostics() + "\n\nCAR'S OWN GPS SIGNALS\n" + car.gpsDiagnostics())
            .setPositiveButton("Save this spot") { _, _ -> saveSpot() }
            .setNegativeButton("Close", null)
        if (!places.allowed()) b.setNeutralButton("Allow location") { _, _ -> askForLocationOnce(force = true) }
        else if (here == null) b.setNeutralButton("Location settings") { _, _ ->
            runCatching { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        }
        else if (list.isNotEmpty()) b.setNeutralButton("Edit places…") { _, _ ->
            dialog().setTitle("Places").setItems(list.map { it.name }.toTypedArray()) { _, which ->
                val p = list[which]
                dialog().setTitle(p.name).setMessage(placeInfo(p))
                    .setPositiveButton("Show its sign now") { _, _ -> places.simulate(p) }
                    .setNeutralButton("Remove") { _, _ -> places.remove(p.name) }
                    .setNegativeButton("Close", null).show()
            }.show()
        }
        b.show()
    }

    private fun placeInfo(p: Places.Place): String {
        val fmt = java.util.Locale.US
        return listOfNotNull(
            p.note.takeIf { it.isNotEmpty() },
            String.format(fmt, "%.5f, %.5f, within %d m", p.lat, p.lon, Math.round(p.radiusM)),
            places.distanceTo(p)?.let { km(it) + " from here" },
            p.savedAt.takeIf { it > 0 }?.let { "Saved " + java.text.SimpleDateFormat("d MMM yyyy, HH:mm", fmt).format(java.util.Date(it)) },
        ).joinToString("\n")
    }

    private fun saveSpot() {
        val l = places.last
        if (l == null) {
            android.widget.Toast.makeText(this, "No location yet. Try again in a minute.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val pad = 48
        val name = android.widget.EditText(this).apply { hint = "Name, e.g. Home, Work, Gym"; setSingleLine() }
        val note = android.widget.EditText(this).apply { hint = "Notes (optional)" }
        val radii = listOf(100, 300, 1000)
        val radius = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Arrive within 100 m", "Arrive within 300 m", "Arrive within 1 km"))
            setSelection(1)
        }
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, 16, pad, 0)
            addView(android.widget.TextView(this@MainActivity).apply {
                text = String.format(java.util.Locale.US, "Here: %.5f, %.5f (± %.0f m)", l.latitude, l.longitude, l.accuracy)
            })
            addView(name); addView(note); addView(radius)
        }
        dialog().setTitle("Save this spot").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val n = name.text.toString().trim().ifEmpty { "My place" }
                places.saveHere(n, note.text.toString().trim(), radii[radius.selectedItemPosition].toFloat())
                android.widget.Toast.makeText(this, "Saved '$n'", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun km(m: Float) = if (m < 1000) "${Math.round(m)} m" else String.format(java.util.Locale.US, "%.1f km", m / 1000)

    private fun ago(t: Long): String {
        val s = (System.currentTimeMillis() - t) / 1000
        return when { s < 90 -> "$s s"; s < 5400 -> "${s / 60} min"; else -> "${s / 3600} h" }
    }

    // ---------- Settings (long-press anywhere) ----------

    private fun showSettings(): Unit = menu("Sekka", listOf(
        "Worlds and looks" to extras::showWorlds,
        "My car" to extras::showCar,
        "Grand tour of Egypt" to extras::showTour,
        "Fog of War" to ::openFog,
        "Three things to find today" to extras::showDaily,
        "Spotter's album" to extras::showAlbum,
        "Special days" to extras::showDays,
        "Show me…" to extras::showMe,
        "Play a game" to extras::playGame,
        "Weather" to ::showWeather,
        "Prayer times" to ::showPrayers,
        "Places" to ::showPlaces,
        "Screen and checks" to ::showScreen,
        "What's new" to { extras.showNews() },
        "Check for updates" to ::checkForUpdates,
    ))

    /** Parts of the settings the road of news can open, by name. */
    internal val parts: Map<String, () -> Unit> = mapOf(
        "updates" to ::checkForUpdates,
        "road" to { extras.showRoad() },
        "weather" to ::showWeather,
        "prayers" to ::showPrayers,
        "places" to ::showPlaces,
        "screen" to ::showScreen,
        "car" to { extras.showCar() },
        "tour" to { extras.showTour() },
        "fog" to ::openFog,
        "daily" to { extras.showDaily() },
        "album" to { extras.showAlbum() },
        "days" to { extras.showDays() },
        "worlds" to { extras.showWorlds() },
        "games" to { extras.playGame() },
    )

    private fun openFog() = startActivity(Intent(this, dev.carapps.fog.MainActivity::class.java))

    // ---------- Updates ----------

    private val updater by lazy { Updater(this) }
    private val updateScreen by lazy { UpdateScreen(this, updater) }

    private fun checkForUpdates() = updateScreen.check()

    /** After an update, the road of what's new opens by itself, once, and only when parked. */
    private fun welcome() {
        val seen = prefs.getInt("news_seen", if (prefs.getBoolean("hinted3", false)) 0 else updater.installedCode)
        if (seen >= updater.installedCode) { prefs.edit().putInt("news_seen", seen).apply(); return }
        if (!standingStill()) { ambient.flashMessage("Version ${updater.installedName} is in. Hold for settings, then What's new", 7000); return }
        if (extras.showNews()) prefs.edit().putInt("news_seen", updater.installedCode).apply()
    }

    /** Looks for a new version at most twice a day, and mentions each one once. */
    private fun quietCheck() {
        val now = System.currentTimeMillis()
        if (abs(now - prefs.getLong("update_checked", 0L)) < 12 * 3_600_000L) return
        updater.check { a ->
            if (a is Updater.Answer.Failed) return@check
            prefs.edit().putLong("update_checked", now).apply()
            if (a is Updater.Answer.Newer && prefs.getInt("update_told", 0) < a.release.versionCode && !ambient.playing) {
                prefs.edit().putInt("update_told", a.release.versionCode).apply()
                ambient.flashMessage("Version ${a.release.versionName} is out. Hold for settings, then Check for updates", 8000)
            }
        }
    }

    private fun showWeather(): Unit {
        val offline = prefs.getString("offline_weather", "AUTO") ?: "AUTO"
        val offlineLabel = if (offline == "AUTO") "Auto" else runCatching { Weather.valueOf(offline).label }.getOrDefault("Auto")
        val l = live
        val liveNote = when {
            !liveWeatherOn() -> "Off"
            feed.status.isNotEmpty() -> "On, ${feed.status}"
            l != null -> "On (${l.weather.label}, ${l.place})"
            else -> "On (no reading yet)"
        }
        menu("Weather", listOf(
            "Live weather online: $liveNote" to {
                val on = !liveWeatherOn()
                prefs.edit().putBoolean("live_weather", on).apply()
                if (on) { askForLocationOnce(); feed.start(); feed.refreshNow() } else feed.stop()
                applyWeather()
                showWeather()
            },
            "Refresh weather now" to {
                if (!liveWeatherOn()) prefs.edit().putBoolean("live_weather", true).apply()
                android.widget.Toast.makeText(this, "Checking the weather…", android.widget.Toast.LENGTH_SHORT).show()
                feed.refreshNow { s -> android.widget.Toast.makeText(this, "Weather $s", android.widget.Toast.LENGTH_LONG).show() }
            },
            "Weather when offline: $offlineLabel" to ::pickOfflineWeather,
        ))
    }

    private fun showPrayers(): Unit = menu("Prayer times", listOf(
        "Show them: " + (if (prayersOn()) "On" else "Off") to {
            prefs.edit().putBoolean("prayers", !prayersOn()).apply()
            updateInfo()
            showPrayers()
        },
        "Today's prayer times" to {
            showText("Prayer times", prayers.upcoming(System.currentTimeMillis()).take(5)
                .joinToString("\n") { "${it.name}   ${clock(it.atMs)}" } + "\n\n" +
                (prayers.status.ifEmpty { "Not downloaded yet; calculated on the head unit." }))
        },
    ))

    private fun showScreen(): Unit = menu("Screen and checks", listOf(
        "Dim the screen: " + (if (ambient.dimmed) "On" else "Off") to {
            ambient.dimmed = !ambient.dimmed
            prefs.edit().putBoolean("dim", ambient.dimmed).apply()
        },
        "When I drive off: " + (if (prefs.getBoolean("leave_on_drive", false)) "Hide this screen" else "Keep showing it") to {
            prefs.edit().putBoolean("leave_on_drive", !prefs.getBoolean("leave_on_drive", false)).apply()
            showScreen()
        },
        "Check internet and data" to ::checkInternet,
        "Check car signals" to ::checkSignals,
    ))

    private fun menu(title: String, items: List<Pair<String, () -> Unit>>) {
        dialog().setTitle(title)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("Close", null).show()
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
