package dev.carapps.fog

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/** Web Mercator, the projection map tiles use. x and y run 0 .. 2^zoom across the world. */
object Mercator {
    private const val EARTH_CIRCUMFERENCE = 40075016.686

    fun x(lon: Double, zoom: Int): Double = (lon + 180.0) / 360.0 * (1 shl zoom)

    fun y(lat: Double, zoom: Int): Double {
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * (1 shl zoom)
    }

    fun lon(x: Double, zoom: Int): Double = x / (1 shl zoom) * 360.0 - 180.0

    fun lat(y: Double, zoom: Int): Double = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y / (1 shl zoom)))))

    /** Ground size of one unit at this zoom and latitude, in metres. */
    fun metres(lat: Double, zoom: Int): Double = EARTH_CIRCUMFERENCE * cos(Math.toRadians(lat)) / (1 shl zoom)
}

/**
 * The revealed part of the world, as a grid of small cells.
 *
 * A cell is one zoom-21 map tile: about 19 m across at the equator, 16.5 m in Cairo.
 * Cells are grouped in buckets of 64 x 64 (one zoom-15 tile, about 1 km across), and a
 * bucket stores its cells as 64 rows of 64 bits. Only buckets with something revealed
 * exist, so a whole city of driving takes a few hundred kilobytes.
 *
 * Plain Kotlin with no Android types, so it can be unit tested on a desktop JVM.
 * Not thread safe: the app only touches it from the main thread.
 */
class FogStore {

    class Bucket(val bx: Int, val by: Int) {
        /** Row r is cells (0..63, r). Bit c set means cell c of that row is revealed. */
        val rows = LongArray(SIZE)
        var count = 0
            internal set
        /** Bumped on every change, so drawing code can tell when to rebuild its picture. */
        var version = 0
            internal set

        fun isSet(col: Int, row: Int): Boolean = (rows[row] ushr col) and 1L == 1L

        /** Latitude of this bucket's middle, for area sums. */
        val midLat: Double get() = Mercator.lat(by + 0.5, BUCKET_ZOOM)
    }

    private val buckets = HashMap<Long, Bucket>()

    /** Bumped on every change to any bucket. */
    var version = 0
        private set

    /** Changes when buckets are replaced wholesale, because their own versions then start over. */
    var generation = 0
        private set

    var cellCount = 0L
        private set

    val bucketCount: Int get() = buckets.size

    fun buckets(): Collection<Bucket> = buckets.values

    fun bucket(bx: Int, by: Int): Bucket? = buckets[key(bx, by)]

    fun isRevealed(cx: Int, cy: Int): Boolean =
        bucket(cx shr SHIFT, cy shr SHIFT)?.isSet(cx and MASK, cy and MASK) ?: false

    /** Reveals one cell. True if it was still fogged. */
    fun reveal(cx: Int, cy: Int): Boolean {
        if (cx < 0 || cy < 0 || cx >= WORLD || cy >= WORLD) return false
        val k = key(cx shr SHIFT, cy shr SHIFT)
        val b = buckets.getOrPut(k) { Bucket(cx shr SHIFT, cy shr SHIFT) }
        val col = cx and MASK
        val row = cy and MASK
        val bit = 1L shl col
        if (b.rows[row] and bit != 0L) return false
        b.rows[row] = b.rows[row] or bit
        b.count++
        b.version++
        cellCount++
        version++
        return true
    }

    /** Reveals a disc of [radiusM] metres around a point. Returns how many cells were new. */
    fun revealAround(lat: Double, lon: Double, radiusM: Double): Int {
        val fx = Mercator.x(lon, CELL_ZOOM)
        val fy = Mercator.y(lat, CELL_ZOOM)
        val r = radiusM / Mercator.metres(lat, CELL_ZOOM)
        var added = 0
        if (reveal(floor(fx).toInt(), floor(fy).toInt())) added++
        for (cy in floor(fy - r).toInt()..floor(fy + r).toInt()) {
            // Cells whose middle is inside the disc.
            val dy = cy + 0.5 - fy
            val half = sqrt(max(0.0, r * r - dy * dy))
            if (dy * dy <= r * r) added += revealSpan(cy, ceil(fx - half - 0.5).toInt(), floor(fx + half - 0.5).toInt())
        }
        return added
    }

    /** Reveals cells [from]..[to] of row [cy], a bucket's worth at a time. Returns how many were new. */
    private fun revealSpan(cy: Int, from: Int, to: Int): Int {
        if (cy < 0 || cy >= WORLD) return 0
        val x0 = max(from, 0)
        val x1 = min(to, WORLD - 1)
        val row = cy and MASK
        var added = 0
        var x = x0
        while (x <= x1) {
            val bx = x shr SHIFT
            val end = min(x1, (bx shl SHIFT) + MASK)
            val width = end - x + 1
            val bits = (if (width >= SIZE) -1L else (1L shl width) - 1) shl (x and MASK)
            val b = buckets.getOrPut(key(bx, cy shr SHIFT)) { Bucket(bx, cy shr SHIFT) }
            val new = java.lang.Long.bitCount(bits and b.rows[row].inv())
            if (new > 0) {
                b.rows[row] = b.rows[row] or bits
                b.count += new
                b.version++
                cellCount += new
                version++
                added += new
            }
            x = end + 1
        }
        return added
    }

