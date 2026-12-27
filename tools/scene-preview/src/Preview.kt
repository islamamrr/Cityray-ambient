import dev.carapps.ambient.scene.PixelFont
import dev.carapps.ambient.scene.RoadTripScene
import dev.carapps.ambient.scene.Weather
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

// A 1080 x 1920 portrait screen at 3x, like the app on the head unit.
const val W = 1080
const val H = 1920
const val S = 3

class Shot(
    val name: String, val biome: Int, val hour: Double, val weather: Weather = Weather.CLEAR,
    val temp: Float = 22f, val music: Boolean = false, val egg: Int = -1, val eggAge: Double = 5.0,
    val taps: List<Pair<Float, Float>> = emptyList(), val month: Int = 12,
    val setup: (RoadTripScene) -> Unit = {},
)

fun scene(shot: Shot, epoch: Long, frames: Int = 30): RoadTripScene {
    val sc = RoadTripScene((W + S - 1) / S, (H + S - 1) / S)
    sc.weather = shot.weather
    sc.outsideTempC = shot.temp
    sc.musicPlaying = shot.music
    sc.landscapeOverride = shot.biome
    sc.forceEgg = shot.egg
    sc.forceEggAge = shot.eggAge
    shot.setup(sc)
    // Run a few frames so taps and motion have something to show.
    for (i in 0 until frames) {
        if (i == frames - 8) shot.taps.forEach { (x, y) -> sc.tap(x, y) }
        sc.render(epoch + i * 66L, shot.hour, 341, 2.0, 2, 2026, shot.month, 7)
    }
    return sc
}

fun frame(sc: RoadTripScene, shot: Shot): BufferedImage {
    val low = BufferedImage(sc.w, sc.h, BufferedImage.TYPE_INT_ARGB)
    low.setRGB(0, 0, sc.w, sc.h, sc.pixels, 0, sc.w)
    val img = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
    g.drawImage(low, 0, 0, sc.w * S, sc.h * S, null)
    val hh = shot.hour.toInt()
    val mm = ((shot.hour - hh) * 60).toInt()
    val text = "%d:%02d".format(hh, mm)
    val b = 33
    val tw = PixelFont.width(text) * b
    val x0 = ((W - tw) / 2 / S) * S
    val y0 = ((H * 0.22) / S).toInt() * S
    g.color = Color(16, 20, 42, 110)
    PixelFont.forEachPixel(text) { c, r -> g.fillRect(x0 + c * b + S * 2, y0 + r * b + S * 2, b, b) }
    g.color = Color(0xF7, 0xF3, 0xEA)
    PixelFont.forEachPixel(text) { c, r -> g.fillRect(x0 + c * b, y0 + r * b, b, b) }
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.font = Font("DejaVu Sans", Font.BOLD, 42)
    val date = "Monday, 7 December  ·  ${shot.temp.toInt()}°  ${shot.weather.label}"
    val dw = g.fontMetrics.stringWidth(date)
    g.color = Color(10, 12, 30, 120); g.drawString(date, (W - dw) / 2 + 3, y0 + 7 * b + 90 + 3)
    g.color = Color(255, 255, 255, 235); g.drawString(date, (W - dw) / 2, y0 + 7 * b + 90)
    if (shot.music) {
        // Same geometry as AmbientView.drawMedia.
        val u = W.toFloat()
        val cw = (u * 0.84f).toInt(); val ch = (u * 0.25f).toInt()
        val cx = (W - cw) / 2; val cy = (H * 0.705f).toInt()
        g.color = Color(11, 14, 26, 165); g.fillRoundRect(cx, cy, cw, ch, 30, 30)
        g.color = Color(255, 255, 255, 34); g.drawRoundRect(cx, cy, cw, ch, 30, 30)
        val pad = (u * 0.03f).toInt(); val art = ch - 2 * pad
        g.color = Color(70, 80, 110); g.fillRoundRect(cx + pad, cy + pad, art, art, 18, 18)
        val tx = cx + pad * 2 + art
        g.font = Font("DejaVu Sans", Font.BOLD, 48); g.color = Color.WHITE; g.drawString("Song title", tx, cy + pad + 46)
        g.font = Font("DejaVu Sans", Font.PLAIN, 36); g.color = Color(0xC9, 0xD2, 0xE6); g.drawString("Artist name", tx, cy + pad + 96)
        val by = cy + ch - pad - 46
        g.color = Color.WHITE; g.fillOval(tx + 120, by - 4, 90, 90)
        g.fillPolygon(intArrayOf(tx + 20, tx + 60, tx + 60), intArrayOf(by + 41, by + 16, by + 66), 3)
        g.fillPolygon(intArrayOf(tx + 310, tx + 270, tx + 270), intArrayOf(by + 41, by + 16, by + 66), 3)
    }
    g.dispose()
    return img
}

