package dev.carapps.ambient

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import dev.carapps.ambient.scene.Cargo
import dev.carapps.ambient.scene.Festival
import dev.carapps.ambient.scene.GrandTour
import dev.carapps.ambient.scene.Look
import dev.carapps.ambient.scene.News
import dev.carapps.ambient.scene.Paints
import dev.carapps.ambient.scene.Passenger
import dev.carapps.ambient.scene.PixelWorld
import dev.carapps.ambient.scene.RoadTripScene
import dev.carapps.ambient.scene.Seasons
import dev.carapps.ambient.scene.Spotter
import dev.carapps.ambient.scene.Sticker
import dev.carapps.ambient.scene.Weather
import dev.carapps.ambient.scene.autoCargo
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The playful side of the app and its settings: worlds and looks, what the car wears, special
 * days, the grand tour, the spotter's album, the little game and the "show me" list.
 * Everything is kept in [prefs]; [apply] hands it to the view.
 */
class Extras(private val activity: Activity, private val prefs: SharedPreferences, private val ambient: AmbientView) {

    /** Is the car standing still, as far as we know? */
    var parked: () -> Boolean = { true }

    private fun today(): LocalDate = LocalDate.now()

    // ---------- Settings to view ----------

    fun apply() {
        Seasons.hijriShift = prefs.getInt("hijri_shift", 0)
        ambient.look = Look.entries.getOrElse(prefs.getInt("look", 0)) { Look.NORMAL }
        ambient.carPaint = prefs.getInt("paint", 0)
        ambient.passenger = Passenger.entries.getOrElse(prefs.getInt("passenger", 0)) { Passenger.NONE }
        ambient.sticker = Sticker.entries.getOrElse(prefs.getInt("sticker", 0)) { Sticker.NONE }
        val day = today()
        val mine = days().firstOrNull { it.month == day.monthValue && it.day == day.dayOfMonth }
        ambient.personalSign = mine?.sign()
        val cargo = prefs.getInt("cargo", -1)
        val festival = if (mine != null) Festival.PERSONAL else Seasons.on(day.year, day.monthValue, day.dayOfMonth)
        ambient.cargo = if (cargo < 0) autoCargo(day, festival) else Cargo.entries.getOrElse(cargo) { Cargo.NONE }
        ambient.carDust = if (prefs.getBoolean("dust_on", true)) prefs.getFloat("dust", 0f) else 0f
        ambient.tourKm = tourKm
        ambient.hiddenThemes = hidden()
        ambient.roadFollowsTour = prefs.getBoolean("tour_road", false)
        changeWorldIfDue(day)
    }

    /** The themes left out of swiping, kept by name so that new ones can be added later. */
    private fun hidden(): Set<Int> {
        val names = prefs.getStringSet("hidden_themes", null) ?: return emptySet()
        return AmbientView.THEME_NAMES.indices.filter { AmbientView.THEME_NAMES[it] in names }.toSet()
    }

    /** The worlds that feel right at this hour, best first. */
    private fun worldsFor(hour: Int): List<Int> = when {
        ambient.weather.rain > 0.3f -> listOf(AmbientView.SEAT, AmbientView.CORNICHE, AmbientView.ROAD)
        hour in 5..8 -> listOf(AmbientView.BALLOON, AmbientView.ROAD)
        hour in 9..11 -> listOf(AmbientView.TRAIN, AmbientView.FERRY)
        hour in 12..14 -> listOf(AmbientView.REEF, AmbientView.ROAD)
        hour in 15..16 -> listOf(AmbientView.CORNICHE, AmbientView.FERRY)
        hour in 17..19 -> listOf(AmbientView.ROOF, AmbientView.ROAD)
        hour in 20..21 -> listOf(AmbientView.BAZAAR, AmbientView.CAMP)
        hour in 22..23 -> listOf(AmbientView.CAMP, AmbientView.SEAT)
        else -> listOf(AmbientView.MOON, AmbientView.CAMP)
    }

