// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Tiny 142. Fork the same earned spear in memory. No live slot or UI input. */
internal object LongpointJourney {
    private const val WILD = 0x574c4431
    private const val STRIKE = 258
    private const val GUARD = 262

    fun verify(runner: Instrumentation): String {
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val road = Road(rt)
            val spear = road.equip()
            road.riposte(spear)
            for (trial in Miss.entries) road.miss(spear, trial)
            road.priority(spear)
            return "LONGPOINT_JNI_PASS seed=142 counter=65,0 hits=1 patrol=2,1 recovery=10 " +
                "replay=0 misses=${Miss.entries.size} priority=1 reopen=1 " + BucklerJourney.verify(rt,spear) +
                " " + ShorthaftJourney.verify(rt,spear) +
                " " + HighlineJourney.verify(rt,spear) +
                "\n" + SlipwakeJourney.verify(rt,spear)
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }

    private enum class Miss { UNGUARDED, WIDE, WALL, AIRBORNE, DISTANT }

    private class Road(private val rt: EidolithNativeRuntime) {
        private var sid = 0L
        private val pose = DoubleArray(3)
        private val meta = LongArray(4)
        private val stock = IntArray(6)
        private val reply = IntArray(28)

        private fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0L)
        }

        private fun step(axis: Double = 0.0, jump: Boolean = false) {
            check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
        }

        private fun grounded() = meta[2] and 1L != 0L

        private fun walk(column: Int) {
            repeat(256) {
                val dx = column + .5 - pose[0]
                if (abs(dx) < .05 && grounded()) return
                step((dx / .11).coerceIn(-1.0, 1.0))
            }
            error("Longpoint approach blocked at ${pose[0]}, goal $column")
        }

        private fun read(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }

        private fun use(n: Int, verb: Int) {
            val page = read(n)
            check((3..6).any { page[it] == verb }) { "Missing verb $verb on page $n" }
            check(rt.waterRoad(sid, page[1], verb, 0, reply) == 1)
        }

        fun equip(): ByteArray {
            val id = 0x2323232323232323L
            open(checkNotNull(rt.forgeCreate(142L, UUID(id, id), 0, 1, null, IntArray(24))))
            repeat(30) { step() }
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock.all { it == 0 })
            val spawn = floor(pose[0]).toInt()
            val side = read(4)[21].compareTo(spawn)
            for (verb in 120..123) use(1, verb)
            walk(spawn + 4 * side)
            repeat(read(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(spawn)
            for (verb in intArrayOf(163, 165, 165)) use(3, verb)
            check(rt.worldCraft(0, 1))
            val timber = read(1)[8]
            use(5, 212)
            use(5, 213)
            check(read(1)[8] == timber - 1 && read(5)[21] == 1)
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock[3] == 0)
            return checkNotNull(rt.worldEncode())
        }

        private fun wild() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, WILD, it) == 0 && it[0] == WILD)
        }

        private fun act(verb: Int, aim: Int): Boolean {
            val page = wild()
            val result = rt.waterRoad(sid, page[10], verb, aim, reply)
            check(result in 0..1)
            return result == 1
        }

        private fun scene(): IntArray {
            val p = IntArray(640)
            val used = rt.readLeviathanFrame(p)
            check(used in 8..640 && p[0] == 0x4c455631)
            check(p[1] in 0..64 && p[2] in 0..16 && p[3] in 0..32)
            check(used == 8 + p[1] * 6 + p[2] * 3 + p[3] * 4)
            return p.copyOf(used)
        }

        private fun counter(p: IntArray) = p[5] ushr 8 and 255
        private fun recovery(p: IntArray) = p[5] ushr 16 and 255
        private fun vector(x: Int, y: Int) = (x shl 16) or (y and 65535)

        private fun patrol(bytes: ByteArray, guard: Boolean, withdraw: Int) {
            open(bytes)
            check(act(STRIKE, vector(0, -100)))
            var pressed = false
            repeat(65) {
                step()
                if (guard && !pressed) {
                    val p = scene()
                    for (i in 8 until 8 + p[1] * 6 step 6) {
                        if ((p[i] ushr 16 and 255) != 1) continue
                        val dx = p[i+1] / 64.0 - pose[0]
                        val dy = p[i+2] / 64.0 - pose[1]
                        if (hypot(dx, dy) <= 1.04) {
                            check(act(GUARD, 0))
                            pressed = true
                            break
                        }
                    }
                }
            }
            val parry = scene()
            check(pressed == guard && (parry[7] > 0) == guard)
            check(counter(parry) == if (guard) 90 else 0)
            repeat(withdraw) { step(-1.0) }
            check(grounded())
        }

        // LEV1 reports the patrol in sixty-fourths. Aim from the player's
        // actual position, never from a stored world coordinate.
        private fun point(p: IntArray): Pair<Int, Double> {
            check(p[3] == 2)
            val i = 8 + p[1] * 6 + p[2] * 3
            val dx = p[i+1] / 64.0 - pose[0]
            val dy = p[i+2] / 64.0 - pose[1]
            val distance = hypot(dx, dy)
            check(distance > 0.0)
            return vector((dx / distance * 100).roundToInt(), (dy / distance * 100).roundToInt()) to distance
        }

        fun riposte(bytes: ByteArray) {
            patrol(bytes, true, 25)
            val before = scene()
            val (aim, distance) = point(before)
            check(distance in 5.5..<5.6)
            check(before[1] == 0 && before[2] == 0 && counter(before) == 65 && recovery(before) == 0)
            val field = wild()
            val ready = checkNotNull(LeviathanScene.decode(before, before.size, field))
            check(act(STRIKE, aim))
            val after = scene()
            check(after[6] == before[6] + 1 && after[7] == before[7] && after[3] == 1)
            check(before.slice(12..15) == after.slice(8..11))
            check(counter(after) == 0 && recovery(after) == 10)

            // Use the same field page on either side of this one command.
            // No simulation tick, preview actor or forged contact in between.
            val impact = checkNotNull(LeviathanScene.decode(after, after.size, field))
            val paid = checkNotNull(Longpoint.paid(sid, meta[0], meta[1], ready, impact))
            check(paid.current(sid, meta[0], meta[1], impact))
            val heroX = pose[0]
            val hunter = checkNotNull(ready.patrol(0))
            check(hunter.x > heroX && !paid.facing(heroX, true)) // turned back after retreating west
            val gear = read(5)
            val body = read(96)
            val kit = RootsPanel(5, gear, IntArray(0), IntArray(0), worn = gear[17],
                riding = body[16] == 1, crouched = body[16] == 2,
                guarding = body[17], hooked = body[20] == 1)
            val spear = kit.worn.hasKit(1) && !kit.dead && !kit.riding && !kit.crouched &&
                !kit.hooked && kit.guarding == 0
            val base = TrailPose.choose(kit, grounded(), false, false, meta[0], true, impact, field)
            check(Longpoint.stance(base, spear, false, grounded(), true, impact, paid) == TrailPose.FLECHE)
            val pulse = LumenQuadBatch(16, 2)
            paid.mark(pulse, 320f, 240f, heroX, pose[1], 28f, impact.recovery)
            check(pulse.count == 14 && pulse.dropped == 0)
            val center = (pulse.floats[0] + pulse.floats[2]) / 2
            check(abs(center - (320 + (hunter.x - heroX) * 28)) < .001)
            check(!act(STRIKE, aim) && scene().contentEquals(after))
        }

        fun miss(bytes: ByteArray, trial: Miss) {
            patrol(bytes, trial != Miss.UNGUARDED, if (trial == Miss.DISTANT) 35 else 25)
            if (trial == Miss.WALL) {
                val x = floor(pose[0]).toInt() + 2
                val y = floor(pose[1]).toInt()
                check(rt.worldPlace(sid, meta[0], x, y, 2) == 0)
            } else if (trial == Miss.AIRBORNE) {
                step(jump = true)
                check(!grounded())
            }
            val before = scene()
            val (direct, distance) = point(before)
            check(distance > 5.0 && (distance > 6.25) == (trial == Miss.DISTANT)) { "$trial at $distance" }
            val aim = when (trial) {
                Miss.WIDE -> vector(96, 28)
                Miss.DISTANT -> {
                    // Clear the nearer hunter while keeping the farther
                    // hunter inside the spear's narrow aim cone.
                    val dx = before[9] / 64.0 - pose[0]
                    val dy = before[10] / 64.0 - pose[1]
                    check((dx * 99 - dy * 16) / (distance * hypot(99.0, 16.0)) > .98)
                    vector(99, -16)
                }
                else -> direct
            }
            // The swing itself is legal. A miss pays recovery without
            // removing a hunter or spending a counter.
            check(act(STRIKE, aim))
            val after = scene()
            check(before[6] == after[6] && before[3] == after[3] && before[7] == after[7]) { "$trial hit" }
            check(before.takeLast(8) == after.takeLast(8)) { "$trial changed the patrol" }
            check(counter(before) == counter(after) && recovery(after) == 10)
        }

        fun priority(bytes: ByteArray) {
            patrol(bytes, true, 33)
            val before = scene()
            check(point(before).second in 6.0..<6.25)
            check(before[1] == 0 && before[2] == 0 && counter(before) > 0)
            val ready = checkNotNull(rt.worldEncode())
            check(act(STRIKE, vector(99, 15)))
            val after = scene()
            check(after[6] == before[6] + 1 && after[3] == 1 && counter(after) == 0)
            check(before.slice(8..11) == after.slice(8..11))
            open(ready)
            check(read(5)[21] == 1 && counter(scene()) == 0)
        }
    }
}
