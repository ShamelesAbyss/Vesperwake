// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Earn a bow and six shafts, turn against the last step, then reopen the
 * exact release tick in a new native runtime. Never touches a player slot. */
internal object FletchingJourney {
    fun verify(runner: Instrumentation, checkpoint: ((ByteArray) -> Unit)? = null): String {
        var rt = EidolithNativeRuntime()
        val atForge: ByteArray
        val receipt = try {
            check(rt.start())
            val id = 0x2323232323232323L
            var sid = rt.worldDecode(checkNotNull(rt.forgeCreate(142, UUID(id, id), 0, 1, null, IntArray(24))))
            check(sid > 0)
            val pos = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val out = IntArray(28)
            val scene = IntArray(640)

            fun step(axis: Double = 0.0) {
                check(rt.worldStepTick(axis, false, pos, meta) >= 0)
            }
            fun walk(column: Int) {
                repeat(256) {
                    val dx = column + .5 - pos[0]
                    if (abs(dx) < .05 && meta[2] and 1L != 0L) return
                    step((dx / .11).coerceIn(-1.0, 1.0))
                }
                error("Bow approach blocked before $column")
            }
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun use(n: Int, verb: Int) {
                val p = page(n)
                check((3..6).any { p[it] == verb })
                check(rt.waterRoad(sid, p[1], verb, 0, out) == 1)
            }
            fun field() = IntArray(28).also {
                check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[0] == 0x574c4431 && it[14] == 0)
            }
            fun live(): LeviathanScene {
                val used = rt.readLeviathanFrame(scene)
                check(used >= 8 && scene[0] == 0x4c455631)
                return checkNotNull(LeviathanScene.decode(scene, used, field()))
            }

            fun recovery() = live().recovery

            // Use the same earned equipment on a second path from the forge.
            // Aim and guard follow live positions, including the incoming bolt.
            fun backdraw(atForge: ByteArray): String {
                sid = rt.worldDecode(atForge)
                check(sid > 0 && page(5)[18] == 6)
                fun incoming(): Boolean = (8 until 8 + scene[1] * 6 step 6).any { i ->
                    scene[i] ushr 16 and 255 == 1 &&
                        hypot(scene[i+1] / 64.0 - pos[0], scene[i+2] / 64.0 - pos[1]) <= 1.04
                }
                check(rt.waterRoad(sid, field()[10], 258, 65536 - 100, out) == 1)
                var guarded = false
                repeat(65) {
                    step()
                    if (!guarded) {
                        live()
                        if (incoming()) {
                            check(rt.waterRoad(sid, field()[10], 262, 0, out) == 1)
                            guarded = true
                        }
                    }
                }
                check(guarded && live().riposte == 90 && page(5)[18] == 5)
                repeat(20) { step(-1.0) }
                val before = live()
                val hunter = checkNotNull(before.patrol(0))
                val dx = hunter.x - pos[0]
                val dy = hunter.y - pos[1]
                val distance = hypot(dx, dy)
                check(hunter.count == 2 && distance in 5.1..<5.2 && before.riposte == 70) {
                    "Backdraw setup x=${pos[0]} y=${pos[1]} post=${hunter.x},${hunter.y} tick=${meta[0]} distance=$distance hunters=${hunter.count} window=${before.riposte}"
                }
                val aim = ((dx * 100 / distance).roundToInt() shl 16) or
                    ((dy * 100 / distance).roundToInt() and 65535)
                check(rt.waterRoad(sid, field()[10], 258, aim, out) == 1)
                check(live().riposte == 70 && recovery() == 11 && page(5)[18] == 4)
                val hp = page(5)[7]
                for (tick in 1..114) {
                    step()
                    when (tick) {
                        12 -> check(live().riposte == 58 && live().contacts == before.contacts)
                        13 -> {
                            val hit = live()
                            check(hit.riposte == 0 && hit.contacts == before.contacts + 1)
                            check(hit.patrol(0)?.count == 1)
                        }
                        33, 113 -> {
                            live()
                            check(incoming() && page(5)[7] == hp) { "Missing patrol bolt at $tick" }
                        }
                        34 -> check(page(5)[7] == hp)
                        114 -> check(page(5)[7] == hp - 2)
                    }
                }
                return "BACKDRAW_JNI_PASS arrow=6,5,4 counter=90,70,0 impact=13 hp=$hp,$hp,${page(5)[7]}"
            }

            repeat(30) { step() }
            check(rt.worldReadSnapshot(pos, stock, meta) == 0 && stock.all { it == 0 })
            val spawn = floor(pos[0]).toInt()
            val side = page(4)[21].compareTo(spawn)
            for (verb in 120..123) use(1, verb)
            walk(spawn + 4 * side)
            repeat(page(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(spawn)
            step()
            check(rt.worldWorkMine(sid, meta[0], spawn - side, (pos[1] + .72).roundToInt()) == 3)
            check(rt.worldReadSnapshot(pos, stock, meta) == 0 && stock[1] == 1)
            val timber = page(1)[8]
            // Advance from the spear to Yew, craft, equip, then fletch wood.
            for (verb in intArrayOf(211, 212, 213, 211, 212)) use(5, verb)
            check(page(1)[8] == timber - 3)
            check(rt.worldReadSnapshot(pos, stock, meta) == 0 && stock[1] == 0)
            for (verb in intArrayOf(163, 165)) use(3, verb)
            atForge = checkNotNull(rt.worldEncode())
            checkpoint?.invoke(atForge.copyOf())
            walk(spawn - 1)
            val start = pos[0]
            walk(spawn)
            step()
            check(pos[0] > start && meta[2] and 1L != 0L)
            val kit = page(5)
            check(kit[21] == 2 && kit[22] == 3 && kit[18] == 6)
            val vector = (-60 shl 16) or (-80 and 65535)
            val tick = meta[0]
            check(rt.waterRoad(sid, field()[10], 258, vector, out) == 1)
            val loose = checkNotNull(Fletching.accepted(sid, tick, kit[17], vector))
            check(loose.left == true && loose.tilt == -1 && loose.weapon == 2 && loose.arrow == 3)
            check(recovery() == 11 && scene[1] == 1)
            check(scene[8] and 255 == 4 && scene[8] ushr 16 and 255 == 0)
            check(scene[11] < 0 && scene[12] < scene[11])
            // A fresh serial does not let a second shot bypass recoil.
            check(rt.waterRoad(sid, field()[10], 258, vector, out) == 0)
            check(page(5)[18] == 5 && recovery() == 11 && scene[1] == 1)
            val bytes = checkNotNull(rt.worldEncode())
            val poses = mutableSetOf<Int>()
            for (remaining in 11 downTo 1) {
                val actual = recovery()
                check(actual == remaining)
                val slot = checkNotNull(loose.pose(sid, meta[0], page(5)[17], actual)).slot
                check(slot in 66..71)
                poses.add(slot)
                step()
            }
            check(poses.size == 6 && recovery() == 0)
            check(loose.pose(sid, meta[0], page(5)[17], 0) == null)

            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            val saved = page(5)
            check(saved[17] == kit[17] && saved[18] == 5 && saved[21] == 2 && saved[22] == 3)
            check(rt.worldReadSnapshot(pos, stock, meta) == 0 && meta[0] == tick)
            check(rt.readLeviathanFrame(scene) == 8 && scene[0] == 0x4c455631)
            check(scene[1] == 0 && scene[5] ushr 16 and 255 == 0)
            "FLETCHING_JNI_PASS seed=142 left=1 high=1 arrow=6,5 recovery=11,0 poses=${poses.size} replay=0 cold=1 " +
                backdraw(atForge) + " " + FieldTiming.verify(rt, atForge)
        } finally {
            runner.runOnMainSync { rt.close() }
        }
        // The second expedition inherits the earned equipment, never the patrol.
        return receipt + " " + HollowSunJourney.verify(runner, atForge) + "\n" +
            SkirlJourney.verify(runner, atForge)
    }
}
