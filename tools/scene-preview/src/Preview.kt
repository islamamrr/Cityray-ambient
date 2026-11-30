import dev.carapps.ambient.scene.PixelFont
import dev.carapps.ambient.scene.RoadTripScene
import java.awt.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

const val W = 1080; const val H = 1920; const val S = 6

fun frame(epoch: Long, hour: Double, temp: Float, music: Boolean, label: String, doy: Int = 334): BufferedImage {
    val sw = (W + S - 1) / S; val sh = (H + S - 1) / S
    val sc = RoadTripScene(sw, sh)
    sc.outsideTempC = temp
    sc.render(epoch, hour, doy, 2.0, 2)
    val low = BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB)
    low.setRGB(0, 0, sw, sh, sc.pixels, 0, sw)
    val img = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
    g.drawImage(low, 0, 0, sw * S, sh * S, null)
    // clock
    val hh = hour.toInt(); val mm = ((hour - hh) * 60).toInt()
    val text = "%d:%02d".format(hh, mm)
    val b = S * 5
    val tw = PixelFont.width(text) * b
    val x0 = ((W - tw) / 2 / S) * S; val y0 = ((H * 0.25) / S).toInt() * S
    g.color = Color(16, 20, 42, 110)
    PixelFont.forEachPixel(text) { c, r -> g.fillRect(x0 + c * b + S, y0 + r * b + S, b, b) }
    g.color = Color(0xF7, 0xF3, 0xEA)
    PixelFont.forEachPixel(text) { c, r -> g.fillRect(x0 + c * b, y0 + r * b, b, b) }
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.font = Font("DejaVu Sans", Font.BOLD, 44)
    val date = "Monday, 30 November" + (if (!temp.isNaN()) "  ·  ${temp.toInt()}°" else "")
    val dw = g.fontMetrics.stringWidth(date)
    g.color = Color(10, 12, 30, 120); g.drawString(date, (W - dw) / 2 + 3, y0 + 7 * b + 90 + 3)
    g.color = Color(255, 255, 255, 235); g.drawString(date, (W - dw) / 2, y0 + 7 * b + 90)
    if (music) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val cw = (W * 0.86).toInt(); val ch = (W * 0.46).toInt(); val cx = (W - cw) / 2; val cy = (H * 0.64).toInt() + 18
        g.color = Color(11, 14, 26, 150); g.fillRoundRect(cx, cy, cw, ch, 26, 26)
        g.color = Color(255, 255, 255, 40); g.fillRoundRect(cx + 48, cy + 48, 216, 216, 20, 20)
        g.font = Font("DejaVu Sans", Font.BOLD, 28); g.color = Color(0xFF, 0xD2, 0x7A); g.drawString("SPOTIFY", cx + 300, cy + 86)
        g.font = Font("DejaVu Sans", Font.BOLD, 54); g.color = Color.WHITE; g.drawString("Song title", cx + 300, cy + 160)
        g.font = Font("DejaVu Sans", Font.PLAIN, 40); g.color = Color(0xC9, 0xD2, 0xE6); g.drawString("Artist", cx + 300, cy + 220)
        g.color = Color.WHITE; g.fillOval(W / 2 - 73, cy + ch - 190, 146, 146)
    }
    g.font = Font("DejaVu Sans", Font.PLAIN, 30); g.color = Color(255, 255, 255, 120)
    g.dispose()
    return img
}

fun findEpoch(scene: RoadTripScene, biome: Int, from: Long): Long {
    var e = from
    while (scene.landscapeAt(e) != biome || scene.landscapeAt(e - 400_000) != biome) e += 60_000
    return e
}

fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "out" }); out.mkdirs()
    val probe = RoadTripScene(180, 320)
    val base = 1_764_500_000_000L
    val shots = listOf(
        Triple("desert-noon", RoadTripScene.DESERT, 12.5),
        Triple("nile-golden", RoadTripScene.NILE, 16.4),
        Triple("coast-dusk", RoadTripScene.COAST, 17.25),
        Triple("city-night", RoadTripScene.CITY, 21.3),
        Triple("hills-morning", RoadTripScene.HILLS, 7.8),
        Triple("desert-night", RoadTripScene.DESERT, 2.0),
    )
    val imgs = shots.mapIndexed { i, (name, biome, hour) ->
        val e = findEpoch(probe, biome, base + i * 3_600_000L * 5)
        val img = frame(e, hour, if (i == 4) 9f else 22f, i % 2 == 0, name)
        ImageIO.write(img, "png", File(out, "$name.png")); img
    }
    // contact sheet
    val tw = 360; val th = 640
    val sheet = BufferedImage(tw * 3 + 40, th * 2 + 30, BufferedImage.TYPE_INT_RGB)
    val g = sheet.createGraphics()
    g.color = Color(20, 20, 24); g.fillRect(0, 0, sheet.width, sheet.height)
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    imgs.forEachIndexed { i, im -> g.drawImage(im, 10 + (i % 3) * (tw + 10), 10 + (i / 3) * (th + 10), tw, th, null) }
    ImageIO.write(sheet, "png", File(out, "sheet.png"))
    Anim.run(File(out, "anim"))
}

fun band(epoch: Long, hour: Double, temp: Float, file: File) {
    val sw = 180; val sh = 320
    val sc = RoadTripScene(sw, sh); sc.outsideTempC = temp
    sc.render(epoch, hour, 334, 2.0, 2)
    val y0 = 120; val bh = 100
    val low = BufferedImage(sw, bh, BufferedImage.TYPE_INT_RGB)
    low.setRGB(0, 0, sw, bh, sc.pixels, y0 * sw, sw)
    val img = BufferedImage(sw * 4, bh * 4, BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
    g.drawImage(low, 0, 0, sw * 4, bh * 4, null); g.dispose()
    ImageIO.write(img, "png", file)
}

object Anim {
    @JvmStatic fun run(dir: File) {
        dir.mkdirs()
        val probe = RoadTripScene(180, 320)
        val e0 = findEpoch(probe, RoadTripScene.NILE, 1_764_600_000_000L)
        for (i in 0 until 72) band(e0 + i * 83L, 17.0, 22f, File(dir, "drive_%03d.png".format(i)))
        // A day in 64 frames: the clock moves 22.5 minutes per frame and the road keeps going.
        for (i in 0 until 64) band(e0 + i * 1_350_000L, (i * 0.375 + 4.0) % 24, 22f, File(dir, "day_%03d.png".format(i)))
    }
}
