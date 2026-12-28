// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.roundToInt

/** Spend the same twelve quarry stones on a different expedition. No
 * hoist refund, free materials, summoned enemies or edited snapshots. */
internal object AnvilJourney {
    private const val UP = 65536 - 100
    private const val EAST = 100 shl 16
    private enum class Trial(val age: Int = 105, val aim: Int = EAST) {
        RIGHT, LEFT(aim = -EAST), EARLY(95), LATE(125), GAP, JUMP, PLAIN, MISS(aim = UP)
    }

    fun verify(rt: EidolithNativeRuntime, quarry: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val reply = IntArray(28)
        val reader = LeviathanReader()
        var sid = 0L
        fun snapshot() = check(rt.worldReadSnapshot(pose, stock, meta) == 0)
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            snapshot()
        }
        fun step(axis: Double = 0.0, jump: Boolean = false) =
            check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
        fun grounded() = meta[2] and 1L != 0L
        fun page(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun craft(n: Int, verb: Int) {
            val view = page(n)
            if (n == 5) check((3..6).any { view[it] == verb })
            check(rt.waterRoad(sid, view[1], verb, 0, reply) == 1)
        }
        fun climb(row: Int) {
            step()
            step(jump = true)
            repeat(15) {
                step()
                if (pose[1] + .72 < row) {
                    check(rt.worldPlace(sid, meta[0], 42, row, 3) == 0)
                    repeat(120) {
                        step()
                        if (grounded()) {
                            check((pose[1] + .72).roundToInt() == row)
                            return
                        }
                    }
                    error("No landing on the quarry step at $row")
                }
            }
            error("No room for the quarry step at $row")
        }
        open(quarry)
        check(page(1)[8] == 12 && stock[3] == 12)
        craft(7, 241)
        craft(5, 212)
        craft(7, 245)
        craft(5, 212)
        craft(5, 213)
        snapshot()
        val worn = page(5)[17]
        check(page(1)[8] == 8 && stock[3] == 8 && page(5)[21] == 16 && worn.hasKit(16))
        for (row in intArrayOf(15, 13, 11, 9, 7, 5, 3, 2)) climb(row)
        for (i in 1..160) {
            if (abs(52.5 - pose[0]) < .05 && grounded()) break
            step(((52.5 - pose[0]) / .11).coerceIn(-1.0, 1.0))
        }
        snapshot()
        check(stock[3] == 0 && pose[0] == 52.5 && (pose[1] + .72).roundToInt() == 2)
        val earned = checkNotNull(rt.worldEncode())

        fun wild() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[14] == 0)
        }
        fun act(verb: Int, aim: Int) = rt.waterRoad(sid, wild()[10], verb, aim, reply)
        fun live(): LeviathanScene {
            val trail = IntArray(28)
            check(rt.waterRoad(sid, 0, 0, 0, trail) == 0)
            return checkNotNull(reader.read(rt, sid, WaterRoad(trail, sid, wild())))
        }
        fun frame() = IntArray(640).also {
            check(rt.readLeviathanFrame(it) == 8 + 6 * it[1] + 3 * it[2] + 4 * it[3])
            check(it[0] == 0x4c455631)
        }
        val wave = LumenQuadBatch(14)
        fun paint(stroke: AnvilStroke, field: LeviathanScene, reserve: Int = 0) {
            wave.clear()
            wave.holdForLater(reserve)
            stroke.wave(wave, 320f, 180f, pose[0], pose[1], 32f, field.recovery)
            check(wave.dropped == 0)
        }

        for (trial in Trial.entries) {
            open(earned)
            check(act(258, UP) == 1)
            for (age in 1..trial.age) {
                step(jump = trial == Trial.JUMP && age == trial.age)
                if (age == 64 && trial != Trial.PLAIN) check(act(262, 0) == 1)
                if (age == 65) check(live().riposte == if (trial == Trial.PLAIN) 0 else 90)
            }
            if (trial == Trial.GAP) {
                check(rt.worldWorkMine(sid, meta[0], 51, 2) == 3)
                snapshot()
                check(rt.worldTile(51, 2) == 0)
            }
            val before = live()
            val bolts = frame()
            val flank = checkNotNull(before.patrol(if (trial == Trial.LEFT) 0 else 1))
            val stopped = trial == Trial.RIGHT || trial == Trial.LEFT
            val miss = trial == Trial.MISS
            check(flank.count == 2 && (flank.state == 7) == (trial.age == 105))
            check(bolts[1] == if (trial == Trial.LATE) 2 else 0)
            if (stopped) check(before.riposte == 50)
            check(act(258, trial.aim) == 1)
            val after = live()
            val landed = frame()
            val stroke = checkNotNull(AnvilStroke.read(
                sid, meta[0], meta[1], pose[0], pose[1], trial.aim, before, after
            ))
            check(stroke.stoppedFlank == stopped && stroke.left == if (miss) null else trial.aim < 0)
            check(after.contacts == before.contacts + if (miss) 0 else 1)
            check(after.riposte == if (miss) 50 else 0)
            val other = checkNotNull(after.patrol(if (miss) 1 else 0))
            check(other.count == if (miss) 2 else 1)
            check(other.x == flank.x && other.y == flank.y && other.hp == flank.hp &&
                other.species == flank.species && other.state == if (stopped) 9 else flank.state)
            check(landed[1] == bolts[1] && (8 until 8 + 6 * bolts[1]).all { landed[it] == bolts[it] })
            check(act(258, trial.aim) == 0 && frame().contentEquals(landed))
            val start = meta[0]
            val epoch = meta[1]
            check(stroke.current(sid, start, epoch, after, worn))
            check(!stroke.current(sid + 1, start, epoch, after, worn))
            check(!stroke.current(sid, start, epoch + 1, after, worn))
            check(!stroke.current(sid, start, epoch, after, 0))
            paint(stroke, after)
            check(wave.count == if (stopped) 2 else 0)
            if (stopped) {
                check(AnvilStroke.stance(TrailPose.LUNGE, true, after, stroke) == TrailPose.ANVIL_CHOP)
                for (age in 1..20) {
                    step()
                    val field = live()
                    check(stroke.current(sid, meta[0], meta[1], field, worn) == (age < 20))
                    if (age == 6) {
                        // The wave reaches the untouched hunter, not the fallen one.
                        paint(stroke, field)
                        check(wave.count == 14)
                        val tip = (wave.floats[12 * 16] + wave.floats[12 * 16 + 2]) / 2
                        check(abs(tip - (320 + (flank.x - pose[0]) * 32)) < .01)
                        paint(stroke, field, reserve = 1)
                        check(wave.count == 0)
                    }
                }
                repeat(138 - trial.age - 20) { step() }
                check(page(5)[7] == 100)
                open(checkNotNull(rt.worldEncode()))
                check(page(5)[21] == 16 && frame().let { it[3] == 0 && it[5] ushr 8 and 65535 == 0 })
            } else if (trial == Trial.EARLY || trial == Trial.LATE) {
                repeat(138 - trial.age) { step() }
                check(page(5)[7] == 98)
            }
        }
        return "ANVIL_JNI_PASS seed=142 maul=16 stone=12,8,0 strike=105 east=1 west=1 " +
            "recovery=20 gap=0 early=95 late=125 hp=100,98 reopen=2"
    }
}
