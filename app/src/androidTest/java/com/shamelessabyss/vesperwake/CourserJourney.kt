// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs
import kotlin.math.roundToInt

/** From Bridle's west ledge, harvest and forge a spear. Each trial opens
 * the same paid save and advances a live two-hunter patrol. */
internal object CourserJourney {
    private const val UP = 65536 - 100

    private enum class Trial(val breaks: Boolean = false) {
        EAST(true), WEST(true), LEAP(true), DISMOUNT(true),
        HALT, SINGLE, SLOW, TILT, REVERSE, GAP, AIR, LATE, FOOT
    }

    fun verify(runner: Instrumentation, ledge: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            var sid = 0L
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val reply = IntArray(28)
            val words = IntArray(640)
            fun page(n: Int) = IntArray(28).also {
                val code = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, code, it) == 0)
                if (n == 0) check(it[0] == code && it[14] == 0)
            }
            fun use(n: Int, verb: Int) {
                val p = page(n)
                check(verb in p.slice(3..6) && rt.waterRoad(sid, p[1], verb, 0, reply) == 1) {
                    "Not offered: $verb on ${p.contentToString()}"
                }
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(700) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    val before = pose[0]
                    val axis = (dx / .11).coerceIn(-1.0, 1.0)
                    step(axis)
                    if (abs(dx) >= .01 && grounded() && abs(before - pose[0]) < .001) step(axis, true)
                }
                error("Courser approach to $column blocked at ${pose.contentToString()}")
            }
            fun inventory() = check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                inventory()
            }
            fun saddle() = rt.waterRoad(sid, page(0)[10], 260, 0, reply)
            fun thrust(aim: Int) = rt.waterRoad(sid, page(0)[10], 258, aim, reply)
            fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), page(0)))
            fun cold(bytes: ByteArray) {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                check(page(96).let { it[23] == 1 && it[16] == 0 && it[25] == 0 })
                check(rt.readLeviathanFrame(words) == 8 && words[1] == 0 && words[3] == 0)
            }

            open(ledge)
            check(page(96)[23] == 1 && page(96)[16] == 0)
            walk(52)
            for (verb in 120..123) use(1, verb)
            walk(48)
            repeat(page(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            var n = 0
            do {
                step()
                val result = rt.worldWorkMine(sid, meta[0], 47, 2)
                check(result == 2 || result == 3)
                check(++n <= 64)
            } while (result == 2)
            walk(52)
            inventory()
            check(stock.contentEquals(intArrayOf(0, 3, 0, 1, 0, 0)) && page(5)[8] == 12)
            use(5, 212)
            use(5, 213)
            inventory()
            check(stock.contentEquals(intArrayOf(0, 3, 0, 0, 0, 0)) && page(5)[8] == 11)
            val paid = stock.copyOf()
            val ready = save()
            cold(ready)
            val batch = LumenQuadBatch(96, 4)
            fun visual(scene: LeviathanScene, expected: Int, broken: Boolean, age: Int) {
                val p = page(96)
                val gear = page(5)
                check(gear[17].hasKit(1) && gear[21] == 1)
                val kit = RootsPanel(5, gear, IntArray(0), IntArray(0), worn = gear[17],
                    riding = p[16] == 1, guarding = p[17], hooked = p[20] == 1, hasStag = p[23] == 1,
                    castX = p[25], castY = p[26], castWord = p[27])
                val receipt = Courser.read(kit, scene.recovery, true)
                check(receipt == expected && Courser.read(kit, scene.recovery, false) == 0)
                check(Courser.read(kit, scene.recovery + 1, true) == 0)
                if (receipt == 0) return
                check(Courser.broke(receipt) == broken)
                val rider = Courser.pose(receipt)
                check(rider.courser && rider.chargeStep == age / 2 && rider.slot == 294 + age / 2)
                val left = receipt < 0
                batch.clear()
                check(kit.outfit(batch, 320f, 180f, 32f, left, 0, false, page(0), true, rider))
                val weapon = batch.count
                check(weapon > 0 && (batch.floats[4] > batch.floats[6]) == left)
                if (broken) Courser.flare(batch, rider, 320f, 180f, 32f, left)
                check(batch.count - weapon == if (broken && age < 6) 12 else 0)
                check(batch.dropped == 0 && batch.criticalDrops == 0)
            }

            lateinit var midCharge: ByteArray
            for (trial in Trial.entries) {
                open(ready)
                val side = if (trial == Trial.WEST) -1 else 1
                val slot = if (side == 1) 0 else 1
                val foot = trial == Trial.FOOT
                val late = trial == Trial.LATE
                if (!foot) check(saddle() == 1)
                check(thrust(UP) == 1)
                // The stop and single-stride controls reach the exact same
                // position at t20 as the uninterrupted gallop.
                repeat(when (trial) {
                    Trial.HALT -> 8
                    Trial.SINGLE -> 9
                    Trial.LATE -> 25
                    else -> 10
                }) { step() }
                repeat(10) {
                    if (trial == Trial.SINGLE && it == 9) step()
                    step(if (trial == Trial.SLOW) .7 else side.toDouble(), trial == Trial.AIR && it == 9)
                }
                if (trial == Trial.HALT) repeat(2) { step() }
                if (trial == Trial.GAP) check(rt.worldWorkMine(sid, meta[0], 55, 2) == 3)
                check(grounded() == (trial != Trial.AIR))
                if (!foot && trial != Trial.SLOW) check(abs(pose[0] - (52.5 + 1.55 * side)) < 1e-8)
                val before = live()
                val warned = checkNotNull(before.patrol(slot))
                check(warned.hp == 40 && warned.state == if (late) 8 else 7)
                if (trial.breaks) {
                    check((warned.x * 64).roundToInt() == if (side > 0) 3599 else 3121)
                    check((warned.y * 64).roundToInt() == 90)
                }
                check(before.contacts == 0 && before.recovery == 0 && page(96)[25] == 0)
                check(words[1] == if (late) 2 else 0)
                val projectiles = words.copyOfRange(8, 8 + words[1] * 6)
                val aim = ((if (trial == Trial.REVERSE) -side else side) * 100 shl 16) or
                    (if (trial == Trial.TILT) 30 else 6)
                check(thrust(aim) == 1 && thrust(aim) == 0)
                if (trial == Trial.WEST) midCharge = save()
                for (age in 0..10) {
                    if (age > 0) step(jump = trial == Trial.LEAP && age == 4)
                    if (age == 3 && trial == Trial.DISMOUNT) check(saddle() == 1)
                    val scene = live()
                    val hunter = checkNotNull(scene.patrol(slot))
                    val other = checkNotNull(scene.patrol(1 - slot))
                    val rest = 10 - age
                    val miss = trial == Trial.REVERSE
                    check(scene.recovery == rest && scene.riposte == 0 && scene.blocks == 0)
                    check(scene.contacts == if (miss) 0 else 1)
                    check(other.hp == 40 && hunter.hp == (if (miss) 40 else if (foot) 20 else 17))
                    if (age == 0) {
                        check(projectiles.contentEquals(words.copyOfRange(8, 8 + words[1] * 6)))
                        check(hunter.state == (if (trial.breaks || foot) 9 else if (late) 8 else 7))
                    }
                    // The Foot case retains its own Shorthaft. A broken
                    // lane or a shot already fired only shows a level swing.
                    val signal = when {
                        rest == 0 -> 0
                        trial == Trial.LEAP && age >= 4 || trial == Trial.DISMOUNT && age >= 3 -> 0
                        trial.breaks -> side * (1000 + rest)
                        trial == Trial.GAP || late -> 1020 + rest
                        else -> 0
                    }
                    check(page(96).slice(25..27) == listOf(if (foot) rest else signal, 0, 0)) {
                        "Courser $trial +$age expected $signal"
                    }
                    visual(scene, signal, trial.breaks, age)
                    if (trial.breaks || foot) {
                        check(words[1] == 0 && hunter.state == 9)
                    } else if (age == 10) {
                        check(words[1] == (if (late) 2 else 1) && words[8] ushr 16 == 1)
                    }
                }
            }
            // Keep the paid equipment and Marsh Seal, never a pending
            // attack, temporary saddle or interrupted patrol.
            cold(midCharge)
            check(paid.contentEquals(stock) && page(5).let { it[8] == 11 && it[21] == 1 })
            check(page(0)[12] == 1 && saddle() == 1)
            repeat(11) {
                step()
                check(page(96)[25] == 0)
                // A fully quiet LEV1 packet has no scene to decode.
                check(rt.readLeviathanFrame(words) == 8 && words[0] == 0x4c455631)
                check(words[1] == 0 && words[2] == 0 && words[3] == 0 && words[5] ushr 8 == 0)
            }
            return "COURSER_JNI_PASS seed=142 spear=1 wood=12,11 stone=1,0 warning=20 hp=40,17 " +
                "recoil=10 sides=1010,-1010 swing=1030 poses=5 controls=9 clears=2 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
