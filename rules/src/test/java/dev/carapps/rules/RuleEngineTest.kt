package dev.carapps.rules

import dev.carapps.car.CarDecode.Gear
import dev.carapps.car.CarDecode.Ignition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleEngineTest {

    private val idle = Rule(id = "idle", trigger = Trigger.IDLE, idleSeconds = 90,
        condition = GearCondition.PARK, targetPackage = Rule.AMBIENT, skipWhenInFront = setOf("video"))
    private val ign = Rule(id = "ign", trigger = Trigger.IGNITION_ON, targetPackage = Rule.PLAYER)
    private val toD = Rule(id = "d", trigger = Trigger.GEAR_TO, gear = Gear.D, targetPackage = Rule.PLAYER)
    private val leaveP = Rule(id = "leave", trigger = Trigger.LEAVE_PARK, targetPackage = "x")

    private fun car(vararg r: Rule, grace: Long = 0) =
        RuleEngine(r.toList(), now = 0, carPresent = true, bootGraceUntil = grace)

    private fun ids(l: List<Rule>) = l.map { it.id }

    @Test fun idleFiresOnceAfterTimeInPark() {
        val e = car(idle)
        e.onGear(Gear.P, 0)
        assertTrue(e.tick(89_000, null).isEmpty())
        assertEquals(listOf("idle"), ids(e.tick(90_000, null)))
        assertTrue(e.tick(200_000, null).isEmpty())
        e.onTouch(210_000)
        assertTrue(e.tick(250_000, null).isEmpty())
        assertEquals(listOf("idle"), ids(e.tick(300_000, null)))
    }

    @Test fun idleNeedsParkAndUnknownGearIsNotParkOnTheCar() {
        val e = car(idle)
        assertTrue(e.tick(100_000, null).isEmpty()) // gear unknown
        e.onGear(Gear.D, 100_000)
        assertTrue(e.tick(200_000, null).isEmpty())
    }

    @Test fun unknownGearCountsAsParkOnAPhone() {
        val e = RuleEngine(listOf(idle), 0, carPresent = false)
        assertEquals(listOf("idle"), ids(e.tick(90_000, null)))
    }

    @Test fun idleSkipsListedAppsAndAppAlreadyInFront() {
        val e = car(idle)
        e.onGear(Gear.P, 0)
        assertTrue(e.tick(100_000, "video").isEmpty())
        assertTrue(e.tick(101_000, Rule.AMBIENT).isEmpty())
        // Counted as done for this idle period even after leaving the ambient app.
        assertTrue(e.tick(102_000, "launcher").isEmpty())
    }

    @Test fun ignitionOffToOnFires() {
        val e = car(ign)
        assertTrue(e.onIgnition(Ignition.OFF, 1000).isEmpty())
        assertEquals(listOf("ign"), ids(e.onIgnition(Ignition.ON, 2000)))
        // ON -> DRIVING is not a new switch-on.
        assertTrue(e.onIgnition(Ignition.DRIVING, 3000).isEmpty())
    }

    @Test fun firstOnReadingCountsOnlyRightAfterBoot() {
        assertEquals(listOf("ign"), ids(car(ign, grace = 180_000).onIgnition(Ignition.DRIVING, 60_000)))
        assertTrue(car(ign, grace = 180_000).onIgnition(Ignition.ON, 400_000).isEmpty())
    }

    @Test fun gearRulesIgnoreFirstReadingAndRepeats() {
        val e = car(toD, leaveP)
        assertTrue(e.onGear(Gear.D, 0).isEmpty()) // first reading
        e.onGear(Gear.P, 20_000)
        assertEquals(setOf("d", "leave"), ids(e.onGear(Gear.D, 40_000)).toSet())
        assertTrue(e.onGear(Gear.D, 40_100).isEmpty()) // ~10 Hz repeats
    }

    @Test fun cooldownStopsFlicker() {
        val e = car(toD)
        e.onGear(Gear.P, 0)
        assertEquals(1, e.onGear(Gear.D, 1000).size)
        e.onGear(Gear.N, 2000)
        assertTrue(e.onGear(Gear.D, 3000).isEmpty())
        e.onGear(Gear.N, 20_000)
        assertEquals(1, e.onGear(Gear.D, 21_000).size)
    }

    @Test fun disabledRulesNeverFire() {
        val e = car(ign.copy(enabled = false))
        e.onIgnition(Ignition.OFF, 0)
        assertTrue(e.onIgnition(Ignition.ON, 1000).isEmpty())
    }

    @Test fun stillValidRechecksAfterDelay() {
        val r = toD.copy(condition = GearCondition.NOT_PARK)
        val e = car(r)
        e.onGear(Gear.D, 0)
        assertTrue(e.stillValid(r, null))
        e.onGear(Gear.P, 1000)
        assertTrue(!e.stillValid(r, null))
    }
}
