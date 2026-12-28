// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.CaveLightWindow
import com.shamelessabyss.vesperwake.core.FrameTerrainRaster
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.TerrainLayers
import kotlin.math.floor

/** Branch before LanternJourney's first cast. Both pieces of bait came
 * from the walk to the fen. Each order uses the real Market desk quote. */
internal object TidehandJourney {
    private const val CAST = 169
    private const val REEL = 170
    private const val LINE = 512
    private const val BITE = 1024

    fun verify(runner: Instrumentation, earned: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val original = earned.copyOf()
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val reply = IntArray(28)
            var sid = 0L
            var grounded = false
            fun save() = checkNotNull(rt.worldEncode())
            fun page(n: Int = 3) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun inventory(moss: Int, lumen: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, moss, 0, 0, lumen, 0)))
                val quote = page(113)
                check(quote[5] == lumen && quote[7] == moss)
            }
            fun step(axis: Double = 0.0) {
                // Snapshot meta[2] is pick ownership. Only motion supplies contact.
                val flags = rt.worldStepTick(axis, false, pose, meta)
                check(flags >= 0)
                grounded = flags and 1 != 0
            }
            fun action(p: IntArray, verb: Int) = rt.waterRoad(sid, p[1], verb, 0, reply)
            fun offer(p: IntArray, verb: Int): MarketOrder {
                val quote = page(113)
                val book = checkNotNull(MarketBook.read(p, quote))
                val order = checkNotNull(book.order(verb))
                check(order.matches(p, quote) && order.verb == verb && order.revision == p[1])
                val panel = RootsPanel(3, p, IntArray(0), IntArray(0))
                val button = (6..9).single { panel.verb(it) == verb }
                check(panel.label(button) == if (verb == CAST) "Cast line" else "Reel +1 Lumen")
                return order
            }
            fun accept(p: IntArray, verb: Int) {
                val order = offer(p, verb)
                check(action(p, verb) == 1 && action(p, verb) == 0)
                check(!order.matches(page(), page(113)))
            }
            fun visibleFloat(field: RootsPanel) {
                val left = -296
                val top = -1
                val count = 17 * 13
                val raw = ByteArray(count * 2)
                check(rt.worldSampleViewport(left, top, 17, 13, raw, geological = true) == count)
                val cells = IntArray(count) { raw[it].toInt() and 7 }
                val world = Sandbox.begin(29L)
                world.applyAuthoritativeMotion(pose[0], pose[1], pose[2], false, grounded, meta[0])
                val raster = FrameTerrainRaster(world, world.terrainEpoch, left, top, 17, 13, cells)
                val light = CaveLightWindow(true).sampleWithRaster(world, left, top, 17, 13, raster)
                val ids = TerrainLayers.prepare(cells, ByteArray(count), raw, left, top, 17, 13, light, null, null).ids
                fun visible(cx: Double) = Tidehand.visible(field, ids, left, top, 17, pose[0], pose[1],
                    240f, 160f, cx, pose[1], 32f)
                check(visible(pose[0]) && !visible(pose[0] - 8))
            }
            fun witness(q: IntArray, word: Int, atBite: Boolean = false) {
                val body = page(96)
                check(body[25] == word && body[26] == 0 && body[27] == 0) {
                    "Tidehand tick ${meta[0]} expected $word, saw ${body.slice(25..27)}"
                }
                // The closed Trail tab uses page 1 under a page-0 panel.
                val trail = page(1)
                fun kit(market: IntArray, onTrail: Boolean) = RootsPanel(
                    if (onTrail) 0 else 3, if (onTrail) trail else market, IntArray(0), IntArray(0),
                    riding = body[16] == 1, crouched = body[16] == 2, guarding = body[17], hooked = body[20] == 1,
                    castX = body[25], castY = body[26], castWord = body[27],
                    tide = market.takeIf { word != 0 })
                val field = kit(q, true)
                val shown = Tidehand.pose(field, grounded, true)
                check(shown == Tidehand.pose(kit(q, false), grounded, true))
                val still=when(word) {
                    in 601..608 -> TrailPose.TIDE_5
                    in 609..612 -> TrailPose.TIDE_10
                    else -> null
                }
                for(panel in listOf(field,kit(q,false))) {
                    check(Tidehand.pose(panel,grounded,true,animate=false)==still)
                    check(Tidehand.pose(panel,grounded,false,animate=false)==null)
                }
                if (word == 0) {
                    check(shown == null)
                    return
                }
                check(shown?.tideStep == word - 601) {
                    "Tidehand tick ${meta[0]} ground=$grounded word=$word pose=$shown"
                }
                check(Tidehand.pose(field, false, true) == null && Tidehand.pose(field, true, false) == null)
                if (atBite) visibleFloat(field)
                // A stale Market frame cannot drive the new pose or revive an ended line.
                for (bit in intArrayOf(LINE, BITE)) {
                    val mismatch = q.copyOf().apply { this[27] = this[27] xor bit }
                    check(Tidehand.pose(kit(mismatch, true), true, true) == null)
                }
            }
            fun clear() {
                val p = page()
                check(p[27] and (LINE or BITE) == 0 && REEL !in p.slice(3..6))
                check(action(p, REEL) == 0)
                witness(p, 0)
            }
            fun open(bytes: ByteArray, cold: Boolean = false) {
                if (cold) {
                    runner.runOnMainSync { rt.close() }
                    rt = EidolithNativeRuntime()
                    check(rt.start())
                }
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                grounded = false
                clear()
            }
            fun hooked(elapsed: Int, delay: Int = 60) = page().also { p ->
                val bite = elapsed >= delay
                val flags = p[27]
                check(flags and LINE != 0 && (flags and BITE != 0) == bite)
                val dx = (flags ushr 12 and 7) - 2
                val dy = (flags ushr 15 and 3) - 1
                check(dx == 1 && dy == 0 && floor(pose[0]).toInt() + dx == -287)
                check(CAST !in p.slice(3..6) && (REEL in p.slice(3..6)) == bite)
                witness(p, when {
                    bite -> 609 + ((elapsed - delay) % 16) / 4
                    elapsed < 16 -> 601 + elapsed / 4
                    else -> 605 + (elapsed % 16) / 4
                }, atBite = elapsed == delay)
            }
            fun bite(): IntArray {
                open(earned)
                step()
                inventory(2, 0)
                check(pose[0] == -287.5 && pose[1] in 5.27..5.28)
                val start = meta[0]
                accept(page(), CAST)
                for (elapsed in 0 until 60) {
                    val line = hooked(elapsed)
                    if (elapsed == 0 || elapsed == 59) check(action(line, REEL) == 0)
                    step()
                }
                inventory(2, 0)
                check(meta[0] == start + 60)
                return hooked(60)
            }

            // The line belongs to the bank cell. Moving within it is safe.
            // Walk off either lip with a live order and stale tap in hand.
            for (sign in intArrayOf(-1, 1)) {
                val p = bite()
                val pending = offer(p, REEL)
                repeat(4) { step(sign.toDouble()) }
                hooked(64)
                step(sign.toDouble())
                check(floor(pose[0]).toInt() == -288 + sign)
                clear()
                check(!pending.matches(page(), page(113)) && action(p, REEL) == 0)
                inventory(2, 0)
            }

            bite()
            for (elapsed in 61..358) {
                step()
                hooked(elapsed)
            }
            step()
            val last = hooked(359)
            step()
            clear()
            check(action(last, REEL) == 0)
            inventory(2, 0)

            val transient = bite()
            open(save(), cold = true)
            check(action(transient, REEL) == 0)
            inventory(2, 0)
            offer(page(), CAST)

            val haul = bite()
            accept(haul, REEL)
            clear()
            inventory(1, 1)
            open(save(), cold = true)
            inventory(1, 1)
            check(action(haul, REEL) == 0)
            offer(page(), CAST)

            // Restore the fen lamp with the actual catch. The hook now
            // responds to the earlier bite, even between four-tick beats.
            step()
            val site = page(HorizonWindow.PAGE)
            val socket = site[10] + if (site[22] and 8 != 0) 2 else -2
            check(rt.worldPlace(sid, meta[0], socket, site[11] - 4, 4) == 0)
            inventory(1, 0)
            val lit = page()
            check(lit[27] and (1 shl 25) != 0)
            accept(lit, CAST)
            for (elapsed in 0 until 30) {
                hooked(elapsed, 30)
                step()
            }
            accept(hooked(30, 30), REEL)
            clear()
            inventory(0, 1)
            open(earned)
            inventory(2, 0)
            check(original.contentEquals(earned))
            return "TIDEHAND_JNI_PASS seed=29 bank=-288,6 float=-287,6 bite=60 moss=1 lumen=1 walk=2 stale=0 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
