// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.GroveWindow

/** Branch from the paid Whalefall lamp before the tooth is cut.
 * Every light, chop, pickup and regrowth record comes from the native world. */
internal object SporelightJourney {
    private const val ROOT = -19
    private const val LIT = 1 shl 18
    private const val SPENT = 1 shl 19
    private const val LEFT = 1 shl 20
    private const val BLOCKED = 1 shl 21

    fun verify(runner: Instrumentation, full: ByteArray, roost: (ByteArray) -> Unit = {}): String {
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val original = full.copyOf()
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val reply = IntArray(28)
            val window = GroveWindow()
            var sid = 0L
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            }
            fun save() = checkNotNull(rt.worldEncode())
            fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Sporelight cut $x,$y returned $result")
                    }
                }
                error("Unfinished cut $x,$y")
            }
            fun place(x: Int, y: Int, tile: Int) {
                step()
                check(rt.worldPlace(sid, meta[0], x, y, tile) == 0 && rt.worldTile(x, y) == tile)
            }
            fun inventory(moss: Int, lumen: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, moss, 16, 8, lumen, 0))) { stock.contentToString() }
                check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(1, 0, 1, 0)))
            }
            fun page(n: Int = 1) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun offered(p: IntArray, verb: Int) = (3..6).any { p[it] == verb }
            fun use(verb: Int, p: IntArray = page()) {
                check(offered(p, verb) && rt.waterRoad(sid, p[1], verb, 0, reply) == 1) {
                    "Missing Grove action $verb in ${p.contentToString()}"
                }
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 0)
            }
            // Keep the production window across edits. A stale strip would
            // show the wrong side, or continue to invite a spent harvest.
            fun tree(stage: Int, hp: Int): Int {
                val strip = checkNotNull(window.read(sid, -34, 30, page(96)) { n, dst, offset ->
                    page(n).copyInto(dst, offset)
                    true
                })
                val i = (strip.indices step 7).single { strip[it] == ROOT }
                check(strip.slice(i..i + 4) == listOf(ROOT, 44, stage, 15, hp))
                val tag = strip[i + 6]
                check((tag and 65535) == 56620)
                val grove = RootsPanel(1, page(), strip, IntArray(0))
                val batch = LumenQuadBatch(64, 2).apply { artReady = true }
                grove.canopy(batch, 384f, 384f, ROOT + .5, 44.0, 28f, meta[0])
                val cell = (0 until batch.count).single { batch.floats[it * 16] == 384f }
                check(batch.floats[cell * 16 + 8].toInt() == tag && batch.dropped == 0)
                if (tag and SPENT != 0 || stage != 2) {
                    check(grove.spore == 0)
                } else {
                    check(grove.spore == tag && Sporelight.host(0, grove.p, strip) == tag)
                    when {
                        tag and BLOCKED != 0 -> check("Clear" in grove.status)
                        Sporelight.lit(tag) -> {
                            val side = (6..9).single { grove.verb(it) == 131 }
                            check("Lumen" in grove.label(side) && "2 moss" in grove.status)
                        }
                        else -> check((if (tag and LEFT == 0) "-18, 43" else "-20, 43") in grove.status)
                    }
                }
                return tag
            }
            fun standing(lit: Boolean, left: Boolean = false) = page().also {
                check(it.slice(15..20) == listOf(ROOT, 44, 2, 15, 3, 3) && it[22] == 56620)
                check(it[24] == 24 && it[27] == 8 && offered(it, 124) && offered(it, 131) == lit)
                val tag = tree(2, 3)
                check((tag ushr 16 and 3) == 1 && (tag and SPENT) == 0)
                check((tag and LIT != 0) == lit && (tag and LEFT != 0) == left)
            }

            open(full)
            val skull = page(Chandelier.PAGE)
            check(skull.slice(0..6) == listOf(0x57484c31, -10, 44, 2, 1, -8, 43))
            cut(-10, 44)
            place(-10, 44, 3)
            inventory(1, 1)
            for (verb in 120..123) use(verb)
            repeat(90) { step(-1.0) }
            check(meta[2] and 1L != 0L && pose[0] in -18.41..-18.39)
            val dark = standing(false)
            check(rt.waterRoad(sid, dark[1], 131, 0, reply) == 0)
            val bank = save()
            place(ROOT + 2, 43, 4)
            standing(false)
            open(bank)
            place(ROOT + 1, 43, 3)
            standing(false, left = true)
            place(ROOT - 1, 43, 3)
            check(tree(2, 3) and BLOCKED != 0 && !offered(page(), 131))

            for (side in intArrayOf(1, -1)) {
                open(bank)
                val x = ROOT + side
                place(x, 43, 4)
                inventory(1, 0)
                val old = standing(true, side < 0)
                cut(x, 43)
                inventory(1, 1)
                standing(false)
                check(rt.waterRoad(sid, old[1], 131, 0, reply) == 0)
                place(x, 43, 4)
                open(save())
                use(131, standing(true, side < 0))
                repeat(2) {
                    inventory(3, 1)
                    val after = page()
                    check(after[24] == 23 && after[8] == 0 && after[25] == 0 && !offered(after, 131))
                    check(rt.worldTile(x, 43) == 4)
                    check(tree(1, 0) and SPENT != 0)
                    check(rt.waterRoad(sid, after[1], 131, 0, reply) == 0)
                    if (it == 0) open(save())
                }
            }

            // Leave the shoot clear for one Bellcap cycle, with the lamp
            // still in place. A second prune yields moss only.
            repeat(10) { step(1.0) }
            repeat(32 * 60 + 30) { step() }
            check(tree(2, 3) and (SPENT or LIT) == SPENT)
            use(131)
            inventory(5, 1)
            check(page()[24] == 22 && tree(1, 0) and SPENT != 0)

            // A regular bite spends the opportunity immediately. Keep the
            // full timber and seed path even with the lamp still in place.
            open(bank)
            place(ROOT + 1, 43, 4)
            val litBytes = save()
            val lace = LacewingJourney.verify(rt, litBytes)
            roost(litBytes)
            open(litBytes)
            val lit = standing(true)
            use(124, lit)
            check(tree(2, 2) and SPENT != 0 && !offered(page(), 131))
            check(rt.waterRoad(sid, lit[1], 131, 0, reply) == 0)
            open(save())
            check(tree(2, 2) and SPENT != 0 && !offered(page(), 131))
            repeat(2) {
                repeat(15) { step() }
                use(124)
            }
            repeat(30) { step() }
            check(page()[27] == 8)
            use(125)
            open(save())
            check(page()[8] == 8 && page()[25] == 1 && page()[24] == 21)
            tree(6, 0)
            inventory(1, 0)

            val low=LowstepJourney.verify(rt,save())
            val cross=CrosscutJourney.verify(rt,save())
            val silk=SilkcutJourney.verify(rt,save())
            open(full)
            check(original.contentEquals(full) && page(Chandelier.PAGE).contentEquals(skull))
            return "SPORELIGHT_JNI_PASS seed=142 bellcap=-19,44 lamp=-18,43 moss=2 lumen=1 chop=8 replay=0 restore=1\n$silk\n$lace\n$cross\n$low"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
