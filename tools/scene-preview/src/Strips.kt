import dev.carapps.ambient.scene.*
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** One close-up: a caption and a scene already rendered to the moment to show. */
class Close(val name: String, val scene: PixelWorld)

/** Renders [world] for a while, then returns it. Dates default to a plain December weekday. */
fun run(
    world: PixelWorld, hour: Double, month: Int = 12, day: Int = 14, year: Int = 2026,
    weather: Weather = Weather.CLEAR, epoch: Long = 1_765_000_000_000L, frames: Int = 12, setup: (PixelWorld) -> Unit = {},
): PixelWorld {
    world.weather = weather
    setup(world)
    val doy = java.time.LocalDate.of(year, month, day).dayOfYear
    for (i in 0 until frames) world.render(epoch + i * 66L, hour, doy, if (month in 5..10) 3.0 else 2.0, 2, year, month, day)
    return world
}

fun road(biome: Int, setup: RoadTripScene.() -> Unit = {}) = RoadTripScene(360, 640).apply { landscapeOverride = biome; setup() }

/** Close-ups of the busy band of each scene, two across, with captions. */
fun strips(shots: List<Close>, file: File, y0: Int = 250, y1: Int = 425, scale: Int = 2, cols: Int = 2) {
    val cw = 360 * scale; val ch = (y1 - y0) * scale + 26
    val rows = (shots.size + cols - 1) / cols
    val out = BufferedImage(cw * cols + 8 * (cols + 1), rows * (ch + 8) + 8, BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
    g.font = Font("DejaVu Sans", Font.BOLD, 16)
    shots.forEachIndexed { i, s ->
        val low = BufferedImage(360, y1 - y0, BufferedImage.TYPE_INT_RGB)
        low.setRGB(0, 0, 360, y1 - y0, s.scene.pixels, y0 * 360, 360)
        val x = 8 + (i % cols) * (cw + 8); val y = 8 + (i / cols) * (ch + 8)
        g.color = Color.WHITE; g.drawString(s.name, x + 4, y + 18)
        g.drawImage(low, x, y + 26, cw, ch - 26, null)
    }
    g.dispose(); ImageIO.write(out, "png", file)
}

fun lands(out: File) {
    val names = RoadTripScene.LANDSCAPE_NAMES
    val base = 1_765_000_000_000L
    val new = listOf(RoadTripScene.WHITE_DESERT, RoadTripScene.CANAL, RoadTripScene.DELTA, RoadTripScene.OLD_CAIRO)
    strips(new.flatMap { b -> listOf(10.5 to 0, 21.0 to 1).map { (h, k) -> Close("${names[b]} $h", run(road(b), h, epoch = base + k * 3_000_000L + 26_000)) } } +
        listOf(
            Close("Delta April wheat", run(road(RoadTripScene.DELTA), 16.0, month = 4, epoch = base + 9_100_000L)),
            Close("Canal sunset", run(road(RoadTripScene.CANAL), 16.6, epoch = base + 62_000L * 77)),
        ), File(out, "lands.png"))
    val c = RoadTripScene.CITY; val o = RoadTripScene.OLD_CAIRO; val d = RoadTripScene.DELTA
    fun fest(f: Festival, b: Int, h: Double, k: Int = 0, m: Int = 12, s: PixelWorld.() -> Unit = {}) =
        Close("${f.label}", run(road(b), h, month = m, epoch = base + k * 1_700_000L, setup = { it.forceFestival = f; it.s() }))
    strips(listOf(
        fest(Festival.RAMADAN, o, 19.5, 1), fest(Festival.RAMADAN, c, 14.0, 2), fest(Festival.EID_FITR, c, 11.0, 3), fest(Festival.EID_ADHA, d, 10.0, 4),
        fest(Festival.MOULID, o, 18.5, 5), fest(Festival.SHAM, d, 12.0, 6, 4), fest(Festival.OCTOBER, RoadTripScene.CANAL, 11.0, 7, 10), fest(Festival.CHRISTMAS, c, 20.0, 8),
        fest(Festival.MOTHERS_DAY, RoadTripScene.HILLS, 15.0, 9, 3), fest(Festival.PERSONAL, c, 17.0, 10) { personalSign = "HAPPY BIRTHDAY ISLAM" },
    ), File(out, "festivals.png"))
    strips((0..5).map { k -> Close("tunnel ${k * 1.6 + 0.6}", run(road(RoadTripScene.HILLS) { forceTunnel = k * 1.6 + 0.6 }, 15.0, frames = 3)) }, File(out, "tunnel.png"), cols = 3, scale = 1)
}

fun carKit(out: File) {
    val base = 1_765_000_000_000L
    val a = Cargo.entries.drop(1).mapIndexed { i, cg -> Close(cg.label, run(road(i % 5), if (i % 2 == 0) 11.0 else 20.5, epoch = base + i * 99_000L, setup = { it.cargo = cg; it.carPaint = i % 8; if (cg == Cargo.TENT) it.carSpeedKmh = 0f }, frames = 40)) }
    val b = listOf(
        Close("dog", run(road(2), 11.0, setup = { it.passenger = Passenger.DOG })), Close("cat", run(road(1), 11.0, setup = { it.passenger = Passenger.CAT })),
        Close("duck + dust 0.5", run(road(0), 13.0, setup = { it.passenger = Passenger.DUCK; it.carDust = 0.5f })), Close("dust 1, taxi", run(road(0), 13.0, setup = { it.carPaint = 5; it.carDust = 1f })),
        Close("dust 1", run(road(5), 13.0, setup = { it.carDust = 1f })), Close("rain", run(road(3), 13.0, weather = Weather.RAIN)),
    )
    strips(a + b, File(out, "carkit.png"), y0 = 330, y1 = 415, cols = 3, scale = 2)
}

fun looks(out: File) {
    strips(Look.entries.mapIndexed { i, l -> Close(l.label, run(road(i), if (i % 3 == 0) 20.0 else 16.4, setup = { it.look = l })) }, File(out, "looks.png"), y0 = 60, y1 = 420, scale = 1, cols = 5)
}

/** A scene at a real local time in Egypt, so the moon, planets and eclipses are where they should be. */
fun real(world: PixelWorld, y: Int, m: Int, d: Int, hour: Double, weather: Weather = Weather.CLEAR, frames: Int = 10, setup: (PixelWorld) -> Unit = {}): PixelWorld {
    val off = if (m in 5..10) 3.0 else 2.0
    val e = java.time.LocalDate.of(y, m, d).toEpochDay() * 86_400_000L + ((hour - off) * 3_600_000).toLong()
    return run(world, hour, m, d, y, weather, e, frames, setup)
}

fun skies(out: File) {
    val c = RoadTripScene.CITY; val d = RoadTripScene.WHITE_DESERT; val g = RoadTripScene.COAST
    strips(listOf(
        Close("Dec 27, 21:30", real(road(d), 2026, 12, 27, 21.5)),
        Close("Dec 27, 02:00", real(road(d), 2026, 12, 27, 2.0)),
        Close("Jul 10, 22:00", real(road(d), 2027, 7, 10, 22.0)),
        Close("Apr 10, 21:00", real(road(d), 2027, 4, 10, 21.0)),
        Close("day moon, Jan 14 16:00", real(road(g), 2027, 1, 14, 16.0)),
        Close("rainbow", real(road(RoadTripScene.HILLS), 2027, 1, 20, 15.8) { it.forceRainbow = 0.26f }),
        Close("eclipse 12:15 Cairo", real(road(c), 2027, 8, 2, 12.4) { it.latitude = 30.04 }),
        Close("eclipse 13:02 Luxor", real(road(RoadTripScene.NILE), 2027, 8, 2, 13.03) { it.latitude = 25.7; it.longitude = 32.6 }),
        Close("red moon Dec 31 2028", real(road(g), 2028, 12, 31, 18.9)),
        Close("New Year 00:03", real(road(c), 2027, 1, 1, 0.05)),
        Close("6 October jets", real(road(RoadTripScene.CANAL), 2026, 10, 6, 11.0 + 0.0) { }),
        Close("iftar", real(road(RoadTripScene.OLD_CAIRO), 2027, 2, 20, 17.95) { it.maghribAge = 26.0; it.prayerAge = 26.0 }),
        Close("Venus evening?", real(road(g), 2028, 3, 1, 19.0)),
        Close("Ramadan crescent", real(road(d), 2027, 2, 8, 18.4)),
        Close("Perseids", real(road(d), 2027, 8, 12, 23.4)),
    ), File(out, "skies.png"), y0 = 20, y1 = 420, scale = 1, cols = 5)
}

fun checkPlanets() {
    fun e(y: Int, m: Int, d: Int) = java.time.LocalDate.of(y, m, d).toEpochDay() * 86_400_000L
    val p = Sky.planets.associateBy { it.name }
    println("Venus 3 Jan 2027, expect 313: " + Sky.elongation(p["VENUS"]!!, e(2027, 1, 3)))
    println("Jupiter 10 Feb 2027, expect 180: " + Sky.elongation(p["JUPITER"]!!, e(2027, 2, 10)))
    println("Mars 19 Feb 2027, expect 180: " + Sky.elongation(p["MARS"]!!, e(2027, 2, 19)))
    println("Saturn 18 Oct 2027, expect 180: " + Sky.elongation(p["SATURN"]!!, e(2027, 10, 18)))
}

fun roofs(out: File) {
    fun r() = RoofWorld(360, 640)
    strips(listOf(
        Close("roof 10:00", real(r(), 2026, 12, 28, 10.0)), Close("pigeons before sunset", real(r(), 2027, 1, 12, 16.3) { it.musicPlaying = true }),
        Close("evening", real(r(), 2026, 12, 28, 20.0) { it.musicPlaying = true }), Close("rain", real(r(), 2027, 1, 12, 18.0, Weather.RAIN)),
        Close("Ramadan", real(r(), 2027, 2, 20, 18.6)), Close("03:00", real(r(), 2026, 12, 29, 3.0)),
    ), File(out, "roof.png"), y0 = 0, y1 = 640, scale = 1, cols = 6)
    strips(listOf(Close("roof", real(r(), 2026, 12, 28, 10.0)), Close("evening", real(r(), 2026, 12, 28, 20.0) { it.musicPlaying = true })), File(out, "roof2.png"), y0 = 290, y1 = 640, scale = 2, cols = 2)
}

fun camps(out: File) {
    fun r() = CampWorld(360, 640)
    val l = listOf(
        Close("night, music", real(r(), 2026, 12, 9, 22.0, frames = 40) { it.musicPlaying = true }), Close("day", real(r(), 2026, 12, 28, 10.0)),
        Close("dusk", real(r(), 2027, 1, 12, 17.5, frames = 40)), Close("Ramadan", real(r(), 2027, 2, 20, 20.6, frames = 40)),
    )
    strips(l, File(out, "camp.png"), y0 = 0, y1 = 640, scale = 1, cols = 4)
    strips(l.take(2), File(out, "camp2.png"), y0 = 330, y1 = 640, scale = 2, cols = 2)
}

fun reefs(out: File) {
    fun r() = ReefWorld(360, 640)
    val b = 1_765_000_000_000L
    val l = listOf(
        Close("day", run(r(), 11.0, epoch = b)), Close("night", run(r(), 22.0, epoch = b + 300_000)),
        Close("later", run(r(), 14.0, epoch = b + 950_000L) { it.musicPlaying = true }), Close("sunset", run(r(), 16.9, epoch = b + 1_450_000L)),
        Close("more", run(r(), 9.0, epoch = b + 2_130_000L)),
    )
    strips(l, File(out, "reef.png"), y0 = 0, y1 = 640, scale = 1, cols = 5)
    strips(l.take(4), File(out, "reef2.png"), y0 = 280, y1 = 500, scale = 2, cols = 2)
}

fun moons(out: File) {
    fun r() = MoonWorld(360, 640)
    val b = 1_765_000_000_000L
    val l = (0..5).map { k -> Close("moon $k", run(r(), if (k % 2 == 0) 11.0 else 22.0, epoch = b + k * 28_000L * (if (k > 3) 5 else 1))) }
    strips(l, File(out, "moon.png"), y0 = 0, y1 = 640, scale = 1, cols = 6)
    strips(l.take(6), File(out, "moon2.png"), y0 = 200, y1 = 440, scale = 2, cols = 2)
}

fun maps(out: File) {
    fun r(km: Double) = MapWorld(360, 640).apply { tourKm = km; pins = listOf(Triple("Home", 30.06, 31.35), Triple("Sahel", 30.95, 28.75)); hereLat = 30.0; hereLon = 31.1 }
    val l = listOf(
        Close("day", real(r(640.0), 2026, 12, 28, 11.0)), Close("night", real(r(2260.0), 2026, 12, 28, 21.0)),
        Close("sunset rain", real(r(4150.0), 2026, 12, 28, 16.8, Weather.RAIN)),
    )
    strips(l, File(out, "map.png"), y0 = 0, y1 = 640, scale = 2, cols = 3)
}

/** Milliseconds per frame for every world, after warming up, and how long each takes to build. */
fun speed() {
    val makers = listOf<Pair<String, () -> PixelWorld>>("road city" to { road(RoadTripScene.CITY) }, "road old cairo" to { road(RoadTripScene.OLD_CAIRO) }, "road canal" to { road(RoadTripScene.CANAL) }, "road delta" to { road(RoadTripScene.DELTA) },
        "roof" to { RoofWorld(360, 640) }, "camp" to { CampWorld(360, 640) }, "reef" to { ReefWorld(360, 640) }, "moon" to { MoonWorld(360, 640) }, "map" to { MapWorld(360, 640) }, "seat" to { SeatWorld(360, 640) }, "ferry" to { FerryWorld(360, 640) }, "balloon" to { BalloonWorld(360, 640) }, "corniche" to { CornicheWorld(360, 640) }, "bazaar" to { BazaarWorld(360, 640) }, "train" to { TrainWorld(360, 640) })
    for ((n, mk) in makers) {
        val a = System.nanoTime(); val s = mk(); val b = System.nanoTime()
        val r = ArrayList<String>()
        for (h in listOf(11.0, 21.0)) { run(s, h, frames = 150); val c = System.nanoTime(); run(s, h, frames = 150); r += String.format("%.2f", (System.nanoTime() - c) / 150e6) }
        println("$n: build ${(b - a) / 1_000_000} ms, day ${r[0]} ms, night ${r[1]} ms")
    }
}

fun games(out: File) {
    fun g(presses: List<Int>, frames: Int, land: Int, hour: Double) = HopGame(360, 640).also { s ->
        s.landscapeOverride = land
        for (i in 0 until frames) { s.render(1_765_000_000_000L + i * 33L, hour, 350, 2.0, 2, 2026, 12, 14); if (i in presses) s.press(0f) }
    }
    strips(listOf(
        Close("hop", g(listOf(68), 82, RoadTripScene.CITY, 11.0)), Close("ouch", g(listOf(), 88, RoadTripScene.COAST, 16.5)),
        Close("over", g(listOf(), 420, RoadTripScene.DESERT, 21.0)), Close("things", g(listOf(75, 160, 250, 330, 420, 510, 600), 640, RoadTripScene.DELTA, 11.0)),
    ), File(out, "game.png"), y0 = 250, y1 = 460)
}

fun seats(out: File) {
    fun r(l: Int) = SeatWorld(360, 640).apply { land = l }
    val b = 1_765_000_000_000L
    strips(listOf(
        Close("desert", run(r(0), 10.0, epoch = b, frames = 30)), Close("coast sunset 80", run(r(2), 16.6, epoch = b + 60_000, frames = 30) { it.carSpeedKmh = 80f; it.turnRight = true }),
        Close("city night rain", run(r(3), 21.0, epoch = b + 133_000, weather = Weather.RAIN, frames = 40) { it.carSpeedKmh = 46f; it.musicPlaying = true }), Close("nile", run(r(1), 14.0, epoch = b + 200_000, frames = 30) { it.passenger = Passenger.CAT }),
        Close("hills", run(r(4), 9.0, epoch = b + 260_000, frames = 130) { it.passenger = Passenger.DOG }), Close("old cairo", run(r(8), 20.0, epoch = b + 331_000, frames = 30)),
    ), File(out, "seat.png"), y0 = 250, y1 = 460, scale = 2, cols = 3)
}

fun ferries(out: File) {
    val b = 1_765_000_000_000L
    fun r(hour: Double, at: Long, music: Boolean = false, weather: Weather = Weather.CLEAR, then: (PixelWorld) -> Unit = {}) = run(FerryWorld(360, 640), hour, epoch = b + at, weather = weather, frames = 20) { it.musicPlaying = music; then(it) }
    strips(listOf(Close("day", r(10.5, 0)), Close("sunset", r(16.8, 300_000)), Close("night", r(21.0, 700_000, true)), Close("rain", r(14.0, 900_000, weather = Weather.RAIN)), Close("temple night", r(20.0, 1_250_000))), File(out, "ferry.png"), y0 = 0, y1 = 640, scale = 1, cols = 5)
    strips(listOf(Close("day", r(10.5, 0)), Close("sunset", r(16.8, 300_000)), Close("night", r(21.0, 700_000, true)), Close("temple night", r(20.0, 1_250_000))), File(out, "ferry2.png"), y0 = 270, y1 = 520, scale = 2, cols = 2)
}

/** Raw RGB frames of every world, a few seconds each, for `ffmpeg -f rawvideo -pix_fmt rgb24 -s 360x640 -r 15`. */
fun clips(out: File) {
    val b = 1_765_000_000_000L
    val list = listOf<Triple<PixelWorld, Double, (PixelWorld) -> Unit>>(
        Triple(RoadTripScene(360, 640).apply { landscapeOverride = RoadTripScene.OLD_CAIRO }, 16.9, {}), Triple(SeatWorld(360, 640).apply { land = RoadTripScene.COAST }, 16.4, { it.carSpeedKmh = 80f }),
        Triple(FerryWorld(360, 640), 11.0, {}), Triple(FerryWorld(360, 640), 20.5, { it.musicPlaying = true }), Triple(RoofWorld(360, 640), 16.6, {}), Triple(CampWorld(360, 640), 21.0, { it.musicPlaying = true }),
        Triple(ReefWorld(360, 640), 11.0, {}), Triple(MoonWorld(360, 640), 21.0, {}), Triple(MapWorld(360, 640).apply { tourKm = 900.0 }, 9.0, {}),
        Triple(RoadTripScene(360, 640).apply { landscapeOverride = RoadTripScene.CITY; forceFestival = Festival.RAMADAN }, 18.6, {}),
    )
    java.io.BufferedOutputStream(File(out, "clips.rgb").outputStream(), 1 shl 20).use { o ->
        val buf = ByteArray(360 * 640 * 3)
        for ((k, c) in list.withIndex()) for (i in 0 until 75) {
            val (world, hour, set) = c; set(world)
            world.render(b + k * 97_000L + i * 66L, hour, 348, 2.0, 2, 2026, 12, 14)
            if (i < 15) continue
            for (q in world.pixels.indices) { val p = world.pixels[q]; buf[q * 3] = (p shr 16).toByte(); buf[q * 3 + 1] = (p shr 8).toByte(); buf[q * 3 + 2] = p.toByte() }
            o.write(buf)
        }
    }
}

fun newer(out: File) {
    val b = 1_765_000_000_000L
    fun r(world: PixelWorld, hour: Double, at: Long, weather: Weather = Weather.CLEAR, then: (PixelWorld) -> Unit = {}) = run(world, hour, epoch = b + at, weather = weather, frames = 24, setup = then)
    val ball = listOf(Close("morning", r(BalloonWorld(360, 640), 8.0, 0)), Close("noon", r(BalloonWorld(360, 640), 12.0, 1_300_000)), Close("dusk", r(BalloonWorld(360, 640), 16.9, 2_000)), Close("night burn", r(BalloonWorld(360, 640), 19.5, 14_000) { it.musicPlaying = true }))
    val sea = listOf(Close("day", r(CornicheWorld(360, 640), 11.0, 6_000)), Close("storm", r(CornicheWorld(360, 640), 14.0, 61_500, Weather.STORM) { it.windKmh = 45f }), Close("sunset", r(CornicheWorld(360, 640), 16.7, 122_000) { it.windKmh = 25f }), Close("night", r(CornicheWorld(360, 640), 20.0, 180_000)))
    strips(ball, File(out, "balloon.png"), y0 = 230, y1 = 640, scale = 1, cols = 4); strips(sea, File(out, "corniche.png"), y0 = 230, y1 = 640, scale = 1, cols = 4)
    strips(ball.take(1) + ball.takeLast(1), File(out, "balloon2.png"), y0 = 250, y1 = 500, scale = 2, cols = 2); strips(sea.take(2), File(out, "corniche2.png"), y0 = 280, y1 = 490, scale = 2, cols = 2)
}

fun bazaar(out: File) {
    val b = 1_765_000_000_000L
    fun r(hour: Double, at: Long, weather: Weather = Weather.CLEAR, then: (PixelWorld) -> Unit = {}) = run(BazaarWorld(360, 640), hour, epoch = b + at, weather = weather, frames = 24, setup = then)
    val all = listOf(Close("noon", r(12.0, 6_000)), Close("dusk", r(17.0, 61_500)), Close("evening", r(20.5, 122_000)), Close("rain", r(21.0, 30_000, Weather.RAIN)), Close("early", r(7.0, 20_000)))
    strips(all, File(out, "bazaar.png"), y0 = 190, y1 = 640, scale = 1, cols = 5); strips(all.take(1) + all[2], File(out, "bazaar2.png"), y0 = 240, y1 = 460, scale = 2, cols = 2)
}

fun train(out: File) {
    val b = 1_765_000_000_000L
    fun r(hour: Double, at: Long, weather: Weather = Weather.CLEAR, frames: Int = 24, then: (PixelWorld) -> Unit = {}) = run(TrainWorld(360, 640), hour, epoch = b + at, weather = weather, frames = frames, setup = then)
    // The station and the crossing are found by starting where the timetable has them.
    fun place(at: Double): Long { val now = (b % 604_800_000L) / 1000.0 * 30.0 % 30_000.0; return ((((at - now) % 30_000.0 + 30_000.0) % 30_000.0) / 30.0 * 1000).toLong() }
    val all = listOf(Close("noon", r(12.0, place(700.0))), Close("dusk", r(16.8, place(5995.0))), Close("crossing", r(10.0, place(3000.0 + 1650))), Close("night", r(21.0, place(9100.0))), Close("morning", r(8.0, place(13_400.0))))
    strips(all, File(out, "train.png"), y0 = 190, y1 = 640, scale = 1, cols = 5); strips(all.take(4), File(out, "train2.png"), y0 = 280, y1 = 500, scale = 2, cols = 2)
}

/** The four newest worlds side by side, as raw frames of 1440 x 640 for ffmpeg. */
fun foursome(out: File) {
    val b = 1_765_000_000_000L
    val worlds = listOf(BazaarWorld(360, 640) to 20.5, TrainWorld(360, 640) to 9.5, BalloonWorld(360, 640) to 7.6, CornicheWorld(360, 640) to 16.7)
    worlds[0].first.musicPlaying = true; worlds[3].first.windKmh = 34f
    java.io.BufferedOutputStream(File(out, "foursome.rgb").outputStream(), 1 shl 20).use { o ->
        val buf = ByteArray(1440 * 640 * 3)
        for (i in 0 until 165) {
            worlds.forEachIndexed { k, (world, hour) ->
                world.render(b + 122_000L + i * 66L, hour, 348, 2.0, 2, 2026, 12, 14)
                if (i == 60) when (k) { 0 -> world.tap(270f, 380f); 1 -> world.tap(230f, 420f); 2 -> world.tap(180f, 330f); else -> world.tap(230f, 370f) }
                for (y in 0 until 640) for (x in 0 until 360) { val p = world.pixels[y * 360 + x]; val q = (y * 1440 + k * 360 + x) * 3; buf[q] = (p shr 16).toByte(); buf[q + 1] = (p shr 8).toByte(); buf[q + 2] = p.toByte() }
            }
            if (i >= 15) o.write(buf)
        }
    }
}

fun stickers(out: File) = strips(Sticker.entries.map { k -> Close(k.label, run(RoadTripScene(360, 640).apply { landscapeOverride = RoadTripScene.CITY }, 11.0, epoch = 1_765_000_000_000L) { it.sticker = k }) }, File(out, "stickers.png"), y0 = 380, y1 = 430, scale = 2, cols = 2)

fun overtaking(out: File) {
    fun g(frames: Int, land: Int, hour: Double, turns: List<Pair<Int, Float>>) = OvertakeGame(360, 640).also { s -> s.land = land
        for (i in 0 until frames) { s.render(1_765_000_000_000L + i * 33L, hour, 350, 2.0, 2, 2026, 12, 14); turns.forEach { (at, x) -> if (at == i) s.press(x) } } }
    strips(listOf(Close("start", g(5, RoadTripScene.DELTA, 11.0, listOf())), Close("playing", g(85, RoadTripScene.DELTA, 11.0, listOf(6 to 300f))), Close("left", g(300, RoadTripScene.COAST, 16.6, listOf(6 to 300f, 290 to 20f))), Close("over", g(1200, RoadTripScene.CITY, 21.0, listOf(6 to 300f)))), File(out, "overtake.png"), y0 = 230, y1 = 460, scale = 1, cols = 4)
}