    /** Replaces everything here with [road] made [radiusM] wider on every side. */
    fun setWidened(road: FogStore, radiusM: Double) {
        clear()
        for (b in road.buckets()) {
            val r = radiusM / Mercator.metres(b.midLat, CELL_ZOOM)
            val reach = floor(r).toInt()
            val half = IntArray(2 * reach + 1) { sqrt(r * r - (it - reach) * (it - reach)).toInt() }
            for (row in 0 until SIZE) for (col in 0 until SIZE) {
                if (!b.isSet(col, row)) continue
                val cx = (b.bx shl SHIFT) + col
                val cy = (b.by shl SHIFT) + row
                // Cells inside the road are covered by the discs around its edge.
                val edge = !road.isRevealed(cx - 1, cy) || !road.isRevealed(cx + 1, cy) ||
                    !road.isRevealed(cx, cy - 1) || !road.isRevealed(cx, cy + 1)
                if (!edge) reveal(cx, cy)
                else for (i in half.indices) revealSpan(cy + i - reach, cx - half[i], cx + half[i])
            }
        }
    }

    /**
     * Reveals a band along the straight line between two fixes, so a fast drive with one fix
     * a second leaves a continuous road and not a string of dots.
     */
    fun revealAlong(lat1: Double, lon1: Double, lat2: Double, lon2: Double, radiusM: Double): Int {
        val step = max(radiusM * 0.6, 1.0)
        val dist = distanceM(lat1, lon1, lat2, lon2)
        val n = max(1, ceil(dist / step).toInt())
        var added = 0
        for (i in 1..n) {
            val t = i.toDouble() / n
            added += revealAround(lat1 + (lat2 - lat1) * t, lon1 + (lon2 - lon1) * t, radiusM)
        }
        return added
    }

    /** Adds everything revealed in [other] to this one. */
    fun merge(other: FogStore) {
        for (b in other.buckets()) for (row in 0 until SIZE) for (col in 0 until SIZE) {
            if (b.isSet(col, row)) reveal((b.bx shl SHIFT) + col, (b.by shl SHIFT) + row)
        }
    }

    fun clear() {
        buckets.clear()
        cellCount = 0
        version++
        generation++
    }

    private var areaVersion = -1
    private var areaCache = 0.0

    /** Revealed ground in square kilometres. */
    fun areaKm2(): Double {
        if (areaVersion != version) {
            var sum = 0.0
            for (b in buckets.values) {
                val m = Mercator.metres(b.midLat, CELL_ZOOM)
                sum += b.count * m * m
            }
            areaCache = sum / 1_000_000.0
            areaVersion = version
        }
        return areaCache
    }

    /** Converts a cell count near [lat] to square kilometres. */
    fun cellsToKm2(cells: Int, lat: Double): Double {
        val m = Mercator.metres(lat, CELL_ZOOM)
        return cells * m * m / 1_000_000.0
    }

    /**
     * Share of the cells inside a lat/lon box that are revealed, 0..1. Null when the box is
     * too big to count quickly (more than about a country).
     */
    fun fractionIn(north: Double, south: Double, west: Double, east: Double): Double? {
        val cx0 = floor(Mercator.x(west, CELL_ZOOM)).toLong().coerceIn(0, WORLD - 1L)
        val cx1 = floor(Mercator.x(east, CELL_ZOOM)).toLong().coerceIn(0, WORLD - 1L)
        val cy0 = floor(Mercator.y(north, CELL_ZOOM)).toLong().coerceIn(0, WORLD - 1L)
        val cy1 = floor(Mercator.y(south, CELL_ZOOM)).toLong().coerceIn(0, WORLD - 1L)
        if (cx1 < cx0 || cy1 < cy0) return null
        val total = (cx1 - cx0 + 1) * (cy1 - cy0 + 1)
        val bx0 = (cx0 shr SHIFT).toInt()
        val bx1 = (cx1 shr SHIFT).toInt()
        val by0 = (cy0 shr SHIFT).toInt()
        val by1 = (cy1 shr SHIFT).toInt()
        val span = (bx1 - bx0 + 1).toLong() * (by1 - by0 + 1)
        var seen = 0L
        val visit = { b: Bucket ->
            if (b.bx in bx0..bx1 && b.by in by0..by1 && b.count > 0) seen += countIn(b, cx0, cx1, cy0, cy1)
        }
        if (span <= buckets.size) {
            for (bx in bx0..bx1) for (by in by0..by1) bucket(bx, by)?.let(visit)
        } else {
            if (span > 4_000_000L) return null
            buckets.values.forEach(visit)
        }
        return seen.toDouble() / total
    }

