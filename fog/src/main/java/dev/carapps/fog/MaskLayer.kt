package dev.carapps.fog

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.Projection
import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.min

/**
 * Draws the revealed cells of a [store] over the map, in whatever way the paint says.
 *
 * Each bucket of 64 x 64 cells becomes an alpha mask that is stretched over the bucket's place
 * on screen. Close up that is a [RoadMask], with smooth curves and soft edges. Zoomed out,
 * small masks built with "any cell revealed" pooling keep thin roads visible.
 */
class MaskLayer(private val store: FogStore, private val style: RoadMask.Style) {

    private class Masks(var version: Int) {
        val levels = arrayOfNulls<Bitmap>(LEVELS)
        var smooth: Bitmap? = null
        var smoothVersion = -1
    }

    /** Where the buckets in view sit on screen: one corner plus a scale, so neighbours meet exactly. */
    class Grid(pj: Projection) {
        private val z = FogStore.BUCKET_ZOOM
        private val n = (1 shl z) - 1
        private val bb = pj.boundingBox
        val bx0 = floor(Mercator.x(bb.lonWest, z)).toInt().coerceIn(0, n)
        val bx1 = floor(Mercator.x(bb.lonEast, z)).toInt().coerceIn(0, n)
        val by0 = floor(Mercator.y(bb.latNorth, z)).toInt().coerceIn(0, n)
        val by1 = floor(Mercator.y(bb.latSouth, z)).toInt().coerceIn(0, n)
        // Both corners stay inside the world (bx1, by1 <= n), so the projection never clamps them.
        val p0: Point = pj.toPixels(GeoPoint(Mercator.lat(by0.toDouble(), z), Mercator.lon(bx0.toDouble(), z)), null)
        private val p1 = pj.toPixels(GeoPoint(Mercator.lat(by1 + 1.0, z), Mercator.lon(bx1 + 1.0, z)), null)
        val sx = (p1.x - p0.x).toDouble() / (bx1 - bx0 + 1)
        val sy = (p1.y - p0.y).toDouble() / (by1 - by0 + 1)
    }

    private var generation = store.generation
    private var smoothCount = 0
    private val masks = HashMap<Long, Masks>()
    private val dst = RectF()

    fun draw(c: Canvas, g: Grid, paint: Paint) {
        if (generation != store.generation) {
            generation = store.generation
            clear()
        }
        val size = min(g.sx, g.sy)
        val draw = { b: FogStore.Bucket ->
            if (b.count > 0 && b.bx in g.bx0..g.bx1 && b.by in g.by0..g.by1) {
                val left = g.p0.x + (b.bx - g.bx0) * g.sx
                val top = g.p0.y + (b.by - g.by0) * g.sy
                dst.set(left.toFloat(), top.toFloat(), (left + g.sx).toFloat(), (top + g.sy).toFloat())
                c.drawBitmap(mask(b, size), null, dst, paint)
            }
        }
        val inView = (g.bx1 - g.bx0 + 1).toLong() * (g.by1 - g.by0 + 1)
        if (inView <= store.bucketCount) {
            for (bx in g.bx0..g.bx1) for (by in g.by0..g.by1) store.bucket(bx, by)?.let(draw)
        } else {
            store.buckets().forEach(draw)
        }
        if (masks.size > MAX_CACHED || smoothCount > MAX_SMOOTH) clear()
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
        return bitmap(RoadMask.build(store, b, style), style.side).also { m.smooth = it; m.smoothVersion = v }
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

    fun clear() {
        masks.values.forEach { m ->
            m.levels.forEach { it?.recycle() }
            m.smooth?.recycle()
        }
        masks.clear()
        smoothCount = 0
    }

    private companion object {
        /** 64, 32, 16, 8 and 4 texels per bucket. */
        const val LEVELS = 5
        const val MAX_CACHED = 6000
        /** Smooth masks are up to 64 KB each. Above this bucket size on screen the cells would show. */
        const val MAX_SMOOTH = 400
        const val SMOOTH_ABOVE_PX = 90.0
    }
}
