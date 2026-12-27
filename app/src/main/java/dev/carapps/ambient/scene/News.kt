package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.sin

/**
 * What came with each version, newest first. After an update the app opens a road with these on
 * it (see [NewsWorld]): every [Stop] is a big screen by the roadside that plays the real thing,
 * and a tap goes there.
 *
 * To add a release: bump app/release.json and put a [Release] with the same versionCode at the
 * top. A [Stop] with a [Stop.secret] stays behind a curtain, showing only its [Stop.hint], until
 * the thing with that [Spotter] key has been found in the app. AppTest checks all of this.
 */
object News {

    class Release(val code: Int, val name: String, val date: String, val landscape: Int, val stops: List<Stop>)

    /** [title] fits about 24 letters, [line] about 110. [hour] is when to show it, or NaN for now. */
    class Stop(val title: String, val line: String, val show: Show, val hour: Double = Double.NaN, val secret: String? = null, val hint: String = "")

    sealed class Show {
        /** One of the swipeable worlds. */
        class World(val place: Place) : Show()
        /** The road trip in one of its landscapes. */
        class Landscape(val index: Int) : Show()
        class Day(val festival: Festival, val landscape: Int = RoadTripScene.OLD_CAIRO) : Show()
        class Sky(val weather: Weather, val landscape: Int = RoadTripScene.COAST) : Show()
        /** An easter egg, by its number in [RoadTripScene.EGG_NAMES]. */
        class Egg(val index: Int) : Show()
        /** A game, by its number in AmbientView.GAME_NAMES. */
        class Game(val index: Int) : Show()
        /** The car with each sticker in turn; a tap opens "My car". */
        object Stickers : Show()
        /** A part of the settings, by its name in Extras.open, with a picture drawn for it: x, y, width, height, seconds. */
        class Open(val what: String, val picture: Px.(Int, Int, Int, Int, Double) -> Unit) : Show()
    }

    /** The worlds, by the names they have in AmbientView.THEME_NAMES. */
    enum class Place(val theme: String, val make: (Int, Int) -> PixelWorld) {
        ROAD("Road trip", { w, h -> RoadTripScene(w, h) }), SEAT("Driver's seat", { w, h -> SeatWorld(w, h) }), ROOF("Cairo rooftop", { w, h -> RoofWorld(w, h) }),
        BAZAAR("Khan el-Khalili", { w, h -> BazaarWorld(w, h) }), FERRY("Nile ferry", { w, h -> FerryWorld(w, h) }), TRAIN("Delta train", { w, h -> TrainWorld(w, h) }),
        BALLOON("Balloon over Luxor", { w, h -> BalloonWorld(w, h) }), CORNICHE("Alexandria", { w, h -> CornicheWorld(w, h) }), CAMP("Desert camp", { w, h -> CampWorld(w, h) }),
        REEF("Red Sea", { w, h -> ReefWorld(w, h) }), MOON("On the moon", { w, h -> MoonWorld(w, h) }), MAP("Map of Egypt", { w, h -> MapWorld(w, h) }),
    }

