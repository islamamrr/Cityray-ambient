import dev.carapps.ambient.scene.PixelWorld
import dev.carapps.ambient.scene.RoadTripScene
import dev.carapps.ambient.scene.Weather
import java.io.File
import javax.imageio.ImageIO

fun fakeCover(): IntArray {
    val n = PixelWorld.ART_SIZE
    return IntArray(n * n) { i ->
        val x = i % n; val y = i / n
        val d = Math.hypot(x - 7.5, y - 7.5)
        when {
            d < 2.0 -> 0xF4E8D0
            d < 6.5 -> if ((x + y) % 5 == 0) 0xFF7A59 else 0xE04A6A
            else -> (0x203060 + y * 0x000804)
        }
    }
}

fun carShots(out: File) {
    val base = 1_765_000_000_000L
    val d = RoadTripScene.DESERT; val n = RoadTripScene.NILE; val c = RoadTripScene.COAST
    val ci = RoadTripScene.CITY; val hi = RoadTripScene.HILLS
    val shots = listOf(
        Shot("car-brake-indicator", ci, 20.5, setup = { it.carSpeedKmh = 0f; it.brakeOn = true; it.turnLeft = true; it.lowBeam = true }),
        Shot("car-rain-wipers", hi, 16.0, Weather.RAIN, temp = 14f, setup = { it.wipers = 2; it.lowBeam = true; it.carSpeedKmh = 50f }),
        Shot("car-window-music", c, 11.0, music = true, setup = { it.windowFront = 1f; it.windowRear = 0.5f; it.albumArt = fakeCover(); it.carSpeedKmh = 60f }),
        Shot("car-highbeam-horn", d, 22.0, setup = { it.highBeam = true; it.lowBeam = true; it.horn = true; it.carSpeedKmh = 90f }),
        Shot("prayer-city", ci, 15.2, setup = { it.prayerAge = 40.0 }),
        Shot("prayer-nile", n, 17.1, setup = { it.prayerAge = 40.0 }),
        Shot("egg-croc", n, 10.0, egg = 10, eggAge = 5.8),
        Shot("egg-dolphin", c, 11.0, egg = 13, eggAge = 0.0),
        Shot("egg-bread", ci, 9.5, egg = 14, eggAge = 8.0),
        Shot("egg-sandboard", d, 16.0, egg = 15, eggAge = 2.0),
        Shot("egg-ibex", hi, 13.0, egg = 16, eggAge = 4.0),
        Shot("egg-lightshow", d, 21.0, egg = 17, eggAge = 6.0),
        Shot("egg-fireworks", c, 21.5, egg = 18, eggAge = 1.5),
        Shot("place-sign", ci, 16.0, setup = { it.placeName = "Cairo Tower"; it.placeAge = 6.0 }),
        Shot("billboard", d, 13.0, music = true, setup = { it.albumArt = fakeCover() }),
    )
    val imgs = shots.mapIndexed { i, shot ->
        var epoch = base + i * 977_000L
        // The billboard only stands at some spots: search for a moment that shows one.
        val sc = scene(shot, epoch)
        val img = frame(sc, shot)
        ImageIO.write(img, "png", File(out, "${shot.name}.png"))
        crop(img, File(out, "${shot.name}-crop.png"))
        img
    }
    sheet(imgs, 4, File(out, "sheet-car.png"))
}