fun sheet(imgs: List<BufferedImage>, cols: Int, file: File) {
    val tw = 360; val th = 640
    val rows = (imgs.size + cols - 1) / cols
    val out = BufferedImage(tw * cols + 10 * (cols + 1), th * rows + 10 * (rows + 1), BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    g.color = Color(20, 20, 24); g.fillRect(0, 0, out.width, out.height)
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    imgs.forEachIndexed { i, im -> g.drawImage(im, 10 + (i % cols) * (tw + 10), 10 + (i / cols) * (th + 10), tw, th, null) }
    ImageIO.write(out, "png", file)
}

fun crop(img: BufferedImage, file: File) {
    ImageIO.write(img.getSubimage(0, 900, W, 520), "png", file)
}

fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "out" }); out.mkdirs()
    when (args.getOrNull(1)) { "lands" -> { lands(out); return }; "carkit" -> { carKit(out); return }; "looks" -> { looks(out); return } ; "planets" -> { checkPlanets(); return }; "roof" -> { roofs(out); return }; "camp" -> { camps(out); return }; "reef" -> { reefs(out); return }; "moon" -> { moons(out); return }; "map" -> { maps(out); return }; "speed" -> { speed(); return }; "game" -> { games(out); return }; "seat" -> { seats(out); return }; "ferry" -> { ferries(out); return }; "clips" -> { clips(out); return }; "train" -> { train(out); return }; "foursome" -> { foursome(out); return }; "bazaar" -> { bazaar(out); return }; "newer" -> { newer(out); return }; "stickers" -> { stickers(out); return }; "overtake" -> { overtaking(out); return }; "skies" -> { skies(out); return } }
    if (args.getOrNull(1) == "car") { carShots(out); return }
    if (args.getOrNull(1) == "landmarks") { landmarks(out, args.getOrNull(2)?.toDouble() ?: 15.5); return }
    val base = 1_765_000_000_000L
    val d = RoadTripScene.DESERT; val n = RoadTripScene.NILE; val c = RoadTripScene.COAST
    val ci = RoadTripScene.CITY; val hi = RoadTripScene.HILLS
    val shots = listOf(
        Shot("desert-noon", d, 12.5, music = true),
        Shot("nile-sunset", n, 16.75, Weather.PARTLY_CLOUDY),
        Shot("coast-dusk", c, 17.3, Weather.CLOUDY, music = true),
        Shot("city-night-rain", ci, 21.3, Weather.RAIN, temp = 12f, music = true),
        Shot("hills-snow", hi, 9.0, Weather.SNOW, temp = -2f),
        Shot("desert-dust", d, 14.0, Weather.DUST, temp = 34f),
        Shot("nile-fog", n, 7.4, Weather.FOG, temp = 11f),
        Shot("hills-storm", hi, 15.0, Weather.STORM, temp = 16f),
        Shot("city-overcast", ci, 11.0, Weather.OVERCAST),
        Shot("egg-alien", n, 22.0, egg = 0, eggAge = 8.0),
        Shot("egg-dino", hi, 10.5, egg = 8, eggAge = 7.0),
        Shot("egg-cow-beam", hi, 23.0, egg = 5, eggAge = 9.0),
        Shot("tap-car", ci, 20.0, music = false, taps = listOf(70f to 392f)),
        Shot("tap-sun", d, 9.5, taps = listOf(-1f to -1f)),
        Shot("egg-santa", c, 22.5, egg = 3, eggAge = 12.0),
    )
    val imgs = shots.mapIndexed { i, shot ->
        val sc = scene(shot, base + i * 977_000L)
        if (shot.name == "tap-sun") {
            // Tap wherever the sun is.
            val f = sc.javaClass.getDeclaredField("sunX"); f.isAccessible = true
            val g = sc.javaClass.getDeclaredField("sunY"); g.isAccessible = true
            sc.tap((f.get(sc) as Double).toFloat(), (g.get(sc) as Double).toFloat())
            sc.render(base + i * 977_000L + 2100, shot.hour, 341, 2.0, 2, 2026, 12, 7)
        }
        val img = frame(sc, shot)
        ImageIO.write(img, "png", File(out, "${shot.name}.png"))
        crop(img, File(out, "${shot.name}-crop.png"))
        img
    }
    sheet(imgs.take(9), 3, File(out, "sheet-weather.png"))
    sheet(imgs.drop(9), 3, File(out, "sheet-extras.png"))

    // GIF frames: 6 s of driving with music, at 15 fps.
    val anim = File(out, "anim"); anim.mkdirs()
    val drive = Shot("drive", n, 17.0, Weather.PARTLY_CLOUDY, music = true)
    val sc = scene(drive, base, 1)
    for (i in 0 until 90) {
        sc.render(base + i * 66L, 17.0, 341, 2.0, 2, 2026, 12, 7)
        val low = BufferedImage(sc.w, 150, BufferedImage.TYPE_INT_RGB)
        low.setRGB(0, 0, sc.w, 150, sc.pixels, 300 * sc.w, sc.w)
        val img = BufferedImage(sc.w * 2, 300, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        g.drawImage(low, 0, 0, sc.w * 2, 300, null); g.dispose()
        ImageIO.write(img, "png", File(anim, "drive_%03d.png".format(i)))
    }
}