    val releases = listOf(
        Release(18, "2.0", "27 December 2026", RoadTripScene.NILE, listOf(
            Stop("Updates by themselves", "New versions now come over the internet. Hold the screen, then tap Check for updates.", Show.Open("updates") { x, y, w, h, t -> parcel(x, y, w, h, t) }),
            Stop("Extra! Extra!", "The paper boy rides this road, and he throws well.", Show.Landscape(RoadTripScene.NILE), secret = "paperboy", hint = "Somebody cycles along this very road with the news. Catch him."),
        )),
        Release(17, "1.1", "27 December 2026", RoadTripScene.OLD_CAIRO, listOf(
            Stop("Khan el-Khalili", "Spices, copper and a shop that is nothing but lanterns. Open from 9 in the morning until 3 at night.", Show.World(Place.BAZAAR), 20.5),
            Stop("The Delta train", "Your car on a flat wagon, past pigeon towers and rice, with a stop at a town every couple of minutes.", Show.World(Place.TRAIN), 9.5),
            Stop("The street's owner", "A black cat, and it will tell you so.", Show.World(Place.BAZAAR), 20.5, secret = "khancat", hint = "In the bazaar, somebody small thinks the whole street is theirs."),
        )),
        Release(16, "1.0", "27 December 2026", RoadTripScene.COAST, listOf(
            Stop("Up over Luxor", "The car hangs under a balloon whose colours change every day. Tap it to climb.", Show.World(Place.BALLOON), 7.6),
            Stop("Alexandria", "Anglers on the wall, hot corn and the blue tram. The windier it is, the higher the waves.", Show.World(Place.CORNICHE), 16.7),
            Stop("Stickers", "Three small things to find each day earn a star, and stars unlock ten stickers for the car.", Show.Stickers),
            Stop("Fast lane", "A game from the driver's seat, for when you are parked. How many can you overtake?", Show.Game(1), 16.0),
            Stop("The stowaway", "A hoopoe on the edge of the basket.", Show.World(Place.BALLOON), 8.5, secret = "hoopoe", hint = "High over Luxor, some days, you are not alone in the basket."),
        )),
        Release(15, "0.9", "27 December 2026", RoadTripScene.WHITE_DESERT, listOf(
            Stop("The driver's seat", "The same roads through the windscreen, with a friend on the dashboard.", Show.World(Place.SEAT), 16.0),
            Stop("A Cairo rooftop", "Pigeons, washing and tea above the street where the car is parked.", Show.World(Place.ROOF), 16.8),
            Stop("The Nile ferry", "Past temples and feluccas, with a goat on board.", Show.World(Place.FERRY), 11.0),
            Stop("Desert camp", "A fire, friends and more stars than you can count.", Show.World(Place.CAMP), 21.0),
            Stop("Under the Red Sea", "The car goes diving. Somewhere out there is a wreck.", Show.World(Place.REEF), 11.0),
            Stop("On the moon", "One small drive. There is even a koshk.", Show.World(Place.MOON), 21.0),
            Stop("Round Egypt", "Your real kilometres carry the car round thirty stops, 5,457 km in all.", Show.World(Place.MAP), 10.0),
            Stop("Special days", "Ramadan, the Eids, Sham El-Nessim and your own days dress up the road.", Show.Day(Festival.RAMADAN), 18.6),
            Stop("Tea for nobody", "Nobody knows who left the teapot there.", Show.World(Place.MOON), 21.0, secret = "teapot", hint = "Far from home, and very rare. It would be nice with sugar."),
        )),
    )

    /** A parcel that comes down by parachute and opens. */
    private fun Px.parcel(x: Int, y: Int, w: Int, h: Int, t: Double) {
        for (yy in y until y + h) { val c = Px.mix(0x3A78B8, 0xBFE0EC, (yy - y) / h.toFloat()); for (xx in x until x + w) put(xx, yy, c) }
        for (k in 0..2) { val cx = x + ((k * 83 + t * 5) % (w + 40)).toInt() - 20; val cy = y + 18 + k * 24; for ((dx, r) in listOf(0 to 6f, 8 to 8f, 17 to 5f)) for (yy in -8..3) for (xx in -8..8) if (xx * xx + yy * yy < r * r && cx + dx + xx in x until x + w) put(cx + dx + xx, cy + yy, 0xF4F8FA) }
        for (yy in y + h - 12 until y + h) for (xx in x until x + w) put(xx, yy, if ((xx + yy) % 5 == 0) 0x6CA848 else 0x5C9A40)
        val e = t % 9.0; val down = (e / 5).coerceAtMost(1.0); val cx = x + w / 2 + (sin(e * 1.6) * 9 * (1 - down)).toInt(); val by = y + 34 + ((h - 46 - 34) * down).toInt()
        if (down < 1.0) {
            for (dy in 0..13) { val hw = (22 * Math.sqrt(1 - (dy / 14.0) * (dy / 14.0))).toInt(); for (dx in -hw..hw) put(cx + dx, by - 18 - dy, if (Math.floorMod((dx + 22) / 8, 2) == 0) 0xF05A3C else 0xF8F4EC) }
            line(cx - 21, by - 17, cx - 8, by, 0x504840); line(cx + 21, by - 17, cx + 8, by, 0x504840)
        }
        rect(cx - 11, by, cx + 11, by + 17, 0xC8925A); rect(cx - 2, by, cx + 2, by + 17, 0xE8C48A); rect(cx - 11, by, cx + 11, by + 1, 0xA87440)
        if (e > 5.4) for (k in 0..23) { val a = k * PI / 12 + 0.2; val r = (e - 5.4) * 26; val px = (cx + kotlin.math.cos(a) * r).toInt(); val py = (by - 2 - Math.abs(sin(a)) * r * 0.8 + (e - 5.4) * (e - 5.4) * 9).toInt(); if (px in x until x + w && py in y until y + h) rect(px, py, px + 1, py + 1, intArrayOf(0xF05A3C, 0xFFC83C, 0x4AB07A, 0x4A90E0, 0xF4F8FA)[k % 5]) }
    }
}
