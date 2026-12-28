// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** One market lamp and an earned pick. Each branch loads ordinary native
 * bytes in memory, never a player slot or a manufactured item stack. */
internal object CindercombJourney {
    fun verify(runner: Instrumentation): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x7373737373737373L
            val fresh = checkNotNull(rt.forgeBirth(142, UUID(id, id), 0, 1, null, IntArray(24), 1))
            var sid = rt.worldDecode(fresh)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val reply = IntArray(28)
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun use(n: Int, verb: Int) {
                val p = page(n)
                if (n != 7) check(verb in p.slice(3..6))
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            }
            fun inventory(tier: Int, copper: Int, iron: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
                check(ore.contentEquals(intArrayOf(tier, 0, copper, iron))) { ore.contentToString() }
            }
            fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(256) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    step((dx / .11).coerceIn(-1.0, 1.0))
                }
                error("Cindercomb approach to $column blocked at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Cindercomb cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Cindercomb cut did not finish at $x,$y")
            }
            fun place(x: Int, y: Int, tile: Int) {
                step()
                check(rt.worldPlace(sid, meta[0], x, y, tile) == 0)
            }
            fun save() = checkNotNull(rt.worldEncode())
            var cold = 0
            fun reopen(bytes: ByteArray) {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                cold++
            }
            val batch = LumenQuadBatch(Cindercomb.BUDGET + 2, 2)
            fun stage(expected: Int) {
                val p = page(Chandelier.PAGE)
                val want = if (expected == 0) List(5) { 0 } else listOf(0x434d4231, 47, 16, 1, expected)
                check(p[0] == 0x43484e31 && p.slice(10..14) == want) {
                    "Expected Cindercomb $expected at ${pose.contentToString()}, got ${p.contentToString()}"
                }
                checkNotNull(Chandelier.read(p))
                val comb = Cindercomb.read(p)
                if (expected == 0) {
                    check(comb == null)
                    return
                }
                checkNotNull(comb)
                check(comb.x == 47 && comb.y == 16 && comb.side == 1 && comb.stage == expected)
                batch.clear()
                comb.draw(batch, 320f, 180f, pose[0], pose[1], 32f, true)
                check(batch.count == 24 && batch.dropped == 0)
            }
            fun quote(bonus: Boolean) = page(5).also {
                check(it[0] == RootsPanel.QUERY && it[15] == 5 && it[25] == 0 && it[5] == 212)
                check((it[13] == 12) == bonus)
                val kit = RootsPanel(5, it, IntArray(0), IntArray(0))
                check(kit.kitLabel(212) == if (bonus) "Make 12" else "Make 6")
            }
            fun reject(stale: IntArray) {
                val before = save()
                check(rt.waterRoad(sid, stale[1], 212, 0, reply) == 0)
                check(before.contentEquals(save()))
            }
            fun forge(wood: Int, iron: Int, arrows: Int, amount: Int) {
                val offer = quote(amount == 12)
                inventory(2, 0, iron)
                val tiles = stock.copyOf()
                check(offer[8] == wood && offer[20] == arrows)
                check(rt.waterRoad(sid, offer[1], 212, 0, reply) == 1)
                reject(offer)
                inventory(2, 0, iron - 1)
                val paid = page(5)
                check(stock.contentEquals(tiles) && paid[8] == wood - 1 && paid[11] == offer[11])
                check(paid.slice(18..20) == listOf(0, 0, arrows + amount) && paid[22] == 5)
            }

            repeat(30) { step() }
            inventory(0, 0, 0)
            check(stock.all { it == 0 })
            val spawn = floor(pose[0]).toInt()
            val pit = page(4)[21]
            check(pit == 42)
            for (verb in 120..123) use(1, verb)
            walk(spawn - 4)
            repeat(page(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(spawn)
            check(page(1)[8] == 12)
            use(3, 163)
            val purse = page(3)[11]
            use(3, 164)
            inventory(0, 0, 0)
            check(stock[4] == 1 && page(3)[8] == 11 && page(3)[11] < purse)
            cut(spawn + 1, row())
            walk(pit)
            for (y in 2..13) {
                check(row() == y)
                cut(pit, y)
                var ticks = 0
                while (!grounded() || row() == y) {
                    check(++ticks <= 120)
                    step()
                }
            }
            check(row() == 17 && rt.worldCraft(2, 1))
            walk(40)
            cut(38, 15)
            cut(38, 16)
            cut(37, 16)
            inventory(1, 3, 0)
            check(rt.worldCraft(3, 1))
            walk(45)
            inventory(2, 0, 0)
            check(row() == 17 && stock[3] == 12)
            cut(46, 15)
            stage(0)
            cut(46, 16)
            stage(1)
            cut(47, 16)
            stage(2)
            place(47, 16, 4)
            inventory(2, 0, 3)
            check(stock[4] == 0 && stock[3] == 15)
            stage(3)
            val lit = save()

            // Same lit pocket, no bench. The regular recipe still works.
            use(7, 234)
            forge(11, 3, 0, 6)
            reopen(lit)
            stage(3)
            use(7, 241)
            use(5, 212)
            inventory(2, 0, 3)
            check(stock[3] == 14 && page(5)[8] == 9 && page(5)[16].hasKit(12))
            stage(4)
            use(7, 234)
            val ready = save()
            val apron = quote(true)
            walk(44)
            stage(3)
            reject(apron)
            forge(9, 3, 0, 6)

            // The lamp must remain paid and the ceiling must stay natural.
            reopen(ready)
            val intact = quote(true)
            cut(47, 15)
            stage(0)
            reject(intact)
            place(47, 15, 3)
            reopen(save())
            stage(0)
            forge(9, 4, 0, 6)

            reopen(ready)
            stage(4)
            forge(9, 3, 0, 12)
            reopen(save())
            stage(4)
            forge(8, 2, 12, 12)
            val last = quote(true)
            cut(47, 16)
            stage(2)
            reject(last)
            forge(7, 1, 24, 6)
            reopen(save())
            inventory(2, 0, 0)
            val final = page(5)
            check(stock[4] == 1 && stock[3] == 14 && final[8] == 6 && final[20] == 30 && final[22] == 5)
            check(final[25] == 6 && final[5] == 0 && final[13] != 12)
            reject(final)
            check(cold == 6)
            return "CINDERCOMB_JNI_PASS seed=142 lamp=47,16 apron=45 stages=1,2,3,4 quads=24 " +
                "iron=3,0 arrows=12,24,30 normal=6 stale=3 cap=spent cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
