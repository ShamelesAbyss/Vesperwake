// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Replay Longpoint's earned spear against the real pair of incoming bolts.
 * No patrol, immunity or receipt is injected. */
internal object SlipwakeJourney {
    private enum class Trial(val side: Int = 1, val launch: Int = 64, val delay: Int = 7,
                             val paid: Boolean = false) {
        RIGHT(paid = true), LEFT(side = -1, paid = true),
        EARLY(launch = 58), NATURAL_CRIT(side = -1, launch = 58),
        PROTECTED(delay = 6), LATE(delay = 11), OBLIQUE, REVERSE
    }

    fun verify(rt: EidolithNativeRuntime, spear: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val words = IntArray(640)
        val reply = IntArray(28)
        val flash = LumenQuadBatch(12, 2)
        var sid = 0L
        fun page(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun field() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[14] == 0)
        }
        fun act(verb: Int, aim: Int) = rt.waterRoad(sid, field()[10], verb, aim, reply)
        fun step() = check(rt.worldStepTick(0.0, false, pose, meta) >= 0)
        fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), field()))
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(stock[2] == 2 && stock[3] == 0 && page(1)[8] == 10)
            val gear = page(5)
            check(gear[17] == 1 && gear[21] == 1 && gear[7] == 100 && page(96)[25] == 0)
        }
        fun body(): RootsPanel {
            val gear = page(5)
            val a = page(96)
            check(gear[7] == 100 && a[26] == 0 && a[27] == 0)
            return RootsPanel(0, gear, IntArray(0), IntArray(0), worn = gear[17],
                riding = a[16] == 1, crouched = a[16] == 2, guarding = a[17], hooked = a[20] == 1,
                castX = a[25], castY = a[26], castWord = a[27])
        }
        fun base(kit: RootsPanel, scene: LeviathanScene, moving: Boolean): TrailPose {
            check(meta[2] and 1L != 0L)
            return TrailPose.choose(kit, true, false, moving, meta[0], true, scene, field())
        }

        for (trial in Trial.entries) {
            open(spear)
            val side = trial.side
            val lead = if (side > 0) 0 else 1
            val start = meta[0]
            check(act(258, 65536 - 100) == 1) // Wake both hunters with an upward miss.
            repeat(trial.launch) { step() }
            val origin = pose[0]
            check(act(267, side) == 1 && act(267, -side) == 0)
            for (age in 0..trial.delay) {
                if (age > 0) step()
                val scene = live()
                check(scene.recovery == 0 && scene.contacts == 0 && scene.blocks == 0 && scene.riposte == 0)
                check(scene.evadeRest == 48 - age && scene.evading == (age <= 6))
                check(scene.evadeDirection == if (age <= 10) side else 0)
                val kit = body()
                val plain = base(kit, scene, age in 1..10)
                check(Slipwake.thrust(plain, kit, scene, true) == plain)
                val travel = Slipwake.travel(plain, kit, scene, true)
                check(kit.castX == 0 && travel.slipStep == if (age <= 10) age else -1)
                if (trial.paid && age <= 2) {
                    // Follow the same hostile shot across the moving body while protected.
                    check(words[1] == 2 && words[2] == 0 && words[3] == 2)
                    val shot = 8 + lead * 6
                    check(words[shot] ushr 16 == 1 && words[shot + 3] * side < 0)
                    check(((words[shot + 1] / 64.0 - pose[0]) * side > 0) == (age < 2))
                }
            }
            val before = live()
            check(words[1] == 2 && words[2] == 0 && words[3] == 2)
            val bolts = words.slice(8..19)
            val flank = if (lead == 0) 24..27 else 20..23
            val other = words.slice(flank)
            check(checkNotNull(before.patrol(lead)).hp == 40 && checkNotNull(before.patrol(1 - lead)).hp == 40)
            val travel = when (trial.delay) {
                6 -> 1.50
                7 -> 1.68
                else -> 2.10
            }
            check(meta[0] == start + trial.launch + trial.delay && abs((pose[0] - origin) * side - travel) < .001)
            val aim = when (trial) {
                Trial.OBLIQUE -> (100 shl 16) or (-20 and 65535)
                Trial.REVERSE -> -100 shl 16
                else -> side * 100 shl 16
            }
            check(act(258, aim) == 1)
            val impact = live()
            check(impact.contacts == if (trial == Trial.REVERSE) 0 else 1) { "Slipwake $trial contacts=${impact.contacts}" }
            // An unrelated critical roll can leave exactly the same HP. It
            // must never authorize any phase of the paid thrust or its flash.
            val hp = when {
                trial.paid || trial == Trial.NATURAL_CRIT -> 4
                trial == Trial.REVERSE -> 40
                else -> 20
            }
            check(words[1] == 2 && words[2] == 0 && words[3] == 2)
            check(checkNotNull(impact.patrol(lead)).hp == hp && words.slice(flank) == other && words.slice(8..19) == bolts)
            check(act(258, aim) == 0)
            val save = if (trial.paid) checkNotNull(rt.worldEncode()) else null
            for (age in 0..10) {
                val oldX = pose[0]
                if (age > 0) step()
                val scene = live()
                val left = 10 - age
                check(scene.contacts == impact.contacts && scene.blocks == 0 && scene.riposte == 0)
                check(scene.recovery == left && scene.evadeRest == 48 - trial.delay - age)
                val kit = body()
                val paid = trial.paid && left > 0
                check(kit.castX == if (paid) side * (800 + left) else 0) {
                    "Slipwake $trial age=$age receipt=${kit.castX}"
                }
                // At impact the Hero is still skidding. The thrust must take over
                // immediately and survive the direction clearing four ticks later.
                val plain = base(kit, scene, pose[0] != oldX)
                val thrust = Slipwake.thrust(plain, kit, scene, true)
                check(Slipwake.travel(thrust, kit, scene, true) == thrust)
                check(thrust == when {
                    !paid -> plain
                    left >= 9 -> TrailPose.FLECHE
                    left >= 7 -> TrailPose.EXTEND
                    left >= 4 -> TrailPose.DRAW_BACK
                    else -> TrailPose.GATHER
                }) { "Slipwake $trial age=$age pose=$thrust" }
                flash.clear()
                if (thrust != plain) Slipwake.flash(flash, thrust, scene, 64f, 64f, 32f, kit.castX < 0)
                check(flash.count == (if (paid && left >= 5) 10 else 0) && flash.dropped == 0)
            }
            if (save != null) {
                open(save)
                check(save.contentEquals(rt.worldEncode()))
                check(rt.readLeviathanFrame(words) == 8 && words[1] == 0 && words[3] == 0 && words[5] ushr 8 == 0)
            }
        }
        return "SLIPWAKE_JNI_PASS seed=142 side=810,-810 dodge=64 crossing=2 stab=7 hit=40,4 " +
            "hp=100 recovery=10 travel=11 thrust=4 flash=10 negatives=6 reopen=2"
    }
}
