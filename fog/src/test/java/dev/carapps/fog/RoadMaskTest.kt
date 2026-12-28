package dev.carapps.fog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RoadMaskTest {

    private val style = RoadMask.Style.STREET
    private val side = style.side
    private fun ByteArray.at(x: Int, y: Int) = this[y * side + x].toInt() and 0xFF

    /** A diagonal road as wide as a driven one, about three cells, through two neighbouring buckets. */
    private fun diagonal() = FogStore().apply {
        val x0 = 100 shl FogStore.SHIFT
        val y0 = 200 shl FogStore.SHIFT
        for (i in 4 until 120) for (d in -1..1) for (e in -1..1) reveal(x0 + i + d, y0 + i / 2 + e)
    }

    @Test
    fun roadIsClearAndTheRestIsFog() {
        val s = diagonal()
        val m = RoadMask.build(s, s.bucket(100, 200)!!, style)
        assertEquals(255, m.at(30 * 4 + 2, 15 * 4 + 2))
        assertEquals(0, m.at(10 * 4, 50 * 4))
        assertTrue("edges are soft", m.any { (it.toInt() and 0xFF) in 60..200 })
    }

    @Test
    fun noSeamBetweenBuckets() {
        val s = diagonal()
        val a = RoadMask.build(s, s.bucket(100, 200)!!, style)
        val b = RoadMask.build(s, s.bucket(101, 200)!!, style)
        for (y in 0 until side) assertTrue("row $y", abs(a.at(side - 1, y) - b.at(0, y)) < 90)
    }

    @Test
    fun mergeAddsBothSides() {
        val a = diagonal()
        val before = a.cellCount
        a.merge(FogStore().apply { reveal(5, 5); reveal((100 shl 6) + 10, (200 shl 6) + 5) })
        assertEquals(before + 1, a.cellCount)
        assertTrue(a.isRevealed(5, 5))
    }

    @Test
    fun theGroundIsWiderThanTheStreet() {
        val s = diagonal()
        fun clear(style: RoadMask.Style) = RoadMask.build(s, s.bucket(100, 200)!!, style).count { (it.toInt() and 0xFF) > 128 } /
            (style.scale * style.scale)
        assertTrue(clear(RoadMask.Style.STREET) in 1 until clear(RoadMask.Style.GROUND))
    }
}
