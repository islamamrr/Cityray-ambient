package dev.carapps.fog

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Draws the fog: a dark, cloudy layer over the whole map with the revealed cells cut out.
 *
 * Each bucket of 64 x 64 cells becomes an alpha mask that is stretched over the bucket's place
 * on screen. Close up that is a [RoadMask], with smooth curves and soft edges. Zoomed out,
 * small masks built with "any cell revealed" pooling keep thin roads visible.
 */
class FogOverlay(private val store: FogStore) : Overlay() {

    private class Masks(var version: Int) {
        val levels = arrayOfNulls<Bitmap>(LEVELS)
        var smooth: Bitmap? = null
        var smoothVersion = -1
    }

    private var generation = store.generation
    private var smoothCount = 0
    private val masks = HashMap<Long, Masks>()
    private val clouds = cloudShader()
    private val cloudMatrix = Matrix()
    private val fogPaint = Paint().apply { shader = clouds }
    private val cut = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
    private val p0 = Point()
    private val p1 = Point()
    private val dst = RectF()
    private val bounds = Rect()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        if (generation != store.generation) {
            generation = store.generation
            clearMasks()
        }
        val pj = map.projection
        c.getClipBounds(bounds)
        if (bounds.isEmpty) bounds.set(0, 0, map.width, map.height)

        val bb = pj.boundingBox
        val z = FogStore.BUCKET_ZOOM
        val n = (1 shl z) - 1
        val bx0 = floor(Mercator.x(bb.lonWest, z)).toInt().coerceIn(0, n)
        val bx1 = floor(Mercator.x(bb.lonEast, z)).toInt().coerceIn(0, n)
        val by0 = floor(Mercator.y(bb.latNorth, z)).toInt().coerceIn(0, n)
        val by1 = floor(Mercator.y(bb.latSouth, z)).toInt().coerceIn(0, n)

        // Screen position of the bucket grid: one corner plus a scale, so neighbours meet exactly.
        // Both corners stay inside the world (bx1, by1 <= n), so the projection never clamps them.
        val spanX = bx1 - bx0 + 1
        val spanY = by1 - by0 + 1
        pj.toPixels(GeoPoint(Mercator.lat(by0.toDouble(), z), Mercator.lon(bx0.toDouble(), z)), p0)
        pj.toPixels(GeoPoint(Mercator.lat((by0 + spanY).toDouble(), z), Mercator.lon((bx0 + spanX).toDouble(), z)), p1)
        val sx = (p1.x - p0.x).toDouble() / spanX
        val sy = (p1.y - p0.y).toDouble() / spanY
        if (sx <= 0 || sy <= 0) return

        val layer = c.saveLayer(RectF(bounds), null)
        // Pin the cloud texture to the ground so it pans with the map.
        cloudMatrix.setTranslate(
            (((p0.x - bx0 * sx) % CLOUD) + CLOUD).toFloat(),
            (((p0.y - by0 * sy) % CLOUD) + CLOUD).toFloat(),
        )
        clouds.setLocalMatrix(cloudMatrix)
        c.drawRect(bounds, fogPaint)

        val size = min(sx, sy)
        val draw = { b: FogStore.Bucket ->
            if (b.count > 0 && b.bx in bx0..bx1 && b.by in by0..by1) {
                val left = p0.x + (b.bx - bx0) * sx
                val top = p0.y + (b.by - by0) * sy
                dst.set(left.toFloat(), top.toFloat(), (left + sx).toFloat(), (top + sy).toFloat())
                c.drawBitmap(mask(b, size), null, dst, cut)
            }
        }
        val cellsInView = (bx1 - bx0 + 1).toLong() * (by1 - by0 + 1)
        if (cellsInView <= store.bucketCount) {
            for (bx in bx0..bx1) for (by in by0..by1) store.bucket(bx, by)?.let(draw)
        } else {
            store.buckets().forEach(draw)
        }
        c.restoreToCount(layer)

        if (masks.size > MAX_CACHED || smoothCount > MAX_SMOOTH) clearMasks()
    }

    /** Close up a smooth mask, else the smallest pooled one that still has a texel per screen pixel. */
    private fun mask(b: FogStore.Bucket, screenPx: Double): Bitmap {
        val k = FogStore.key(b.bx, b.by)
        val m = masks.getOrPut(k) { Masks(b.version) }
        if (m.version != b.version) {
            m.levels.forEach { it?.recycle() }
            m.levels.fill(null)
            m.version = b.version
        }
        if (screenPx > SMOOTH_ABOVE_PX) return smooth(b, m)
        var level = 0
        while (level < LEVELS - 1 && (FogStore.SIZE shr (level + 1)) >= screenPx) level++
        return m.levels[level] ?: build(b, level).also { m.levels[level] = it }
    }

    private fun smooth(b: FogStore.Bucket, m: Masks): Bitmap {
        // Its edge depends on the neighbours too. Versions only grow, so their sum shows any change.
        var v = 0
        for (dy in -1..1) for (dx in -1..1) v += store.bucket(b.bx + dx, b.by + dy)?.version ?: 0
        m.smooth?.let { if (m.smoothVersion == v) return it }
        if (m.smooth == null) smoothCount++
        m.smooth?.recycle()
        return bitmap(RoadMask.build(store, b), RoadMask.SIDE).also { m.smooth = it; m.smoothVersion = v }
    }

    private fun build(b: FogStore.Bucket, level: Int): Bitmap {
        val full = FogStore.SIZE
        val side = full shr level
        val step = 1 shl level
        val bytes = ByteArray(side * side)
        for (row in 0 until full) {
            val bits = b.rows[row]
            if (bits == 0L) continue
            val r = row / step
            for (col in 0 until full) {
                if ((bits ushr col) and 1L == 1L) bytes[r * side + col / step] = 0xFF.toByte()
            }
        }
        return bitmap(bytes, side)
    }

    private fun bitmap(bytes: ByteArray, side: Int): Bitmap {
        val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ALPHA_8)
        // ALPHA_8 rows may be padded; copy row by row if so.
        if (bmp.rowBytes == side) {
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        } else {
            val padded = ByteArray(bmp.rowBytes * side)
            for (r in 0 until side) System.arraycopy(bytes, r * side, padded, r * bmp.rowBytes, side)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(padded))
        }
        return bmp
    }

    override fun onDetach(mapView: MapView?) {
        clearMasks()
        super.onDetach(mapView)
    }

    private fun clearMasks() {
        masks.values.forEach { m ->
            m.levels.forEach { it?.recycle() }
            m.smooth?.recycle()
        }
        masks.clear()
        smoothCount = 0
    }

    companion object {
        /** 64, 32, 16, 8 and 4 texels per bucket. */
        private const val LEVELS = 5
        private const val MAX_CACHED = 6000
        /** Smooth masks are 64 KB each. Above this bucket size on screen the cells would show. */
        private const val MAX_SMOOTH = 400
        private const val SMOOTH_ABOVE_PX = 90.0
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