    /** Moves to another world when its time comes, if that is switched on. */
    private fun changeWorldIfDue(day: LocalDate) {
        val mode = prefs.getInt("world_auto", 0)
        if (mode == 0 || ambient.playing || ambient.themeIndex < AmbientView.FIRST_WORLD) return
        val slot = if (mode == 1) day.toEpochDay() else System.currentTimeMillis() / 3_600_000L
        val hidden = hidden()
        if (prefs.getLong("world_slot", -1L) == slot) return
        val first = prefs.getLong("world_slot", -1L) == -1L
        prefs.edit().putLong("world_slot", slot).apply()
        if (mode == 3) {
            worldsFor(LocalDateTime.now().hour).firstOrNull { it !in hidden }?.let { setWorld(it) }
            return
        }
        if (first) return
        val worlds = (AmbientView.FIRST_WORLD until AmbientView.THEME_COUNT).filter { it !in hidden || it == ambient.themeIndex }
        setWorld(worlds[(worlds.indexOf(ambient.themeIndex) + 1) % worlds.size])
    }

    private fun setWorld(theme: Int) {
        ambient.themeIndex = theme
        prefs.edit().putInt("theme", theme).putString("theme_name", AmbientView.THEME_NAMES[theme]).apply()
    }

    // ---------- Driving ----------

    private var tourKm = prefs.getFloat("tour_km", 0f).toDouble()
    private var unsavedKm = 0.0

    /** Called with every bit of road the car covers. */
    fun onDrive(km: Double) {
        if (km <= 0 || km > 1500) return
        val before = tourKm
        tourKm += km * prefs.getInt("tour_rate", 1)
        ambient.tourKm = tourKm
        GrandTour.reached(before, tourKm).lastOrNull()?.let { i ->
            val name = GrandTour.stops[i].name
            prefs.edit().putString("stamp_$name", prefs.getString("stamp_$name", null) ?: stampDate()).apply()
            ambient.flashMessage("Grand tour: you reached ${pretty(name)}", 7000)
        }
        // A thousand dry kilometres make a properly dusty car; a dust storm does it sooner, rain washes it.
        val w = ambient.weather
        val dust = prefs.getFloat("dust", 0f)
        val change = when { w.rain > 0.5f -> -km / 25; w.wet -> -km / 60; w.dust > 0f -> km / 80; else -> km / 1000 }
        val now = (dust + change).coerceIn(0.0, 1.0).toFloat()
        unsavedKm += km
        if (unsavedKm > 0.2) {
            unsavedKm = 0.0
            prefs.edit().putFloat("tour_km", tourKm.toFloat()).putFloat("dust", now).apply()
        } else prefs.edit().putFloat("dust", now).apply()
        if (prefs.getBoolean("dust_on", true)) ambient.carDust = now
    }

    fun wiped(dust: Float) = prefs.edit().putFloat("dust", dust).apply()

    // ---------- Album ----------

