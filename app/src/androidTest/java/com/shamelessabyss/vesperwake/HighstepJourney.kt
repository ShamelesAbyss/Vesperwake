// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MobileInput
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Detached Tiny worlds. Walk to the risers from spawn with the thumb
 * held level. Only the last stride is deliberately interrupted by Jump. */
internal object HighstepJourney {
    fun verify(rt: EidolithNativeRuntime): String {
        val id = 0x7777777777777777L
        val feet = HeroHighstep()
        val stick = MobileInput()
        val p = DoubleArray(3)
        val m = LongArray(4)
        val stock = IntArray(6)
        stick.configure(988.0, 869.0, 100.0, deadZone = .15, fixed = true,
            dragAnywhere = true, smoothMovement = true, followThumb = true)
        fun fresh(seed: Long) = checkNotNull(rt.forgeCreate(seed, UUID(id, id), 0, 1, null, IntArray(24)))

        fun tick(frame: Int = -1, jump: Boolean = false) {
            val before = m[0]
            val x = p[0]
            val y = p[1]
            val axis = stick.snapshot().moveAxis
            val flags = rt.worldStepTick(axis, jump, p, m)
            check(flags >= 0 && m[0] == before + 1 && m[2] == flags.toLong())
            val contact = flags and 4 != 0
            check((flags and 2 != 0) == jump)
            val seen = feet.observe(m[0], p[0], p[1], contact, !jump)
            check(seen == frame) {
                "Highstep tick=${m[0]} axis=$axis flags=$flags dy=${p[1]-y} pose=$seen expected=$frame"
            }
            if (jump) check(!contact && flags and 1 == 0 && p[1] < y && p[2] < 0.0)
            if (seen >= 0) {
                check(contact && flags and 1 != 0 && p[2] == 0.0 && feet.left == (axis < 0))
                check(abs(p[0] - x - .11 * axis) < 1e-8)
                if (seen == 0) {
                    check(y - p[1] in .95..1.01)
                    val from = floor(x).toInt()
                    val to = from + if (axis > 0) 1 else -1
                    val lower = (y + .72).roundToInt()
                    check(rt.worldElevation(from) == lower && rt.worldElevation(to) == lower - 1)
                    for ((col, row) in listOf(from to lower, to to lower - 1)) {
                        check(rt.worldTile(col, row) in 1..3)
                        check(rt.worldTile(col, row - 1) == 0 && rt.worldTile(col, row - 2) == 0)
                    }
                } else check(p[1] == y)
            }
        }

        fun walk(world: ByteArray, direction: Int, until: Int) {
            feet.clear()
            check(rt.worldDecode(world) > 0 && rt.worldReadSnapshot(p, stock, m) == 0 && m[0] == 0L)
            repeat(10) { tick() }
            check(stick.down(0, 210.0, 710.0) && stick.move(0, 210.0 + 100 * direction, 710.0))
            check(stick.snapshot().moveAxis == direction.toDouble())
            repeat(until - 10) { tick() }
        }

        val tiny = fresh(142)
        walk(tiny, 1, 202)
        repeat(8) { tick(it) }
        tick()
        check(stick.up(0))
        walk(tiny, -1, 112)
        repeat(8) { tick(it) }
        tick()
        // A second shelf one column later starts a new stride. Snapshot
        // midway so reloading cannot inherit the old planted-foot pose.
        repeat(3) { tick(it) }
        val at = m[0]
        val pose = p.copyOf()
        val saved = checkNotNull(rt.worldEncode())
        tick(jump = true)
        val interrupted = m[0]
        check(stick.up(0))
        tick()
        feet.clear()
        check(rt.worldDecode(saved) > 0 && rt.worldReadSnapshot(p, stock, m) == 0)
        check(m[0] == at && p.contentEquals(pose) && saved.contentEquals(rt.worldEncode()))
        repeat(8) { tick() }

        // A held travel input against a real obstruction cannot invent a rise.
        walk(fresh(38), -1, 112)
        val blocked = p.copyOf()
        val wall = floor(p[0]).toInt() - 1
        check(rt.worldTile(wall, (p[1] + .72).roundToInt() - 1) != 0)
        repeat(8) { tick(); check(p.contentEquals(blocked) && m[2] and 4L != 0L) }
        check(stick.up(0))
        return "HIGHSTEP_JNI_PASS seed=142 east=203 west=113,122 frames=8,8 jump=$interrupted cold=$at wall=38"
    }
}
