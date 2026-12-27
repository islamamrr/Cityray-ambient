package dev.carapps.fog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Made-up coordinates, not anyone's real position. */
class PhoneFixTest {

    @Test
    fun readsAFullLine() {
        assertEquals(
            PhoneFix(10.5, -30.25, 6f, 1700000000000L, 13.9f, 270f),
            PhoneFix.parse("10.500000,-30.250000,6,1700000000000,13.9,270\n"),
        )
    }

    @Test
    fun speedAndBearingAreOptional() {
        val bare = PhoneFix(10.5, -30.25, 6f, 1700000000000L, null, null)
        assertEquals(bare, PhoneFix.parse("10.5,-30.25,6,1700000000000"))
        assertEquals(bare, PhoneFix.parse("10.5,-30.25,6,1700000000000,,"))
    }

    @Test
    fun rejectsJunk() {
        for (s in listOf("", "hello", "10.5", "10.5,-30.25", "95,10,5,1", "10,200,5,1", "NaN,10,5,1", "10,20,x,1"))
            assertNull(s, PhoneFix.parse(s))
    }
}