    private fun stampDate() = today().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US))

    fun spotted(key: String) {
        val s = Spotter.of(key) ?: return
        val dailyDone = foundToday(s)
        if (prefs.contains("spot_$key")) return
        prefs.edit().putString("spot_$key", stampDate()).apply()
        if (prefs.getBoolean("spot_notes", true)) if (!dailyDone) ambient.flashMessage("New in the album: ${s.title}  (${found()} of ${Spotter.all.size})", 5000)
    }

    // ---------- Three things a day ----------

    private fun stars() = prefs.getInt("stars", 0)

    /** Which of today's three have been found, as a set of keys. A new day starts empty. */
    private fun dailyFound(): Set<String> =
        if (prefs.getLong("daily_day", -1L) == today().toEpochDay()) prefs.getStringSet("daily_found", emptySet())!! else emptySet()

    /** Ticks [s] off if it is one of today's three. True if that put a message on screen. */
    private fun foundToday(s: Spotter.Sighting): Boolean {
        val day = today().toEpochDay()
        val three = Spotter.daily(day)
        val had = dailyFound()
        if (three.none { it.key == s.key } || s.key in had) return false
        val now = had + s.key
        prefs.edit().putLong("daily_day", day).putStringSet("daily_found", now).apply()
        if (now.size < three.size) {
            if (!prefs.getBoolean("spot_notes", true)) return false
            ambient.flashMessage("${s.title}: ${now.size} of ${three.size} for today", 5000)
            return true
        }
        val stars = stars() + 1
        prefs.edit().putInt("stars", stars).apply()
        val gift = Sticker.entries.firstOrNull { it.stars == stars }
        ambient.flashMessage("All three found! ★ $stars" + if (gift != null) "  New sticker: ${gift.label}" else "", 7000)
        return true
    }

    fun showDaily() {
        val had = dailyFound()
        val lines = Spotter.daily(today().toEpochDay()).joinToString("\n") { s ->
            val page = Spotter.pages.first { p -> p.items.any { it.key == s.key } }.title
            if (s.key in had) "★  ${s.title}" else "☆  ${s.title}   ($page: ${s.hint.replaceFirstChar { it.lowercase() }})"
        }
        val next = Sticker.entries.filter { it.stars > stars() }.minByOrNull { it.stars }
        text("Three things to find today", lines + "\n\nStars so far: ${stars()}" + if (next != null) "\nNext sticker, ${next.label}, at ${next.stars}" else "") {}
    }

    private fun found() = Spotter.all.count { prefs.contains("spot_${it.key}") }

    fun showAlbum() {
        val pages = Spotter.pages
        val rows = pages.map { p -> "${p.title}: ${p.items.count { prefs.contains("spot_${it.key}") }} of ${p.items.size}" } +
            "Towns on the grand tour: ${towns().count { prefs.contains("stamp_$it") }} of ${towns().size}" +
            ("Tell me about new finds: " + if (prefs.getBoolean("spot_notes", true)) "On" else "Off")
        list("Spotter's album: ${found()} of ${Spotter.all.size}", rows) { which ->
            when {
                which < pages.size -> text(pages[which].title, pages[which].items.joinToString("\n") { i ->
                    val on = prefs.getString("spot_${i.key}", null)
                    if (on != null) "★  ${i.title}   ($on)" else "☆  ???   ${i.hint}"
                }) { showAlbum() }
                which == pages.size -> text("Towns", towns().joinToString("\n") { t -> prefs.getString("stamp_$t", null)?.let { "★  ${pretty(t)}   ($it)" } ?: "☆  ${pretty(t)}" }) { showAlbum() }
                else -> { prefs.edit().putBoolean("spot_notes", !prefs.getBoolean("spot_notes", true)).apply(); showAlbum() }
            }
        }
    }

    private fun towns() = GrandTour.stops.map { it.name }.distinct()
    private fun pretty(name: String) = name.lowercase(Locale.US).split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    // ---------- Grand tour ----------

    fun showTour() {
        val p = GrandTour.at(tourKm)
        val rate = prefs.getInt("tour_rate", 1)
        val rows = listOf(
            "See it on the map",
            "1 km of driving counts as: $rate km",
            "Road trip follows the tour: " + if (prefs.getBoolean("tour_road", false)) "On" else "Off",
            "Start again from Cairo",
        )
        list("${pretty(p.from.name)} to ${pretty(p.next.name)}, ${Math.ceil(p.left).toInt()} km to go", rows) { which ->
            when (which) {
                0 -> setWorld(AmbientView.MAP)
                1 -> { val o = intArrayOf(1, 5, 10, 25); prefs.edit().putInt("tour_rate", o[(o.indexOf(rate) + 1) % o.size]).apply(); showTour() }
                2 -> { prefs.edit().putBoolean("tour_road", !prefs.getBoolean("tour_road", false)).apply(); apply(); showTour() }
                3 -> dialog().setTitle("Start the tour again?").setMessage("The kilometres go back to zero. Your town stamps stay.")
                    .setPositiveButton("Start again") { _, _ -> tourKm = 0.0; prefs.edit().putFloat("tour_km", 0f).apply(); apply() }
                    .setNegativeButton("Keep going", null).show()
            }
        }
    }

    // ---------- Worlds and looks ----------

    fun showWorlds() {
        val auto = arrayOf("Only when I swipe", "A new one every day", "A new one every hour", "One that suits the hour")
        val mode = prefs.getInt("world_auto", 0).coerceIn(0, 3)
        val names = AmbientView.THEME_NAMES.mapIndexed { i, n -> if (i == ambient.themeIndex) "$n  ✓" else n }
        val land = prefs.getInt("landscape", -1)
        val rows = names + ("Change world: " + auto[mode]) +
            ("Road trip landscape: " + if (land < 0) "Changing every 10 minutes" else RoadTripScene.LANDSCAPE_NAMES[land]) +
            ("Colours: " + ambient.look.label) +
            ("Worlds I swipe through: " + if (hidden().isEmpty()) "All" else "${AmbientView.THEME_COUNT - hidden().size} of ${AmbientView.THEME_COUNT}")
        list("Worlds and looks", rows) { which ->
            when (which - names.size) {
                0 -> { prefs.edit().putInt("world_auto", (mode + 1) % 4).putLong("world_slot", -1L).apply(); apply(); showWorlds() }
                1 -> choose("Road trip landscape", listOf("Changing every 10 minutes") + RoadTripScene.LANDSCAPE_NAMES, land + 1) {
                    prefs.edit().putInt("landscape", it - 1).apply(); ambient.landscape = it - 1
                }
                2 -> choose("Colours", Look.entries.map { it.label }, ambient.look.ordinal) { prefs.edit().putInt("look", it).apply(); apply() }
                3 -> chooseShown()
                else -> setWorld(which)
            }
        }
    }

    private fun chooseShown() {
        val names = AmbientView.THEME_NAMES
        val on = BooleanArray(names.size) { it !in hidden() }
        dialog().setTitle("Worlds I swipe through").setMultiChoiceItems(names, on) { _, i, v -> on[i] = v }
            .setPositiveButton("Save") { _, _ ->
                // With nothing ticked there would be nothing to swipe to, so that means all of them.
                val off = if (on.none { it }) emptySet() else names.filterIndexed { i, _ -> !on[i] }.toSet()
                prefs.edit().putStringSet("hidden_themes", off).apply()
                apply()
            }.setNegativeButton("Cancel", null).show()
    }

    // ---------- The car ----------

    fun showCar() {
        val cargo = prefs.getInt("cargo", -1)
        val dustOn = prefs.getBoolean("dust_on", true)
        val rows = listOf(
            "Colour: ${Paints.names.getOrElse(ambient.carPaint) { Paints.names[0] }}",
            "On the roof: " + if (cargo < 0) "Goes with the season" else Cargo.entries[cargo].label,
            "Riding along: ${ambient.passenger.label}",
            "Sticker: ${ambient.sticker.label}",
            "Gathers dust as I drive: " + if (dustOn) "On (${Math.round(prefs.getFloat("dust", 0f) * 100)}% dusty)" else "Off",
            "Wash it now",
        )
        list("My car", rows) { which ->
            when (which) {
                0 -> choose("Colour", Paints.names.toList(), ambient.carPaint) { prefs.edit().putInt("paint", it).apply(); apply() }
                1 -> choose("On the roof", listOf("Goes with the season") + Cargo.entries.map { it.label }, cargo + 1) { prefs.edit().putInt("cargo", it - 1).apply(); apply() }
                2 -> choose("Riding along", Passenger.entries.map { it.label }, ambient.passenger.ordinal) { prefs.edit().putInt("passenger", it).apply(); apply() }
                3 -> chooseSticker()
                4 -> { prefs.edit().putBoolean("dust_on", !dustOn).apply(); apply(); showCar() }
                5 -> { wiped(0f); apply(); toast("Clean. You can also rub the car with a finger.") }
            }
        }
    }

    private fun chooseSticker() {
        val names = Sticker.entries.map { if (it.stars <= stars()) it.label else "${it.label}  (at ${it.stars} ★, you have ${stars()})" }
        choose("Sticker", names, ambient.sticker.ordinal) {
            val s = Sticker.entries[it]
            if (s.stars > stars()) toast("Find the day's three things to earn a star.")
            else { prefs.edit().putInt("sticker", it).apply(); apply() }
        }
    }

    // ---------- Special days ----------

    private class Day(val name: String, val day: Int, val month: Int) {
        /** The little sign font only knows Latin letters. */
        fun sign() = name.uppercase(Locale.US).filter { it in 'A'..'Z' || it in '0'..'9' || it in " !?.-'&" }.trim().take(26).ifEmpty { "A SPECIAL DAY" }
    }

    private fun days(): List<Day> = prefs.getString("special_days", "")!!.split('\n').mapNotNull { l ->
        val f = l.split('\t')
        if (f.size == 3) runCatching { Day(f[0], f[1].toInt(), f[2].toInt()) }.getOrNull() else null
    }

    private fun save(list: List<Day>) {
        prefs.edit().putString("special_days", list.joinToString("\n") { "${it.name}\t${it.day}\t${it.month}" }).apply()
        apply()
    }

    fun showDays() {
        val mine = days()
        val shift = prefs.getInt("hijri_shift", 0)
        val soon = Seasons.upcoming(today()).take(6).joinToString("\n") { (f, d) -> "${f.label}: " + if (d == 0L) "today" else if (d == 1L) "tomorrow" else "in $d days" }
        val rows = listOf("Coming up", "Add a day of my own", "Islamic dates: " + when (shift) { 0 -> "as calculated"; 1 -> "one day later"; else -> "one day earlier" }) + mine.map { "${it.name}: ${it.day}/${it.month}  (tap to remove)" }
        list("Special days", rows) { which ->
            when (which) {
                0 -> text("Coming up", soon) { showDays() }
                1 -> addDay()
                2 -> { prefs.edit().putInt("hijri_shift", if (shift == 0) 1 else if (shift == 1) -1 else 0).apply(); apply(); showDays() }
                else -> { val d = mine[which - 3]; dialog().setTitle("Remove ${d.name}?").setPositiveButton("Remove") { _, _ -> save(mine - d); showDays() }.setNegativeButton("Keep", null).show() }
            }
        }
    }

    private fun addDay() {
        val name = EditText(activity).apply { hint = "What the sign says, e.g. Happy birthday Mum"; setSingleLine() }
        fun pick(items: List<String>, at: Int) = Spinner(activity).apply { adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, items); setSelection(at) }
        val now = today()
        val day = pick((1..31).map { it.toString() }, now.dayOfMonth - 1)
        val month = pick(java.time.Month.entries.map { it.getDisplayName(java.time.format.TextStyle.FULL, Locale.US) }, now.monthValue - 1)
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0); addView(name); addView(day); addView(month) }
        dialog().setTitle("A day of my own").setMessage("Balloons, fireworks and a sign by the road, every year. The sign uses English letters.").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val n = name.text.toString().replace('\t', ' ').replace('\n', ' ').trim().ifEmpty { "A special day" }
                save(days() + Day(n, day.selectedItemPosition + 1, month.selectedItemPosition + 1)); showDays()
            }.setNegativeButton("Cancel", null).show()
    }

    // ---------- Game ----------

    fun playGame() {
        if (!parked()) { toast("Only when the car is standing still."); return }
        list("Play a game", AmbientView.GAME_NAMES.mapIndexed { i, n -> "$n  (best ${prefs.getInt(bestKey(i), 0)})" }) { i ->
            if (parked()) ambient.startGame(i, prefs.getInt(bestKey(i), 0)) else toast("Only when the car is standing still.")
        }
    }

    private fun bestKey(kind: Int) = if (kind == 1) "overtake_best" else "hop_best"

    fun gameOver(kind: Int, score: Int) { if (score > prefs.getInt(bestKey(kind), 0)) prefs.edit().putInt(bestKey(kind), score).apply() }

    // ---------- What's new ----------

    /** Opens part of the settings by name, for the news (see News.Show.Open). */
    var openPart: (String) -> Unit = {}

    /** The road of news. Returns whether it opened. */
    fun showNews(): Boolean {
        if (!parked()) { toast("Only when the car is standing still."); return false }
        return ambient.startNews({ prefs.contains("spot_$it") }, ::visit) != null
    }

    /** Goes to what a big screen on the road of news was showing. */
    internal fun visit(stop: News.Stop) {
        ambient.stopGame()
        val at = if (stop.hour.isNaN()) 0L else todayAt(stop.hour)
        fun road(landscape: Int, weather: Weather? = null, festival: Festival? = null, egg: Int = -1, at: Long = 0L) {
            setWorld(AmbientView.ROAD)
            ambient.show(AmbientView.Demo(stop.title, atMs = at, landscape = landscape, weather = weather, festival = festival) { if (egg >= 0) (it as? RoadTripScene)?.summonEgg(egg) })
        }
        when (val s = stop.show) {
            is News.Show.World -> setWorld(AmbientView.THEME_NAMES.indexOf(s.place.theme))
            is News.Show.Landscape -> road(s.index)
            is News.Show.Day -> road(s.landscape, festival = s.festival, at = at)
            is News.Show.Sky -> road(s.landscape, weather = s.weather, at = at)
            is News.Show.Egg -> road(RoadTripScene.EGG_LAND[s.index], weather = Weather.CLEAR, egg = s.index, at = when (RoadTripScene.EGG_NIGHT[s.index]) { 1 -> todayAt(21.0); 0 -> todayAt(11.0); else -> 0L })
            is News.Show.Game -> if (parked()) ambient.startGame(s.index, prefs.getInt(bestKey(s.index), 0))
            News.Show.Stickers -> showCar()
            is News.Show.Open -> openPart(s.what)
        }
    }

    fun showRoad() = setWorld(AmbientView.ROAD)

    // ---------- Show me ----------

    private fun at(y: Int, m: Int, d: Int, hour: Double): Long =
        LocalDateTime.of(y, m, d, 0, 0).plusSeconds((hour * 3600).toLong()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun todayAt(hour: Double) = today().let { at(it.year, it.monthValue, it.dayOfMonth, hour) }

    fun showMe() = list("Show me…", listOf("One whole day in 40 seconds", "A weather", "A special day", "Something in the sky", "An easter egg", "A landscape")) { which ->
        when (which) {
            0 -> ambient.playDay()
            1 -> list("A weather", Weather.entries.map { it.label }) { ambient.show(AmbientView.Demo(Weather.entries[it].label, weather = Weather.entries[it])) }
            2 -> showFestival()
            3 -> showSky()
            4 -> list("An easter egg", RoadTripScene.EGG_NAMES.toList()) { k ->
                setWorld(AmbientView.ROAD)
                val at = when (RoadTripScene.EGG_NIGHT[k]) { 1 -> todayAt(21.0); 0 -> todayAt(11.0); else -> 0L }
                ambient.show(AmbientView.Demo(RoadTripScene.EGG_NAMES[k], atMs = at, landscape = RoadTripScene.EGG_LAND[k], weather = Weather.CLEAR) { (it as? RoadTripScene)?.summonEgg(k) })
            }
            5 -> list("A landscape", RoadTripScene.LANDSCAPE_NAMES.toList()) { k -> setWorld(AmbientView.ROAD); ambient.show(AmbientView.Demo(RoadTripScene.LANDSCAPE_NAMES[k], landscape = k, seconds = 90)) }
        }
    }

    private fun showFestival() = list("A special day", Festival.entries.map { it.label }) { k ->
        val f = Festival.entries[k]
        val y = today().year
        if (ambient.themeIndex !in intArrayOf(AmbientView.ROAD, AmbientView.ROOF, AmbientView.CAMP)) setWorld(AmbientView.ROAD)
        ambient.show(when (f) {
            Festival.NEW_YEAR -> AmbientView.Demo("Midnight, 1 January", atMs = at(y + 1, 1, 1, 0.02), festival = f, landscape = RoadTripScene.CITY, weather = Weather.CLEAR)
            Festival.RAMADAN -> AmbientView.Demo("Iftar in Ramadan", atMs = todayAt(17.6), festival = f, landscape = RoadTripScene.OLD_CAIRO, maghribAge = 0.0, seconds = 70)
            Festival.OCTOBER -> AmbientView.Demo(f.label, atMs = at(y, 10, 6, 11.0), festival = f, landscape = RoadTripScene.CANAL, weather = Weather.CLEAR)
            Festival.SHAM -> AmbientView.Demo(f.label, atMs = at(y, 4, 20, 12.0), festival = f, landscape = RoadTripScene.DELTA)
            Festival.MOULID -> AmbientView.Demo(f.label, atMs = todayAt(20.0), festival = f, landscape = RoadTripScene.OLD_CAIRO)
            Festival.EID_ADHA -> AmbientView.Demo(f.label, festival = f, landscape = RoadTripScene.DELTA)
            else -> AmbientView.Demo(f.label, festival = f)
        })
    }

    private fun showSky() {
        val events = PixelWorld.SKY_NAMES.toList()
        list("Something in the sky", listOf("The total solar eclipse of 2 August 2027, from Luxor", "The same eclipse, from Cairo", "A red moon (31 December 2028)", "The Perseids (12 August)") + events) { which ->
            setWorld(AmbientView.ROAD)
            ambient.show(when (which) {
                0 -> AmbientView.Demo("2 August 2027, Luxor", 60, at(2027, 8, 2, 12.5), 60.0, Weather.CLEAR, landscape = RoadTripScene.NILE, lat = 25.7, lon = 32.64)
                1 -> AmbientView.Demo("2 August 2027, Cairo", 60, at(2027, 8, 2, 12.0), 120.0, Weather.CLEAR, landscape = RoadTripScene.CITY, lat = 30.04, lon = 31.24)
                2 -> AmbientView.Demo("31 December 2028", 60, at(2028, 12, 31, 17.6), 120.0, Weather.CLEAR, landscape = RoadTripScene.COAST)
                3 -> AmbientView.Demo("The Perseids", 60, at(2027, 8, 12, 23.0), 1.0, Weather.CLEAR, landscape = RoadTripScene.WHITE_DESERT)
                else -> {
                    val k = which - 4
                    val night = k in intArrayOf(0, 1, 6)
                    AmbientView.Demo(events[k], 60, todayAt(if (night) 21.5 else if (k == 5) sunsetish() else 11.0), 1.0, Weather.CLEAR) { it.summonSky(k) }
                }
            })
        }
    }

    /** Roughly when dusk falls this month in Egypt, for the bats. */
    private fun sunsetish() = if (today().monthValue in 5..9) 19.2 else 17.5

    // ---------- Dialogs ----------

    private fun dialog() = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    private fun toast(s: String) = Toast.makeText(activity, s, Toast.LENGTH_LONG).show()

    private fun list(title: String, rows: List<String>, onPick: (Int) -> Unit) {
        dialog().setTitle(title).setItems(rows.toTypedArray()) { _, w -> onPick(w) }.setNegativeButton("Close", null).show()
    }

    private fun choose(title: String, rows: List<String>, current: Int, onPick: (Int) -> Unit) {
        dialog().setTitle(title).setSingleChoiceItems(rows.toTypedArray(), current) { d, w -> onPick(w); d.dismiss() }.show()
    }

    private fun text(title: String, body: String, back: () -> Unit) {
        dialog().setTitle(title).setMessage(body).setPositiveButton("Back") { _, _ -> back() }.setNegativeButton("Close", null).show()
    }
}
