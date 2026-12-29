// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MobileInput
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Descend two real shelves, climb Highstep's east lip and turn back over it.
 * Feed only the completed Rust tick to the same observer as the field worker. */
internal object DownstepJourney {
    fun verify(rt: EidolithNativeRuntime): String {
        val id = 0x7777777777777777L
        val tiny = checkNotNull(rt.forgeCreate(142, UUID(id, id), 0, 1, null, IntArray(24)))
        val stick = MobileInput()
        stick.configure(988.0, 869.0, 100.0, deadZone = .15, fixed = true,
            dragAnywhere = true, smoothMovement = true, followThumb = true)
        val feet = Downstep()
        val p = DoubleArray(3)
        val m = LongArray(4)
        val stock = IntArray(6)

        fun open(bytes: ByteArray, tick: Long) {
            feet.clear()
            check(rt.worldDecode(bytes) > 0 && rt.worldReadSnapshot(p, stock, m) == 0)
            check(m[0] == tick && stock.all { it == 0 } && feet.frame == -1)
            check(bytes.contentEquals(rt.worldEncode()))
        }
        fun move(side: Int) {
            check(stick.move(0, 210.0 + 100 * side, 710.0))
            check(stick.snapshot().moveAxis == side.toDouble())
        }
        fun tick(expected: Int = -1, jump: Boolean = false): Int {
            val x = p[0]
            val y = p[1]
            val next = m[0] + 1
            val axis = stick.snapshot().moveAxis
            val flags = rt.worldStepTick(axis, jump, p, m)
            check(flags >= 0 && m[0] == next && m[2] == flags.toLong() && (flags and 2 != 0) == jump)
            val frame = feet.observe(next, p[0], p[1], flags and 4 != 0, flags and 1 != 0, !jump)
            check(frame == expected && frame == feet.frame) {
                "Downstep tick=$next axis=$axis flags=$flags dy=${p[1]-y} frame=$frame expected=$expected"
            }
            if (frame >= 0) check(flags == 0 && abs(p[0] - x - axis * .11) < 1e-8 && p[1] > y)
            return flags
        }
        fun untilTick(end: Long) {
            repeat((end - m[0]).toInt()) { tick() }
        }
        fun descend(depart: Long, side: Int, lip: Int, upper: Int) {
            untilTick(depart - 1)
            check(m[2] == 5L && (p[1] + .72).roundToInt() == upper)
            check(stick.snapshot().moveAxis == side.toDouble())
            for ((x, y) in listOf(lip to upper, lip + side to upper + 1)) {
                check(rt.worldElevation(x) == y && rt.worldTile(x, y) in 1..3)
                check(rt.worldTile(x, y - 1) == 0 && rt.worldTile(x, y - 2) == 0)
            }
            for (age in 0..10) {
                val oldY = p[1]
                val flags = tick(when (age) { 0, 1 -> 0; in 2..5 -> 1; else -> -1 })
                if (age == 0) check(floor(p[0]).toInt() == lip + side)
                // The feet probe sees support one tick before the body collides.
                check(flags == when (age) { 9 -> 1; 10 -> 5; else -> 0 })
                if (age < 10) check(abs(p[1] - oldY - .018 * (age + 1)) < 1e-8)
            }
            check((p[1] + .72).roundToInt() == upper + 1 && p[2] == 0.0)
        }

        open(tiny, 0)
        untilTick(10)
        check(stick.down(0, 210.0, 710.0))
        move(1)
        untilTick(160)
        val edge = checkNotNull(rt.worldEncode())
        descend(163, 1, 68, 2)
        descend(181, 1, 70, 3)
        untilTick(214)
        move(-1)
        descend(226, -1, 74, 3)

        // At 162 the held thumb still has a foot on the shelf. One tick
        // later Jump is requested after the horizontal sweep has left it.
        move(1)
        open(edge, 160)
        tick()
        check(tick(jump = true) == 2 && abs(p[2] + .282) < 1e-8)
        untilTick(199)
        // A brief contact before settling is not a fresh departure.
        check(tick() == 4 && tick() == 0 && tick() == 1 && tick() == 5)
        open(edge, 160)
        untilTick(162)
        check(tick(jump = true) == 2 && abs(p[2] - .018) < 1e-8)
        untilTick(173)

        open(edge, 160)
        untilTick(162)
        tick(0)
        tick(0)
        tick(1)
        val falling = p.copyOf()
        val saved = checkNotNull(rt.worldEncode())
        move(-1)
        check(tick() == 0 && p[0] < falling[0] && p[1] > falling[1])
        // Reopen in flight. Gravity and the horizontal input carry on,
        // but the last grounded step must not replay from this sample.
        open(saved, 165)
        check(p.contentEquals(falling))
        move(1)
        check(tick() == 0 && p[0] > falling[0] && abs(p[2] - .072) < 1e-8)
        untilTick(173)
        check(m[2] == 5L && stick.up(0))
        return "DOWNSTEP_JNI_PASS seed=142 east=163,181 west=226 frames=2,4 " +
            "support=172,190,235 jump=162,163 reverse=166 cold=165"
    }
}
