// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Drop through the western basin with the lamp earned on the descent.
 * Recreate the runtime from in-memory bytes. Never touch a player's slot. */
internal object HollowSunJourney {
    fun verify(
        runner: Instrumentation, bow: ByteArray? = null, checkpoint: ((ByteArray) -> Unit)? = null
    ): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x2323232323232323L
            var sid = rt.worldDecode(bow ?: checkNotNull(rt.forgeCreate(142, UUID(id, id), 0, 1, null, IntArray(24))))
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            fun step(axis: Double = 0.0, jump: Boolean = false) {
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            }
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(x: Int, uphill: Boolean = false) {
                repeat(600) {
                    val dx = x + .5 - pose[0]
                    if (grounded() && abs(dx) < .02) return
                    step((dx / .11).coerceIn(-1.0, 1.0), uphill && abs(dx) > 1.2 && grounded())
                }
                error("Hollow Sun could not reach $x")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Hollow Sun cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Hollow Sun cut did not finish at $x,$y")
            }
            fun build(x: Int, y: Int, tile: Int) {
                step()
                check(rt.worldPlace(sid, meta[0], x, y, tile) == 0)
            }
            // The archer buys two soil at the forge. Every other tile
            // and the lamp must still come from exactly the same bore.
            val soil = if (bow == null) 0 else 2
            fun inventory(stone: Int, lumen: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, 1, 13 + soil, stone, lumen, 0))) { stock.contentToString() }
            }
            fun sun() = IntArray(28).also {
                check(rt.waterRoad(sid, 126, 0, RootsPanel.QUERY, it) == 0)
            }
            fun ready(p: IntArray) {
                check(p.slice(0..6) == listOf(0x53554e31, 28, 53, 2, -1, 27, 53)) { p.contentToString() }
            }
            fun floorCells(west: Int, lens: Int) {
                val tiles = ByteArray(4)
                check(rt.worldSampleViewport(27, 53, 2, 1, tiles, geological = true) == 2)
                check((tiles[0].toInt() and 7) == west && (tiles[1].toInt() and 7) == lens)
            }
            fun spent(tile: Int) {
                val p = sun()
                check(p[0] != 0x53554e31) { p.contentToString() }
                floorCells(tile, tile)
                check(row()==53 && abs(pose[0]-29.5)<.02)
                // Snapshot bit 0 means pick ownership. Only a live step reports ground contact.
                step()
                check(grounded() && row() == 53 && abs(pose[0] - 29.5) < .02)
            }
            var cold = 0
            fun reopen() {
                val bytes = checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
                cold++
            }

            repeat(30) { step() }
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(stock.contentEquals(intArrayOf(0, 0, soil, 0, 0, 0))) { stock.contentToString() }
            walk(28, uphill = true)
            check(row() == -1)
            for (y in -1..22) {
                if (y in 6..8) continue
                check(row() == y)
                cut(28, y)
                var waits = 0
                do {
                    check(++waits <= 180)
                    step()
                } while (!grounded() || row() == y)
            }
            check(row() == 53)
            inventory(6, 1)
            floorCells(3, 4)
            val dark = sun()
            check(dark.slice(0..3) == listOf(0x53554e31, 28, 53, 0)) { dark.contentToString() }

            // Step clear of both tiles. Staying over the crystal cannot arm the cut.
            walk(29)
            check(sun().slice(0..3) == dark.slice(0..3))
            build(30, 52, 4)
            inventory(6, 0)
            ready(sun())
            walk(28)
            check(sun().slice(0..3) == listOf(0x53554e31, 28, 53, 1))
            walk(29)
            checkpoint?.invoke(checkNotNull(rt.worldEncode()))
            val paid = sun()
            ready(paid)
            reopen()
            inventory(6, 0)
            ready(sun())
            floorCells(3, 4)
            if (bow != null) {
                val out = IntArray(28)
                fun arrows(expected: Int) {
                    check(rt.waterRoad(sid, 5, 0, RootsPanel.QUERY, out) == 0)
                    check(out[21] == 2 && out[22] == 3 && out[18] == expected)
                }
                fun jumpToLens() {
                    arrows(6)
                    repeat(17) { n -> step(if (n < 9) -1.0 else 0.0, n == 0) }
                    check(!grounded() && abs(pose[0] - 28.51) < .02 && pose[2] > 0)
                    check(sun().slice(0..3) == listOf(0x53554e31, 28, 53, 1))
                }
                // Replay one jump on both input paths. A locked shot can
                // spend its arrow without granting the manual rebound.
                val perch = checkNotNull(rt.worldEncode())
                jumpToLens()
                val speed = pose[2]
                val worn = out[17]
                val locked = Sunshot.primary(0, 100, explicit = true, locked = true, fresh = true, worn = worn)
                val manual = Sunshot.primary(0, 100, explicit = true, locked = false, fresh = true, worn = worn)
                check(locked == 258 && manual == 281)
                check(Sunshot.primary(0, 100, explicit = true, locked = false, fresh = false, worn = worn) == 258)
                check(rt.waterRoad(sid, 0, 0, 0x574c4431, out) == 0)
                check(rt.waterRoad(sid, out[10], locked, 100, out) == 1)
                inventory(6, 0)
                check(pose[2] == speed)
                arrows(5)
                sid = rt.worldDecode(perch)
                check(sid > 0 && perch.contentEquals(rt.worldEncode()))
                jumpToLens()
                val tick = meta[0].toInt()
                val x = pose[0]
                val y = pose[1]
                val epoch = meta[1]
                check(rt.waterRoad(sid, tick - 1, manual, 100, out) == 0)
                arrows(6)
                check(rt.waterRoad(sid, tick, manual, 100, out) == 1) { "Manual shot denied over the lit lens" }
                check(rt.waterRoad(sid, tick, manual, 100, out) == 0)
                inventory(6, 0)
                arrows(5)
                // A paid rebound still launches the actual loaded shaft and
                // takes the ordinary Yew recovery, even after a repeat tap.
                val scene = IntArray(640)
                check(rt.readLeviathanFrame(scene) >= 14 && scene[0] == 0x4c455631)
                check(scene[1] == 1 && scene[5] ushr 16 and 255 == 11)
                check(scene[8] and 255 == 4 && scene[11] == 0 && scene[12] > 0)
                val shot = checkNotNull(Fletching.accepted(sid, meta[0], worn, 100))
                check(shot.tilt == 1 && shot.left == null && shot.arrow == 3)
                check(meta[1] == epoch && pose[0] == x && pose[1] == y && pose[2] == -.30)
                reopen()
                arrows(5)
                step()
                check(abs(pose[2] + .282) < 1e-9)
                repeat(16) { step() }
                check(!grounded() && pose[1] < y - 2 && pose[2] > 0)
                check(sun().slice(0..3) == listOf(0x53554e31, 28, 53, 1))
                val falling = pose[2]
                check(rt.waterRoad(sid, tick + 17, manual, 100, out) == 1)
                inventory(6, 0)
                arrows(4)
                check(pose[2] == falling)
                repeat(50) { step() }
                check(grounded() && row() == 53)
                floorCells(3, 4)
                return "SUNSHOT_JNI_PASS seed=142 crystal=28,53 arrows=6,5,4 locked=0 rebound=1 repeat=0 cold=$cold"
            }
            cut(paid[5], paid[6])
            inventory(7, 1)
            spent(0)
            reopen()
            inventory(7, 1)
            spent(0)

            // Restore both cells with ordinary stone. Neither can pay a second Lumen.
            build(27, 53, 3)
            inventory(6, 1)
            floorCells(3, 0)
            build(28, 53, 3)
            inventory(5, 1)
            spent(3)
            reopen()
            inventory(5, 1)
            spent(3)
            cut(27, 53)
            inventory(6, 1)
            floorCells(0, 3)
            cut(28, 53)
            inventory(7, 1)
            spent(0)
            return "HOLLOW_SUN_JNI_PASS seed=142 floor=28,53 lamp=30,52 cut=27,53 " +
                "stone=${stock[3]} lumen=${stock[4]} refill=0 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
