// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.ToolRay
import com.shamelessabyss.vesperwake.core.WorldPoint
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tiny 142. Take a real wildlife hit outside the starting reserve before
 * descending. Branch at the stall so only one trip brings moss to dinner. */
internal object ThimblewickJourney {
    fun verify(runner: Instrumentation, market: ByteArray): String {
        var rt = EidolithNativeRuntime()
        var sid = 0L
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val reply = IntArray(28)
        fun save() = checkNotNull(rt.worldEncode())
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(save()))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
        }
        fun page(n: Int) = IntArray(28).also {
            val tag = if (n == 0) 0x574c4431 else RootsPanel.QUERY
            val header = if (n == 126) 0x43484e31 else tag // CHN1 carries the cave and its two beds.
            check(rt.waterRoad(sid, n, 0, tag, it) == 0 && it[0] == header)
        }
        fun grounded() = meta[2] and 1L != 0L
        fun step(axis: Double = 0.0, jump: Boolean = false) =
            check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
        fun walk(x: Int, leap: Boolean = false) {
            repeat(800) {
                val dx = x + .5 - pose[0]
                if (abs(dx) < .01 && grounded()) return
                step((dx / .11).coerceIn(-1.0, 1.0), leap && it % 35 == 34)
            }
            error("Thimblewick blocked before $x at ${pose.contentToString()}")
        }
        fun target(x: Int, y: Int, mine: Boolean) {
            val hit = ToolRay.exact(pose[0], pose[1], WorldPoint(x + .5, y + .5), mine) { u, v ->
                Tile.entries[rt.worldTile(u, v)]
            }
            check(hit == ToolRay.Cell(x, y)) { "Thimblewick tap $x,$y resolved to $hit" }
        }
        fun cut(x: Int, y: Int) {
            target(x, y, true)
            repeat(64) {
                step()
                when (val code = rt.worldWorkMine(sid, meta[0], x, y)) {
                    2 -> Unit
                    3 -> return
                    else -> error("Thimblewick cut $x,$y returned $code")
                }
            }
            error("Thimblewick cut did not finish at $x,$y")
        }
        fun place(x: Int, y: Int, material: Int) {
            step()
            target(x, y, false)
            check(rt.worldPlace(sid, meta[0], x, y, material) == 0)
        }
        fun noMeal() {
            val camp = page(6)
            check(camp.slice(3..6).none { it == 220 || it == 221 })
        }
        fun camp(hp: Int, wood: Int, moss: Int): IntArray {
            val p = page(6)
            check(p.slice(7..11) == listOf(hp, wood, 0, moss, 50) &&
                p.slice(13..21) == listOf(1, 0, 42, 17, 0, 52, 2, 0, 0) && p[27] == 0) {
                "Thimblewick expected $hp HP, $wood wood and $moss moss without a cabin: ${p.contentToString()}"
            }
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(stock.contentEquals(intArrayOf(0, moss, 0, 14, 1, 0)))
            check(page(1)[25] == 2)
            val pair = checkNotNull(Understory.read(page(126)))
            check(pair.x == 42 && pair.floor == 17 && pair.stage == 3 && pair.sibling?.stage == 3)
            return p
        }

        // Dig out of the room with the two flints from the descent.
        // Keep the pair in the live cave pass across the four-tile seam.
        fun walkBackToDinner() {
            check(rt.worldCraft(2, 1)) // Flint knife
            walk(39)
            val batch = LumenQuadBatch(2 * (Understory.LIMIT + Thimblewick.LIMIT), 0)
            for (x in 38 downTo 32) {
                cut(x, 16)
                cut(x, 15)
                walk(x)
                if (x == 37) check(rt.worldCraft(3, 1)) // Copper pick
                // The local chandelier header can be absent at this distance.
                val cave = IntArray(28)
                check(rt.waterRoad(sid, Chandelier.PAGE, 0, RootsPanel.QUERY, cave) == 0)
                val room = checkNotNull(Understory.read(cave)) { "Lost the workshop from $x" }
                check(room.x == 42 && room.floor == 17 && room.stage == 3 && room.sibling?.stage == 3)
                batch.clear()
                check(room.drawPair(batch, 512f, 288f, pose[0], pose[1], 32f, true))
                val shelves = batch.count
                batch.clear()
                check(room.drawPair(batch, 512f, 288f, pose[0], pose[1], 32f, true, pose[0], pose[1]))
                check(batch.count > shelves && batch.dropped == 0)
                noMeal()
            }
            val away = save()
            check(rt.waterRoad(sid, page(6)[1], 221, 0, reply) == 0 && away.contentEquals(save()))
            walk(42)
            val home = page(6)
            check(home[7] == 75 && home[8] == 10 && 221 in home.slice(3..6))
            check(rt.waterRoad(sid, home[1], 221, 0, reply) == 1)
            val paid = page(6)
            check(paid[7] == 90 && paid[8] == 9)
        }

        try {
            check(rt.start())
            open(market) // Echohover's paid lamp, unedited world and original timber balance.
            val offer = page(3)
            check(offer[11] == 60 && 165 in offer.slice(3..6))
            check(rt.waterRoad(sid, offer[1], 165, 0, reply) == 1)
            walk(46)
            for (x in 45 downTo 43) cut(x, 2)
            val tool = page(0)
            check(tool[9] == 99 && rt.waterRoad(sid, tool[10], 99, 4, reply) == 1)
            walk(52)
            open(save())
            walk(93, leap = true)
            check(page(6)[7] == 100)
            // Stay in the open. Eight ordinary contacts leave room to
            // measure both heals without losing points to the health cap.
            var hp = 100
            for (n in 1..130) {
                repeat(25) { step() }
                val now = page(6)[7]
                check(now == hp || now == hp - 5)
                hp = now
                if (hp == 60) break
            }
            check(hp == 60) { "No natural injury at the east ruin, HP $hp" }
            walk(52, leap = true)
            val injured = save()
            for (stew in listOf(false, true)) {
                open(injured)
                if (stew) cut(53, 2)
                walk(42, leap = true)
                for (y in 2..13) {
                    check((pose[1] + .72).roundToInt() == y)
                    cut(42, y)
                    val floor = if (y == 13) 17 else y + 1
                    for (n in 1..120) {
                        step()
                        if (grounded() && (pose[1] + .72).roundToInt() == floor) break
                    }
                    check(grounded() && (pose[1] + .72).roundToInt() == floor)
                }
                for (side in listOf(-1, 1)) {
                    val lamp = 42 + 2 * side
                    place(lamp, 16, 4)
                    cut(42 + side, 17)
                    place(42 + side, 17, 2)
                    noMeal()
                    cut(lamp, 16)
                    if (side == -1) noMeal()
                }
                walk(41)
                noMeal()
                walk(42)
                val p = camp(60, 11, if (stew) 1 else 0)
                val panel = RootsPanel(6, p, IntArray(0), IntArray(0))
                val verb = if (stew) 220 else 221
                val buttons = (6..9).filter { panel.verb(it) in 220..221 }
                check(buttons.size == 1) { "Expected one Camp meal in ${p.contentToString()}" }
                val button = buttons.single()
                check(panel.enabled(button) && panel.verb(button) == verb)
                check(panel.label(button) == if (stew) "Stew +40" else "Rest +15")
                val price = if (stew) "Stew   /   1 wood + 1 moss" else "Rest   /   1 wood"
                check(panel.detail == price && panel.title == "Third bowl   /   Life 60")
                val sign = NightStores.from(null, p, null, null).cabin.last()
                check(sign == "Third bowl  ·  $price") { "Pack showed $sign for $price in ${p.contentToString()}" }
                check(rt.waterRoad(sid, p[1], panel.verb(button), 0, reply) == 1)
                val after = if (stew) 100 else 75
                camp(after, 10, 0)
                val paid = save()
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 0 && paid.contentEquals(save()))

                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(paid)
                val back = camp(after, 10, 0)
                if (stew) noMeal() else check(221 in back.slice(3..6))
                if (!stew) {
                    walkBackToDinner()
                    open(paid)
                }
                cut(43, 17)
                noMeal()
            }
        } finally {
            runner.runOnMainSync { rt.close() }
        }
        return "THIRD_BOWL_JNI_PASS seed=142 east=93 beds=41,43 hp=60 rest=75 stew=100 " +
            "wood=11,10 moss=1,0 copper=50 stale=2 cold=2"
    }
}
