package dev.carapps.fog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files

/** Made-up coordinates (a field in the Atlantic), not anyone's real drive. */
class FogStoreTest {

    private val lat = 10.0
    private val lon = -30.0

    @Test
    fun mercatorRoundTrips() {
        val x = Mercator.x(lon, 21)
        val y = Mercator.y(lat, 21)
        assertEquals(lon, Mercator.lon(x, 21), 1e-9)
        assertEquals(lat, Mercator.lat(y, 21), 1e-9)
    }

    @Test
    fun revealingTwiceAddsNothing() {
        val s = FogStore()
        val first = s.revealAround(lat, lon, 25.0)
        assertTrue(first in 5..20)
        assertEquals(0, s.revealAround(lat, lon, 25.0))
        assertEquals(first.toLong(), s.cellCount)
    }

    @Test
    fun lineIsContinuousAndRoughlyTheRightArea() {
        val s = FogStore()
        // About 1 km due east.
        val lon2 = lon + 1000.0 / (111_320.0 * Math.cos(Math.toRadians(lat)))
        s.revealAlong(lat, lon, lat, lon2, 25.0)
        // A 1 km x 50 m band is 0.05 km²; the grid rounds that a little.
        val a = s.areaKm2()
        assertTrue("area $a", a in 0.04..0.08)
        // Every cell along the centre line is revealed.
        val cy = Mercator.y(lat, 21).toInt()
        val x0 = Mercator.x(lon, 21).toInt()
        val x1 = Mercator.x(lon2, 21).toInt()
        for (cx in x0..x1) assertTrue("gap at $cx", s.isRevealed(cx, cy))
    }

    @Test
    fun saveAndLoadKeepEverything() {
        val s = FogStore()
        s.revealAround(lat, lon, 40.0)
        s.revealAround(-33.0, 151.0, 40.0)
        val bytes = ByteArrayOutputStream().also { s.write(DataOutputStream(it)) }.toByteArray()
        val t = FogStore()
        t.read(DataInputStream(ByteArrayInputStream(bytes)))
        assertEquals(s.cellCount, t.cellCount)
        assertEquals(s.bucketCount, t.bucketCount)
        for (b in s.buckets()) assertTrue(b.rows.contentEquals(t.bucket(b.bx, b.by)!!.rows))
    }

    @Test
    fun fileSaveIsAtomicAndLoadRejectsJunk() {
        val dir = Files.createTempDirectory("fog").toFile()
        val f = File(dir, "fog.bin")
        val s = FogStore()
        s.revealAround(lat, lon, 25.0)
        s.save(f)
        assertFalse(File(dir, "fog.bin.tmp").exists())
        val t = FogStore()
        assertTrue(t.load(f))
        assertEquals(s.cellCount, t.cellCount)

        f.writeText("not a fog file")
        val u = FogStore()
        assertFalse(u.load(f))
        assertEquals(0L, u.cellCount)
        dir.deleteRecursively()
    }

    @Test
    fun fractionAndBounds() {
        val s = FogStore()
        assertNull(s.bounds())
        s.revealAround(lat, lon, 25.0)
        val b = s.bounds()
        assertNotNull(b)
        assertTrue(lat < b!![0] && lat > b[1] && lon > b[2] && lon < b[3])
        val d = 0.01
        val f = s.fractionIn(lat + d, lat - d, lon - d, lon + d)!!
        assertTrue("fraction $f", f > 0.0 && f < 0.01)
        assertEquals(0.0, s.fractionIn(lat + 1.0, lat + 0.9, lon, lon + 0.1)!!, 0.0)
    }

    @Test
    fun clearEmptiesEverything() {
        val s = FogStore()
        s.revealAround(lat, lon, 25.0)
        s.clear()
        assertEquals(0L, s.cellCount)
        assertEquals(0, s.bucketCount)
        assertEquals(0.0, s.areaKm2(), 0.0)
    }

    @Test
    fun widenedRoadShowsTheNeighbourhood() {
        val road = FogStore().apply { revealAlong(30.05, 31.23, 30.05, 31.24, 25.0) }
        val seen = FogStore().apply { setWidened(road, 150.0) }
        fun shows(s: FogStore, north: Double) =
            s.isRevealed(Mercator.x(31.235, FogStore.CELL_ZOOM).toInt(), Mercator.y(30.05 + north / 111_320, FogStore.CELL_ZOOM).toInt())
        assertTrue(shows(seen, 0.0)); assertTrue(shows(seen, 145.0)); assertTrue(shows(seen, -145.0))
        assertFalse(shows(seen, 210.0)); assertFalse(shows(road, 60.0))
        assertEquals(seen.cellCount, seen.buckets().sumOf { b -> b.rows.sumOf { java.lang.Long.bitCount(it) } }.toLong())
        // Growing it while driving gives nearly the same picture as working it out from the file.
        val live = FogStore().apply { revealAlong(30.05, 31.23, 30.05, 31.24, 175.0) }
        assertEquals(seen.cellCount.toDouble(), live.cellCount.toDouble(), seen.cellCount * 0.06)
    }
}
