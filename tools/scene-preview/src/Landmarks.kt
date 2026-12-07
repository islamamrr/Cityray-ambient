import dev.carapps.ambient.scene.RoadTripScene
import dev.carapps.ambient.scene.Weather
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

fun landmarks(out: File, hour: Double = 15.5) {
    val base = 1_765_000_000_000L
    val w = 360; val h = 640
    val y0 = (h * 0.40).toInt(); val y1 = (h * 0.66).toInt()
    for (b in 0..4) {
        val n = 10
        val img = BufferedImage(w * 2, (y1 - y0) * 2 * n, BufferedImage.TYPE_INT_RGB)
        for (i in 0 until n) {
            val sc = RoadTripScene(w, h)
            sc.weather = Weather.CLEAR; sc.outsideTempC = 22f; sc.landscapeOverride = b
            val ep = base + i * 340_000L
            sc.render(ep, hour, 341, 2.0, 2, 2026, 12, 7)
            for (y in y0 until y1) for (x in 0 until w) {
                val c = sc.pixels[y * w + x]
                for (dy in 0..1) for (dx in 0..1) img.setRGB(x * 2 + dx, ((i * (y1 - y0)) + y - y0) * 2 + dy, c)
            }
        }
        ImageIO.write(img, "png", File(out, "land-$b.png"))
    }
}
