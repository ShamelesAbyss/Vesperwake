// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Reach the chamber through the paid Echohover shaft. Both lamps, the
 * Copper Pick and the paired seam are real edits in a fresh Tiny world. */
internal object ChorusglassJourney {
    fun verify(runner: Instrumentation, readyHall: ((ByteArray) -> Unit)? = null,
               exit: ((ByteArray) -> Unit)? = null): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val reply = IntArray(28)
            var sid = 0L
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            }
            fun tile(x: Int, y: Int) = rt.worldTile(x, y)
            fun use(n: Int, verb: Int) {
                val p = page(n)
                if (n != 7) check(verb in p.slice(3..6))
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            }
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(if (column == 213) 2000 else 180) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    val axis = (dx / .11).coerceIn(-1.0, 1.0)
                    val x = pose[0]
                    step(axis)
                    if (abs(dx) >= .01 && abs(x - pose[0]) < .001 && grounded()) step(axis, true)
                }
                error("Chorusglass approach to $column blocked at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Chorusglass cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Chorusglass cut did not finish at $x,$y")
            }
            fun land(y: Int) {
                repeat(120) {
                    step()
                    if (grounded() && row() == y) return
                }
                error("Chorusglass landing on $y blocked at ${pose.contentToString()}")
            }
            var cold = 0
            fun reopen(bytes: ByteArray) {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                cold++
            }
            fun climb(y: Int) {
                step()
                step(jump = true)
                repeat(15) {
                    step()
                    if (pose[1] + .72 < y) {
                        check(rt.worldPlace(sid, meta[0], 42, y, 3) == 0)
                        land(y)
                        return
                    }
                }
                error("Chorusglass missing quarry step at $y")
            }
            fun place(x: Int, y: Int, material: Int) {
                step()
                check(rt.worldPlace(sid, meta[0], x, y, material) == 0)
            }
            fun inventory(stone: Int, lamps: Int, iron: Int, timber: Int = 11) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
                check(stock.contentEquals(intArrayOf(0, 1, 11, stone, lamps, 0))) { stock.contentToString() }
                check(ore.contentEquals(intArrayOf(2, 0, 0, iron))) { ore.contentToString() }
                check(page(1)[8] == timber)
            }
            // Match every decoded column to the actual ceiling and floor,
            // including the deeper socket exposed by a successful cut.
            fun hall(stage: Int, lamps: Int, veins: Int = 0xc0, p: IntArray = page(126)): Chorusglass {
                val hall = checkNotNull(Chorusglass.read(p)) { p.contentToString() }
                check(hall.x == 220 && hall.y == 52 && hall.phase == (meta[0] % 240).toInt())
                check(hall.stage == stage && hall.lamps == lamps && hall.iron == veins) {
                    "Chorusglass stage $stage at ${pose.contentToString()} returned ${p.contentToString()}"
                }
                for (i in 0..12) {
                    if (i >= 10) {
                        check(hall.roof(i) == Int.MIN_VALUE && hall.floor(i) == Int.MIN_VALUE)
                        continue
                    }
                    val x = 214 + i
                    val roof = if (x < 220) 39 else 40
                    val floor = (51..53).first { tile(x, it) != 0 }
                    check(hall.roof(i) == roof && hall.floor(i) == floor)
                    check(tile(x, roof) == 3 + (hall.roofLights ushr i and 1))
                    check(tile(x, floor) == 3 + (hall.floorLights ushr i and 1))
                }
                check(tile(218, 49) == if (lamps and 1 == 1) 4 else 0)
                check(tile(222, 49) == if (lamps and 2 == 2) 4 else 0)
                return hall
            }
            val id = 0x2323232323232323L
            open(checkNotNull(rt.forgeCreate(142, UUID(id, id), 0, 1, null, IntArray(24))))
            repeat(30) { step() }
            for (verb in 120..123) use(1, verb)
            walk(48)
            repeat(page(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(52)
            use(3, 163)
            use(3, 164)
            walk(42)
            for (y in 2..12) {
                check(row() == y)
                cut(42, y)
                land(y + 1)
            }
            for (x in 41 downTo 40) for (y in 12 downTo 10) cut(x, y)
            place(40, 12, 4)
            check(page(126).slice(15..27) == listOf(
                0x45434831, 42, 13, 1, 40, 12, 17, 1, 44, 10, 0, (meta[0] % 240).toInt(), 1
            ))
            cut(42, 13)
            land(17)
            check(page(126).drop(15).all { it == 0 })
            check(rt.worldCraft(2, 1))
            walk(40)
            cut(38, 15)
            cut(38, 16)
            cut(37, 16)
            check(rt.worldCraft(3, 1))
            walk(42)
            for (y in intArrayOf(15, 13, 11, 9, 7, 5, 3, 2)) climb(y)
            walk(213)
            for (y in 6..39) {
                check(row() == y)
                cut(213, y)
                land(if (y == 39) 51 else y + 1)
            }
            val entrance = page(126)
            check(entrance[0] == 0x53554e31 && Chorusglass.read(entrance) == null)
            inventory(26, 6, 0)
            // The dormant sun mural and the unlit sockets occupy separate
            // parts of the same live page. Neither should blink out en route.
            for (x in 214..222) {
                walk(x)
                val p = page(126)
                val sun = checkNotNull(Chandelier.read(p))
                check(sun.sun && sun.stage == 0 && tile(p[1], p[2]) == 4)
                check(p[1] == (if (x < 219) 216 else 219) && p[2] == row())
                check(hall(0, 0, p = p).phase == p[7])
            }
            walk(223)
            check(Chandelier.read(page(126)) == null)
            hall(0, 0)
            walk(221)
            place(218, 49, 4)
            val single = hall(1, 1)
            place(222, 49, 4)
            val pair = hall(3, 3)
            check(pair.ringsAfter(single) && !pair.ringsAfter(pair))
            walk(223)
            val ready = save()
            hall(3, 3)
            check(ready.contentEquals(save()))
            readyHall?.invoke(ready.copyOf())

            // Leaving a partial swing to stand on the seam forfeits the
            // bonus. Reclaiming the east lamp also leaves ordinary iron.
            step()
            check(rt.worldWorkMine(sid, meta[0], 220, 52) == 2 && page(121)[4] == 1)
            walk(220)
            hall(2, 3)
            cut(220, 52)
            inventory(27, 4, 1)
            open(ready)
            cut(222, 49)
            hall(1, 1)
            cut(220, 52)
            inventory(27, 5, 1)

            // A rejected final stroke leaves both veins available.
            reopen(ready)
            repeat(14) {
                step()
                check(rt.worldWorkMine(sid, meta[0], 220, 52) == 2)
            }
            step()
            check(rt.worldWorkMine(sid, 0L, 220, 52) == 0)
            inventory(26, 4, 0)
            hall(3, 3)
            val start = meta[0]
            cut(220, 52)
            check(meta[0] - start == 15L)
            inventory(27, 4, 2)
            hall(4, 3, 0x80)
            reopen(save())
            inventory(27, 4, 2)
            hall(4, 3, 0x80)
            place(220, 52, 3)
            reopen(save())
            inventory(26, 4, 2)
            hall(4, 3, 0x80)
            cut(220, 52)
            inventory(27, 4, 2)

            // Spend the two earned iron before touching the neighboring seam.
            use(7, 241)
            use(5, 212)
            use(7, 244)
            use(5, 212)
            use(5, 213)
            inventory(26, 4, 0, 8)
            check(page(5)[21] == 15)
            cut(221, 52)
            inventory(27, 4, 1, 8)
            walk(219)
            cut(218, 49)
            walk(214)
            reopen(save())
            inventory(27, 5, 1, 8)
            val gear = page(5)
            check(gear[21] == 15 && gear[17].hasKit(15))
            check(abs(pose[0] - 214.5) < .01 && row() == 51 && page(126)[0] == 0x53554e31)
            check(cold == 4)
            exit?.invoke(save())
            return "CHORUSGLASS_JNI_PASS seed=142 echo=42,13 iron=220,52 lamps=218,222 " +
                "stages=1,2,3,4 first=2 refill=0 neighbor=1 polearm=15 exit=214 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
