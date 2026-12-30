// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.ToolRay
import com.shamelessabyss.vesperwake.core.WorldPoint
import kotlin.math.abs
import kotlin.math.roundToInt

/** Spend the balance from Echohover's timber sale before leaving the stall.
 * Use both faces of the same untouched quarry, each from the same paid save. */
internal object GoldrootJourney {
    fun verify(runner: Instrumentation, market: ByteArray): String {
        var rt = EidolithNativeRuntime()
        var sid = 0L
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val ore = IntArray(4)
        val batch = LumenQuadBatch(Understory.LIMIT)
        var cold = 0
        fun tile(x: Int, y: Int) = rt.worldTile(x, y)
        fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
        fun save() = checkNotNull(rt.worldEncode())
        fun page(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(save()))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
        }
        fun reopen() {
            val bytes = save()
            val before = pose.copyOf()
            val tick = meta[0]
            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            open(bytes)
            check(meta[0] == tick && pose.contentEquals(before))
            cold++
        }
        fun walk(x: Int) {
            repeat(128) {
                val dx = x + .5 - pose[0]
                if (abs(dx) < .01 && meta[2] and 1L != 0L) return
                step((dx / .11).coerceIn(-1.0, 1.0))
            }
            error("Goldroot blocked before $x at ${pose.contentToString()}")
        }
        fun inventory(earth: Int, stone: Int, lumen: Int, moss: Int = 0) {
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(stock.contentEquals(intArrayOf(0, moss, earth, stone, lumen, 0))) { stock.contentToString() }
            check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(0, 2, 0, 0)))
            val ledger = page(3)
            check(ledger[7] == 100 && ledger[8] == 11 && ledger[11] == 50)
        }
        fun pouch(seeds: Int) {
            val grove = page(1)
            check(grove[9] == 1 && grove[25] == seeds) {
                "Thimblewick expected Grove axe and $seeds seeds, got ${grove[9]} and ${grove[25]}"
            }
        }
        fun stage(side: Int, n: Int, other: Int? = if (n == 0) null else 0) {
            val p = page(126)
            check(p.slice(15..21) == listOf(0x554e4431, 42, 17, side, 3, n, (meta[0] % 240).toInt())) {
                "Goldroot expected stage $n side $side at ${meta[0]}, got ${p.contentToString()}"
            }
            val variant = if (side == 1) 3 else 1
            check(p[22] == variant)
            if (other == null) check((23..27).all { p[it] == 0 })
            else check(p.slice(23..27) == listOf(0x44495031, other, variant xor 2, 0, 0))
            val grove = checkNotNull(Understory.read(p))
            check(grove.stage == n && grove.lit == (n in 1..2))
            check(grove.sibling?.stage == other)
            batch.clear()
            check(grove.draw(batch, 256f, 192f, pose[0], pose[1], 32f, true))
            check(batch.count in 1..Understory.LIMIT && batch.dropped == 0)
        }
        fun target(x: Int, y: Int, mine: Boolean) {
            val cell = ToolRay.exact(pose[0], pose[1], WorldPoint(x + .5, y + .5), mine) { u, v ->
                Tile.entries[tile(u, v)]
            }
            check(cell == ToolRay.Cell(x, y)) { "Goldroot tap $x,$y resolved to $cell" }
        }
        fun place(x: Int, y: Int, material: Int) {
            step()
            target(x, y, false)
            check(rt.worldPlace(sid, meta[0], x, y, material) == 0 && tile(x, y) == material)
        }
        fun cut(x: Int, y: Int, ticks: Int) {
            target(x, y, true)
            for (n in 1..ticks) {
                step()
                val result = rt.worldWorkMine(sid, meta[0], x, y)
                check(result == if (n == ticks) 3 else 2) { "Goldroot $x,$y at $n/$ticks returned $result" }
            }
            check(tile(x, y) == 0)
        }

        val receipt = try {
            check(rt.start())
            open(market)
            check(stock.contentEquals(intArrayOf(0, 0, 0, 0, 1, 0)))
            val offer = page(3)
            check(165 in offer.slice(3..6) && offer[11] == 60)
            val reply = IntArray(28)
            check(rt.waterRoad(sid, offer[1], 165, 0, reply) == 1)
            check(rt.waterRoad(sid, offer[1], 165, 0, reply) == 0)
            check(page(3)[11] == 50 && page(3)[9] == offer[9] - 1)
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock.contentEquals(intArrayOf(0, 0, 2, 0, 1, 0)))
            walk(42)
            for (row in 2..13) {
                check((pose[1] + .72).roundToInt() == row)
                cut(42, row, 15)
                for (n in 1..60) {
                    step()
                    if (meta[2] and 1L != 0L) break
                }
                check(meta[2] and 1L != 0L)
            }
            check(abs(pose[0] - 42.5) < .01 && (pose[1] + .72).roundToInt() == 17)
            inventory(2, 12, 1)
            pouch(1) // Echohover crafted the axe and collected a surface tree.
            val shelf = save()
            val blooms = mutableMapOf<Int, ByteArray>()
            for (side in listOf(-1, 1)) {
                open(shelf)
                val lamp = 42 + 2 * side
                val bed = 42 + side
                place(lamp, 16, 4)
                stage(side, 1)
                inventory(2, 12, 0)
                cut(bed, 17, 8)
                inventory(2, 13, 0)
                place(bed, 17, 2)
                stage(side, 2)
                inventory(1, 13, 0)
                val planted = save()

                // Removing the light while standing on the bed returns only
                // the lamp. Digging that bed must still return ordinary earth.
                walk(bed)
                cut(lamp, 16, 22)
                check(tile(bed, 17) == 2)
                inventory(1, 13, 1)
                walk(42)
                cut(bed, 17, 5)
                inventory(2, 13, 1)

                open(planted)
                reopen()
                stage(side, 2)
                check(tile(lamp, 16) == 4 && tile(bed, 17) == 2)
                inventory(1, 13, 0)
                cut(lamp, 16, 22)
                stage(side, 3)
                check(tile(bed, 17) == 1)
                inventory(1, 13, 1)
                reopen()
                stage(side, 3)
                check(tile(bed, 17) == 1 && tile(lamp, 16) == 0)
                inventory(1, 13, 1)
                pouch(1)
                blooms[side] = save()
                cut(bed, 17, 1)
                inventory(1, 13, 1, 1)
                reopen()
                check(tile(lamp, 16) == 0 && tile(bed, 17) == 0 && tile(42 - side, 17) == 3)
                stage(-side, 0)
                step()
                check(rt.worldWorkMine(sid, meta[0], bed, 17) == 0)
                inventory(1, 13, 1, 1)
            }
            check(cold == 6)
            val goldroot = "GOLDROOT_JNI_PASS seed=142 coins=60,50 lamps=40,44 beds=41,43 " +
                "stages=1,2,3 strokes=8,22,1 earth=2,1 moss=0,1 offcenter=2 cold=$cold"
            val prior = cold
            for (side in listOf(-1, 1)) {
                // Spend the last earth and reuse the same lamp on the opposite seam.
                open(blooms.getValue(-side))
                val lamp = 42 + 2 * side
                val bed = 42 + side
                val neighbor = 42 - side
                place(lamp, 16, 4)
                stage(side, 1, 3)
                cut(bed, 17, 8)
                place(bed, 17, 2)
                reopen()
                stage(side, 2, 3)
                inventory(0, 14, 0)
                pouch(1)
                check(tile(bed, 17) == 2 && tile(neighbor, 17) == 1)
                cut(lamp, 16, 22)
                inventory(0, 14, 1)
                pouch(2)
                reopen()
                stage(1, 3, 3) // The eastern shelf wins a tie in this quarry.
                check(tile(bed, 17) == 1 && tile(neighbor, 17) == 1 && tile(lamp, 16) == 0)
                step()
                check(rt.worldWorkMine(sid, meta[0], lamp, 16) == 0)
                inventory(0, 14, 1)
                pouch(2)

                // Replacing harvested moss and lifting the lamp cannot pay a second seed.
                cut(bed, 17, 1)
                inventory(0, 14, 1, 1)
                pouch(2)
                place(bed, 17, 1)
                place(lamp, 16, 4)
                cut(lamp, 16, 22)
                stage(1, 3, 3)
                inventory(0, 14, 1)
                pouch(2)
                cut(bed, 17, 1)
                reopen()
                stage(-side, 3, null)
                check(tile(bed, 17) == 0 && tile(neighbor, 17) == 1)
                step()
                check(rt.worldWorkMine(sid, meta[0], bed, 17) == 0)
                inventory(0, 14, 1, 1)
                pouch(2)
            }
            check(cold - prior == 6)
            goldroot + "\nTHIMBLEWICK_JNI_PASS seed=142 beds=41,43 axe=1 seeds=1,1,2 " +
                "earth=2,0 lumen=1 moss=1 standing=43,41 replay=0 cold=${cold - prior}"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
        return receipt + "\n" + ThimblewickJourney.verify(runner, market)
    }
}
