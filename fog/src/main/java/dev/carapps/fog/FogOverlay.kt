package dev.carapps.fog

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.floor
import kotlin.random.Random

/**
 * Draws the fog, a dark, cloudy layer over the whole map with the ground [seen] cut out, and
 * then a soft line along the streets that were [driven].
 */
class FogOverlay(seen: FogStore, driven: FogStore) : Overlay() {

    private val ground = MaskLayer(seen, RoadMask.Style.GROUND)
    private val streets = MaskLayer(driven, RoadMask.Style.STREET)
    private val clouds = cloudShader()
    private val cloudMatrix = Matrix()
    private val fogPaint = Paint().apply { shader = clouds }
    private val cut = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
    private val streetPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = STREET }
    private val bounds = Rect()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        c.getClipBounds(bounds)
        if (bounds.isEmpty) bounds.set(0, 0, map.width, map.height)
        val g = MaskLayer.Grid(map.projection)
        if (g.sx <= 0 || g.sy <= 0) return

        val layer = c.saveLayer(RectF(bounds), null)
        // Pin the cloud texture to the ground so it pans with the map.
        cloudMatrix.setTranslate(
            (((g.p0.x - g.bx0 * g.sx) % CLOUD) + CLOUD).toFloat(),
            (((g.p0.y - g.by0 * g.sy) % CLOUD) + CLOUD).toFloat(),
        )
        clouds.setLocalMatrix(cloudMatrix)
        c.drawRect(bounds, fogPaint)
        ground.draw(c, g, cut)
        c.restoreToCount(layer)
        streets.draw(c, g, streetPaint)
    }

    override fun onDetach(mapView: MapView?) {
        ground.clear()
        streets.clear()
        super.onDetach(mapView)
    }

    companion object {
        /** The driven streets: a see-through amber, so their names still show. */
        private val STREET = Color.argb(120, 255, 176, 46)
        private const val CLOUD = 256

        /** Deep blue-grey, almost opaque: you can just make out that there is a world under it. */
        private val FOG_RGB = Color.rgb(14, 18, 30)

        /** A soft, tileable cloud texture: a few octaves of smoothed value noise. */
        private fun cloudShader(): BitmapShader {
            val s = CLOUD
            val rnd = Random(7)
            val noise = FloatArray(s * s)
            var amp = 1f
            var total = 0f
            var cell = 64
            while (cell >= 8) {
                val g = s / cell
                val grid = FloatArray(g * g) { rnd.nextFloat() }
                for (y in 0 until s) for (x in 0 until s) {
                    val gx = x.toFloat() / cell
                    val gy = y.toFloat() / cell
                    val x0 = floor(gx).toInt(); val y0 = floor(gy).toInt()
                    val tx = smooth(gx - x0); val ty = smooth(gy - y0)
                    fun v(ix: Int, iy: Int) = grid[(iy % g) * g + (ix % g)]
                    val a = v(x0, y0) + (v(x0 + 1, y0) - v(x0, y0)) * tx
                    val bb = v(x0, y0 + 1) + (v(x0 + 1, y0 + 1) - v(x0, y0 + 1)) * tx
                    noise[y * s + x] += (a + (bb - a) * ty) * amp
                }
                total += amp
                amp *= 0.5f
                cell /= 2
            }
            val px = IntArray(s * s) { i ->
                val t = noise[i] / total
                val alpha = (222 + t * 30).toInt().coerceIn(0, 255)
                val lift = (t * 26).toInt()
                Color.argb(alpha, Color.red(FOG_RGB) + lift, Color.green(FOG_RGB) + lift, Color.blue(FOG_RGB) + lift + 6)
            }
            val bmp = Bitmap.createBitmap(px, s, s, Bitmap.Config.ARGB_8888)
            return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }

        private fun smooth(t: Float) = t * t * (3 - 2 * t)
    }
}
