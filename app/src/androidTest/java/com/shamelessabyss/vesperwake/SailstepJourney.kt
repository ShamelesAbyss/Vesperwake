// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MobileInput
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import java.util.UUID
import kotlin.math.abs

/** Hold the movement thumb across a one-tick Jump at the Tiny 142 landing.
 * The Kotlin mirror observes Rust's completed pose. It never steps physics. */
internal object SailstepJourney {
    private enum class Flight { EAST, WEST, SLOW, VERTICAL, REVERSE, STOP, REOPEN }

    fun verify(rt: EidolithNativeRuntime): String {
        val id = 0x7777777777777777L
        val tiny = checkNotNull(rt.forgeCreate(142, UUID(id, id), 0, 1, null, IntArray(24)))
        val stick = MobileInput()
        stick.configure(988.0, 869.0, 100.0, deadZone = .15, fixed = true,
            dragAnywhere = true, smoothMovement = true, followThumb = true)
        val p = DoubleArray(3)
        val m = LongArray(4)
        val stock = IntArray(6)
        val world = Sandbox(142)
        val flight = SurveyorFlight()
        val sail = Sailstep()
        lateinit var kit: RootsPanel

        fun open(bytes: ByteArray, tick: Long) {
            val sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            check(rt.worldReadSnapshot(p, stock, m) == 0 && m[0] == tick && stock.all { it == 0 })
            val page = IntArray(28)
            check(rt.waterRoad(sid, 1, 0, RootsPanel.QUERY, page) == 0 && page[7] > 0)
            kit = RootsPanel(0, page, IntArray(0), IntArray(0))
            flight.clear()
            sail.clear()
        }
        fun drag(percent: Int) {
            if (percent == 0) {
                if (stick.snapshot().moveHeld) check(stick.up(0))
            } else {
                if (!stick.snapshot().moveHeld) check(stick.down(0, 210.0, 710.0))
                check(stick.move(0, 210.0 + percent, 710.0))
            }
        }
        fun step(jump: Boolean = false, expected: Boolean = false): TrailPose {
            val x = p[0]
            val y = p[1]
            val next = m[0] + 1
            val axis = stick.snapshot().moveAxis
            val flags = rt.worldStepTick(axis, jump, p, m)
            check(flags >= 0 && m[0] == next && flags.toLong() == m[2] && (flags and 2 != 0) == jump)
            check(abs(p[0] - x - axis * .11) < 1e-8)
            world.applyAuthoritativeMotion(p[0], p[1], p[2], jump, flags and 1 != 0, m[0], m[1])
            val lifted = sail.observe(next, world.x, world.y, flags and 4 != 0, world.isGrounded, true)
            val phase = flight.observe(world)
            val base = Arcfall.layer(TrailPose.NORMAL, kit, phase, flight.landingAge, p[1] - y, true)
            val body = Sailstep.layer(base, kit, lifted)
            check(lifted == expected && body.sailstep == expected) {
                "Sailstep t=$next axis=$axis flags=$flags dy=${p[1] - y} pose=$body expected=$expected"
            }
            if (expected) {
                check(flags and 5 == 0 && body.sailStep == base.slot - TrailPose.AIR_LAUNCH.slot)
            } else check(body == base)
            return body
        }
        fun settle() {
            drag(0)
            open(tiny, 0)
            repeat(10) { step() }
            check(m[2] == 5L && p[0] == 52.5 && abs(p[1] - 1.279) < 1e-8)
        }

        for (trial in Flight.entries) {
            settle()
            val side = if (trial == Flight.WEST) -1 else 1
            val running = trial == Flight.EAST || trial == Flight.WEST
            drag(when (trial) {
                Flight.SLOW -> 62
                Flight.VERTICAL -> 0
                else -> side * 100
            })
            repeat(10) { step() }
            val floor = p[1]
            var mask = 0
            for (t in 21..55) {
                // Steering resumes immediately. A broken run cannot start a
                // second takeoff, even when still rising at launch speed.
                if (t == 22 && trial == Flight.VERTICAL) drag(100)
                if (t == 24) when (trial) {
                    Flight.REVERSE -> drag(-100)
                    Flight.STOP -> drag(0)
                    Flight.REOPEN -> {
                        val saved = p.copyOf()
                        open(checkNotNull(rt.worldEncode()), 23)
                        check(saved.contentEquals(p) && !sail.flying)
                    }
                    else -> Unit
                }
                if (t == 25 && (trial == Flight.REVERSE || trial == Flight.STOP)) drag(100)
                val expected = when (trial) {
                    Flight.EAST, Flight.WEST -> t <= 52
                    Flight.SLOW, Flight.VERTICAL -> false
                    else -> t <= 23
                }
                val body = step(t == 21, expected)
                if (expected) mask = mask or (1 shl body.sailStep)
                if (t == 21) {
                    check(m[2] == 2L && abs(p[2] + .282) < 1e-8)
                    val speed = stick.snapshot().moveAxis * .11
                    when (trial) {
                        Flight.SLOW -> check(speed in 0.055..0.075)
                        Flight.VERTICAL -> check(speed == 0.0)
                        else -> check(speed == side * .11)
                    }
                }
                if (t == 36) check(abs(floor - p[1] - 2.352) < 1e-8)
                if (t == 53) check(m[2] == 5L && body == TrailPose.LAND_TOUCH)
            }
            if (running) check(mask == 0x7f && abs(p[0] - 52.5 - side * 4.95) < 1e-8)
        }

        // At the east lip the horizontal sweep loses the shelf before
        // Jump is evaluated. Neither an empty stride nor a late tap lifts.
        settle()
        drag(100)
        repeat(151) { step() }
        check(m[2] == 5L && rt.worldElevation(68) == 2 && rt.worldElevation(69) == 3)
        val lip = checkNotNull(rt.worldEncode())
        for (tap in listOf(false, true)) {
            if (tap) open(lip, 161)
            step()
            check(m[0] == 162L && m[2] == 5L)
            val y = p[1]
            step(tap)
            check(m[0] == 163L && m[2] == (if (tap) 2L else 0L) && abs(p[1] - y - .018) < 1e-8)
            repeat(10) { step() }
            check(m[2] == 5L && p[1] - y in .95..1.01)
        }
        drag(0)
        return "SAILSTEP_JNI_PASS seed=142 sides=2 frames=7 peak=2.352 slow=0 vertical=0 " +
            "reverse=0 stop=0 ledge=163 reopen=1"
    }
}
