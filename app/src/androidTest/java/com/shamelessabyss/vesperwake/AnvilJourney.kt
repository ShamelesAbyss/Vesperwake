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
    private enum class Heel(val age: Int = 105, val aim: Int = 100, val eligible: Boolean = false) {
        DOWN(eligible = true), WEST_EDGE(105, (-14 shl 16) or 100, true), EAST_EDGE(105, (14 shl 16) or 100, true),
        EARLY(95), LATE(125), WEST_GAP, EAST_GAP, JUMP, PLAIN, MISS(aim = UP), TILT(aim = (15 shl 16) or 100)
    }

    fun verify(rt: EidolithNativeRuntime, quarry: ByteArray, runner: android.app.Instrumentation): String {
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
        // Replay the paid Maul climb's save. A floor strike trades the
        // counter for space, so both hunters must leave with their HP.
        fun heelstrike(trial: Heel) {
            open(earned)
            val inventory = stock.copyOf()
            check(act(258, UP) == 1)
            for (age in 1..trial.age) {
                step(jump = trial == Heel.JUMP && age == trial.age)
                if (age == 64 && trial != Heel.PLAIN) check(act(262, 0) == 1)
                if (age == 65) check(live().riposte == if (trial == Heel.PLAIN) 0 else 90)
            }
            if (trial == Heel.WEST_GAP || trial == Heel.EAST_GAP) {
                val gap = if (trial == Heel.WEST_GAP) 51 else 53
                check(rt.worldWorkMine(sid, meta[0], gap, 2) == 3)
                snapshot()
                check(rt.worldTile(gap, 2) == 0)
            }
            val before = live()
            val prior = frame()
            val start = meta[0]
            val epoch = meta[1]
            check(before.recovery == 0 && prior[2] == 0 && prior[3] == 2)
            check(before.blocks == if (trial == Heel.PLAIN) 0 else 2)
            check(prior[1] == if (trial == Heel.LATE) 2 else 0)
            check(page(96).slice(25..27) == listOf(0, 0, 0))
            check(act(258, trial.aim) == 1)
            val hit = live()
            val impact = frame()
            val stroke = checkNotNull(AnvilStroke.read(
                sid, start, epoch, pose[0], pose[1], trial.aim, before, hit
            ))
            check(stroke.heelstrike == trial.eligible) { "Unexpected floor receipt for $trial" }
            check(stroke.left == if ((trial.aim shr 16) == 0) null else trial.aim < 0)
            // LEV1 counts earlier reflected projectiles as well. This
            // command must contribute zero contacts of its own.
            check(hit.contacts == before.contacts && hit.blocks == before.blocks && hit.recovery == 20)
            check(act(258, EAST) == 0 && impact.contentEquals(frame()))
            if (!trial.eligible) {
                // A blocked side cannot cancel even one warning or erase
                // either committed bolt. The missed swing still recovers.
                check(hit.riposte == before.riposte && (1..3).all { prior[it] == impact[it] })
                check((6 until prior.size).all { prior[it] == impact[it] }) { "Altered patrol on $trial" }
                check(page(96).slice(25..27) == listOf(0, 0, 0))
                paint(stroke, hit)
                check(wave.count == 0)
                return
            }
            check(grounded() && before.riposte == 50 && hit.riposte == 0)
            check(!stroke.current(sid + 1, start, epoch, hit, worn))
            check(!stroke.current(sid, start, epoch + 1, hit, worn))
            check(!stroke.current(sid, start - 1, epoch, hit, worn))
            check(!stroke.current(sid, start, epoch, hit, 0))
            check(!stroke.current(sid, start, epoch, before, worn))
            val saved = checkNotNull(rt.worldEncode())
            for (age in 0..20) {
                if (age > 0) step()
                val field = live()
                val body = page(96)
                check(meta[0] == start + age && field.recovery == 20 - age && field.riposte == 0)
                check(field.contacts == before.contacts && field.blocks == before.blocks && frame()[1] == 0)
                check(body[25] == (if (age == 20) 0 else 720 - age) && body[26] == 0 && body[27] == 0)
                check(stroke.current(sid, meta[0], meta[1], field, worn) == (age < 20))
                val expected = when (age) {
                    in 0..2 -> TrailPose.ANVIL_CRUSH
                    in 3..10 -> TrailPose.MAUL_DRAG
                    in 11..15 -> TrailPose.ANVIL_RELEASE
                    in 16..19 -> TrailPose.MAUL_RETURN
                    else -> TrailPose.LUNGE
                }
                check(AnvilStroke.stance(TrailPose.LUNGE, true, field, stroke) == expected)
                for (i in 0..1) {
                    val hunter = checkNotNull(before.patrol(i))
                    val now = checkNotNull(field.patrol(i))
                    check(hunter.hostile && hunter.state == 7 && now.hp == hunter.hp &&
                        now.species == hunter.species && now.y == hunter.y)
                    if (age == 0) check(now.state == 9 && now.x == hunter.x)
                    if (age == 10) {
                        val side = if (i == 0) 1 else -1
                        check((hunter.x - pose[0]) * side > 0)
                        check(((now.x - hunter.x) * 64 * side).roundToInt() in 1..65)
                    }
                }
                paint(stroke, field)
                if (age == 6) {
                    check(wave.count == 14)
                    // After recoil begins each tip must still end directly
                    // beneath the warning it broke at the moment of impact.
                    val centers = (0 until wave.count).map { (wave.floats[16 * it] + wave.floats[16 * it + 2]) / 2 }
                    check(centers.count { it < 320f } == 7 && centers.count { it > 320f } == 7)
                    for (i in 0..1) {
                        val tip = 320 + (checkNotNull(before.patrol(i)).x - pose[0]) * 32
                        check(centers.any { abs(it - tip) < .01 })
                    }
                    paint(stroke, field, reserve = 1)
                    check(wave.count == 0)
                }
                if (field.recovery <= 6) check(wave.count == 0)
            }
            check(page(5)[7] == 100)
            open(saved)
            check(stock.contentEquals(inventory) && page(5)[21] == 16)
            check(page(96).slice(25..27) == listOf(0, 0, 0))
            check(frame().let { it[3] == 0 && it[5] ushr 8 and 65535 == 0 })
            check(!stroke.current(sid, start, epoch, hit, worn))
        }
        for (trial in Heel.entries) heelstrike(trial)
        val vault=BellvaultJourney.verify(runner,earned)
        return vault+"\nANVIL_JNI_PASS seed=142 maul=16 stone=12,8,0 strike=105 east=1 west=1 " +
            "recovery=20 gap=0 early=95 late=125 hp=100,98 reopen=2\n" +
            "HEELSTRIKE_JNI_PASS seed=142 strike=105 counter=50,0 hunters=2 contacts=0 " +
            "recovery=20 wave=14 gaps=2 late_bolts=2 reopen=3"
    }
}
