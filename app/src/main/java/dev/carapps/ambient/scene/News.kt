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
        Release(24, "2.6", "1 January 2027", RoadTripScene.OLD_CAIRO, listOf(
            Stop("Now in Egyptian", "Everyone who talks in Sekka talks like home now, in Arabic letters. Tap a cat, a driver or the tram.", Show.World(Place.BAZAAR), 20.5),
        )),
        Release(23, "2.5", "31 December 2026", RoadTripScene.CITY, listOf(
            Stop("Say hello", "Tap the people by the road and they call back. Tap a cat and it tells you what it thinks.", Show.Landscape(RoadTripScene.CITY), 17.0),
        )),
        Release(22, "2.4", "29 December 2026", RoadTripScene.CITY, listOf(
            Stop("Breakfast is served", "A ful cart by the kerb: a copper pot steaming, the ladle going, and somebody eating standing up.", Show.Egg(RoadTripScene.EGG_FUL), 8.0,
                secret = "fulcart", hint = "Cairo, before noon. Follow the steam. Somebody is already eating standing up."),
        )),
        Release(21, "2.3", "28 December 2026", RoadTripScene.CITY, listOf(
            Stop("The neighbourhood", "The fog lifts a block or two around you now, and the streets you drove glow amber. Old drives count too.", Show.Open("fog") { x, y, w, h, t -> fogMap(x, y, w, h, t) }),
        )),
        Release(20, "2.2", "28 December 2026", RoadTripScene.CITY, listOf(
            Stop("The map is back", "Streets show under the fog now, even when the screen's clock or time zone is wrong.", Show.Open("fog") { x, y, w, h, t -> fogMap(x, y, w, h, t) }),
        )),
        Release(19, "2.1", "28 December 2026", RoadTripScene.OLD_CAIRO, listOf(
            Stop("Fog of War", "A dark map that clears only where you have driven. It records by itself; hold the screen to find it.", Show.Open("fog") { x, y, w, h, t -> fogMap(x, y, w, h, t) }),
        )),
        Release(18, "2.0", "27 December 2026", RoadTripScene.NILE, listOf(
            Stop("Its name is Sekka", "The ambient app has a name now, and it is what you are on all day: the road.", Show.Open("road") { x, y, w, h, t -> nameSign(x, y, w, h, t) }, 17.0),
            Stop("It updates itself", "New versions now come over the internet. Hold the screen, then tap Check for updates.", Show.Open("updates") { x, y, w, h, t -> parcel(x, y, w, h, t) }),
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

    /** Sekka, the way street names are written in Egypt: white on blue enamel, on a sunlit wall. */
    private fun Px.nameSign(x: Int, y: Int, w: Int, h: Int, t: Double) {
        for (yy in 0 until h) for (xx in 0 until w) {
            val row = yy / 9; val col = (xx + row % 2 * 11) / 22
            val mortar = yy % 9 == 0 || (xx + row % 2 * 11) % 22 == 0
            val c = Px.mix(0xD8AE78, 0xC4935C, Px.rnd(row * 31 + col, 2310))
            put(x + xx, y + yy, if (mortar) 0xB07F4C else c)
        }
        val sw = 134; val sh = 82; val x0 = x + (w - sw) / 2; val y0 = y + (h - sh) / 2 - 4
        for (yy in 0..sh) for (xx in 0..sw) { blend(x0 + xx + 3, y0 + yy + 4, 0x3A2010, 0.35f) }
        rect(x0, y0, x0 + sw, y0 + sh, 0xF4F2EA); rect(x0 + 2, y0 + 2, x0 + sw - 2, y0 + sh - 2, 0x1C4C9A); rect(x0 + 5, y0 + 5, x0 + sw - 5, y0 + 5, 0xF4F2EA); rect(x0 + 5, y0 + sh - 5, x0 + sw - 5, y0 + sh - 5, 0xF4F2EA); rect(x0 + 5, y0 + 5, x0 + 5, y0 + sh - 5, 0xF4F2EA); rect(x0 + sw - 5, y0 + 5, x0 + sw - 5, y0 + sh - 5, 0xF4F2EA)
        for ((dx, dy) in listOf(9 to 9, sw - 9 to 9, 9 to sh - 9, sw - 9 to sh - 9)) rect(x0 + dx - 1, y0 + dy - 1, x0 + dx, y0 + dy, 0xC8C4B4)
        val ax = x0 + (sw - SEKKA[0].length) / 2 + 1; val ay = y0 + 14
        SEKKA.forEachIndexed { j, r -> r.forEachIndexed { i, ch -> if (ch == '#') put(ax + i, ay + j, 0xFFFFFF) } }
        TinyFont.draw(this, "SEKKA", x0 + (sw - TinyFont.width("SEKKA") * 3) / 2 + 1, y0 + sh - 26, 0xFFFFFF, scale = 3)
        // The sun passes over the enamel now and then.
        val g = (t % 6.0) * 90 - 60
        for (yy in 3 until sh - 2) for (k in 0..13) { val xx = (g + k - yy * 0.5).toInt(); if (xx in 3..sw - 3) blend(x0 + xx, y0 + yy, 0xFFFFFF, if (k in 4..9) 0.22f else 0.1f) }
    }

    private val SEKKA = arrayOf(
        "......................................#..............................",
        "...................................####..............................",
        "................................#######..............................",
        ".............................##########..............................",
        ".........................##############..............................",
        ".......................#############.................................",
        ".....................############....................................",
        ".....................#########.......................................",
        ".....................#######.........................................",
        ".....##..###.........#######.........................................",
        ".....##..###.........#######.........................................",
        ".....................########........................................",
        "......................########.......................................",
        ".......................#######.......................................",
        "........#######.........#######................................######",
        "....###########..........#######...............................######",
        "...############..........########.........######.....######....######",
        "..#############...........#######.........######.....######....######",
        ".#######.######............#######........######.....######....######",
        "#######..######.............#######.......######....#######....######",
        "######....######............########......######....#######...#######",
        "#################..........##########...#########...########..######.",
        "####################################################################.",
        ".###################################################################.",
        "..#####################################################.###########..",
        ".............##################...##########..########...#########...",
    )

    /** The route on [fogMap], from one street corner to the next, in blocks. */
    private val FOG_ROUTE = listOf(0 to 3, 2 to 3, 2 to 1, 4 to 1, 4 to 2, 6 to 2, 6 to 1, 8 to 1)

    /** A town at night under fog, which lifts along the streets a small car drives. */
    private fun Px.fogMap(x: Int, y: Int, w: Int, h: Int, t: Double) {
        val bw = w / 7; val bh = h / 4
        val way = FOG_ROUTE.map { (i, j) -> i * bw - bw / 2 to j * bh + bh / 2 }
        // Drives the route, then stays a moment before the fog closes again.
        val lengths = way.zipWithNext { a, b -> Math.abs(b.first - a.first) + Math.abs(b.second - a.second) }
        var left = ((t % 13.0) / 11.0).coerceAtMost(1.0) * lengths.sum()
        val done = ArrayList<IntArray>()
        var car = way[0]
        for ((k, len) in lengths.withIndex()) {
            val (a, b) = way[k] to way[k + 1]
            val f = (left / len).coerceIn(0.0, 1.0)
            car = (a.first + (b.first - a.first) * f).toInt() to (a.second + (b.second - a.second) * f).toInt()
            done += intArrayOf(minOf(a.first, car.first), minOf(a.second, car.second), maxOf(a.first, car.first), maxOf(a.second, car.second))
            left -= len
            if (left <= 0) break
        }
        for (yy in 0 until h) for (xx in 0 until w) {
            var near = Double.MAX_VALUE
            for (s in done) { val dx = (xx - xx.coerceIn(s[0], s[2])).toDouble(); val dy = (yy - yy.coerceIn(s[1], s[3])).toDouble(); near = minOf(near, dx * dx + dy * dy) }
            val river = Math.abs(yy - h * 0.75 - sin(xx * 0.035) * 5) < 7
            val street = (xx + bw / 2 + 1) % bw < 3 || (yy + bh / 2 + 1) % bh < 3
            val block = Px.rnd((xx + bw / 2) / bw * 17 + (yy + bh / 2) / bh, 2320)
            val town = when { street -> 0x6C7890; river -> 0x2C5C8C; block < 0.22f -> 0x2C5040; else -> Px.mix(0x2A3044, 0x363E56, block) }
            val drift = sin(xx * 0.06 + t * 0.35) + sin(yy * 0.11 - t * 0.25 + xx * 0.025)
            val fog = Px.mix(0x10131C, 0x232838, ((drift + 2) / 4).toFloat())
            val edge = (Math.sqrt(near) - 9) / 6
            put(x + xx, y + yy, Px.mix(town, fog, edge.coerceIn(0.0, 0.96).toFloat()))
        }
        val cx = x + car.first; val cy = y + car.second
        for (dy in -9..9) for (dx in -9..9) { val d = dx * dx + dy * dy; if (d in 50..81 && cx + dx in x until x + w && cy + dy in y until y + h) blend(cx + dx, cy + dy, 0xFFB83C, 0.35f + 0.25f * sin(t * 4).toFloat()) }
        for (dy in -4..4) for (dx in -4..4) if (dx * dx + dy * dy <= 18 && cx + dx in x until x + w) put(cx + dx, cy + dy, if (dx * dx + dy * dy <= 8) 0xFFB83C else 0xFFFFFF)
    }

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