    private fun countIn(b: Bucket, cx0: Long, cx1: Long, cy0: Long, cy1: Long): Int {
        val baseX = b.bx.toLong() shl SHIFT
        val baseY = b.by.toLong() shl SHIFT
        val c0 = max(0L, cx0 - baseX).toInt()
        val c1 = min(MASK.toLong(), cx1 - baseX).toInt()
        val r0 = max(0L, cy0 - baseY).toInt()
        val r1 = min(MASK.toLong(), cy1 - baseY).toInt()
        if (c0 == 0 && c1 == MASK && r0 == 0 && r1 == MASK) return b.count
        val width = c1 - c0 + 1
        val colMask = if (width >= 64) -1L else ((1L shl width) - 1) shl c0
        var n = 0
        for (r in r0..r1) n += java.lang.Long.bitCount(b.rows[r] and colMask)
        return n
    }

    /** The lat/lon box around everything revealed: north, south, west, east. Null when empty. */
    fun bounds(): DoubleArray? {
        if (buckets.isEmpty()) return null
        var x0 = Int.MAX_VALUE; var x1 = Int.MIN_VALUE
        var y0 = Int.MAX_VALUE; var y1 = Int.MIN_VALUE
        for (b in buckets.values) {
            if (b.count == 0) continue
            x0 = min(x0, b.bx); x1 = max(x1, b.bx)
            y0 = min(y0, b.by); y1 = max(y1, b.by)
        }
        if (x0 > x1) return null
        return doubleArrayOf(
            Mercator.lat(y0.toDouble(), BUCKET_ZOOM),
            Mercator.lat(y1 + 1.0, BUCKET_ZOOM),
            Mercator.lon(x0.toDouble(), BUCKET_ZOOM),
            Mercator.lon(x1 + 1.0, BUCKET_ZOOM),
        )
    }

    // ---- Saving -------------------------------------------------------------------------

    fun write(out: DataOutputStream) {
        val list = buckets.values.filter { it.count > 0 }
        out.writeInt(MAGIC)
        out.writeInt(FORMAT)
        out.writeInt(list.size)
        for (b in list) {
            out.writeInt(b.bx)
            out.writeInt(b.by)
            for (r in b.rows) out.writeLong(r)
        }
    }

    /** Replaces everything with what [input] holds. Throws on a damaged or unknown file. */
    fun read(input: DataInputStream) {
        if (input.readInt() != MAGIC) throw IOException("Not a fog file")
        val format = input.readInt()
        if (format != FORMAT) throw IOException("Unknown fog format $format")
        val n = input.readInt()
        if (n < 0 || n > 10_000_000) throw IOException("Bad bucket count $n")
        val fresh = HashMap<Long, Bucket>(n * 2)
        var cells = 0L
        repeat(n) {
            val b = Bucket(input.readInt(), input.readInt())
            if (b.bx !in 0 until BUCKETS || b.by !in 0 until BUCKETS) throw IOException("Bad bucket ${b.bx},${b.by}")
            var c = 0
            for (r in 0 until SIZE) {
                b.rows[r] = input.readLong()
                c += java.lang.Long.bitCount(b.rows[r])
            }
            b.count = c
            cells += c
            fresh[key(b.bx, b.by)] = b
        }
        buckets.clear()
        buckets.putAll(fresh)
        cellCount = cells
        version++
        generation++
    }

    /** Writes to a temporary file and then swaps it in, so a power cut never leaves half a file. */
    fun save(file: File) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { fos ->
            val out = DataOutputStream(fos.buffered())
            write(out)
            out.flush()
            fos.fd.sync()
        }
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("Could not replace ${file.name}")
        }
    }

    /** Loads [file] if it exists. False (and nothing changed) if it was missing or damaged. */
    fun load(file: File): Boolean {
        if (!file.exists()) return false
        return try {
            DataInputStream(file.inputStream().buffered()).use { read(it) }
            true
        } catch (e: IOException) {
            false
        }
    }

    companion object {
        const val CELL_ZOOM = 21
        const val BUCKET_ZOOM = 15
        const val SHIFT = CELL_ZOOM - BUCKET_ZOOM
        const val SIZE = 1 shl SHIFT
        const val MASK = SIZE - 1
        const val WORLD = 1 shl CELL_ZOOM
        const val BUCKETS = 1 shl BUCKET_ZOOM

        private const val MAGIC = 0x464F4731 // "FOG1"
        private const val FORMAT = 1

        fun key(bx: Int, by: Int): Long = (bx.toLong() shl 32) or (by.toLong() and 0xFFFFFFFFL)

        fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val p1 = Math.toRadians(lat1)
            val p2 = Math.toRadians(lat2)
            val dp = p2 - p1
            val dl = Math.toRadians(lon2 - lon1)
            val a = kotlin.math.sin(dp / 2).let { it * it } +
                cos(p1) * cos(p2) * kotlin.math.sin(dl / 2).let { it * it }
            return 2 * r * kotlin.math.asin(sqrt(min(1.0, a)))
        }
    }
}
