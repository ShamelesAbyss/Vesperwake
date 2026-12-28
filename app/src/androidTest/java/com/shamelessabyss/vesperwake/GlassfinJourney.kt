// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation

/** Use the single moss left after digging Siltbell. Each comparison starts
 * from the same earned save. All offers and payouts come from Market. */
internal object GlassfinJourney {
    private const val CAST = 169
    private const val REEL = 170
    private const val GLASS = 1 shl 29
    private const val SCALE = 1 shl 30
    private const val LINE = 512
    private const val BITE = 1024

    fun verify(runner: Instrumentation, full: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val original = full.copyOf()
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val reply = IntArray(28)
            var sid = 0L
            fun page(n: Int = 3) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun inventory(moss: Int, stone: Int, lumen: Int, flint: Int, knife: Int = 0) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
                check(stock.contentEquals(intArrayOf(0, moss, 4, stone, lumen, 0)) &&
                    ore.contentEquals(intArrayOf(knife, flint, 0, 0))) {
                    "Glassfin tick ${meta[0]} stock=${stock.toList()} ore=${ore.toList()}"
                }
            }
            fun open(bytes: ByteArray = full) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun stone(x: Int, y: Int) {
                check(rt.worldPlace(sid, meta[0], x, y, 3) == 0 && rt.worldTile(x, y) == 3)
            }
            fun offer(p: IntArray, verb: Int): MarketOrder {
                val prices = page(113)
                val book = checkNotNull(MarketBook.read(p, prices))
                return checkNotNull(book.order(verb)).also {
                    check(it.matches(p, prices) && it.verb == verb && it.revision == p[1])
                }
            }
            fun send(order: MarketOrder) = rt.waterRoad(sid, order.revision, order.verb, 0, reply)
            fun stale(order: MarketOrder) {
                check(!order.matches(page(), page(113)) && send(order) == 0)
            }
            fun use(order: MarketOrder) {
                check(send(order) == 1)
                stale(order)
            }
            fun quiet() {
                val p = page()
                check(p[27] and (LINE or BITE or SCALE) == 0 && REEL !in p.slice(3..6))
                check(page(96)[25] == 0)
            }
            fun start() {
                open()
                inventory(1, 5, 0, 2)
                val pan = page(Chandelier.PAGE)
                check(pan.slice(0..4) == listOf(0x53494c31, -131, 1, 5, -1) &&
                    pan.slice(8..10) == listOf(1000, 1000, 2))
                repeat(25) { step() }
                val water = page(Fordlight.PAGE)
                check(water[1] == -133 && water[2] == 0 && water[6] == 1 && water[12] == 1 &&
                    water[8] >= 250 && water[11] < 250)
                val p = page()
                check(p[27] and GLASS != 0 && GlassfinCatch.offered(p))
                check(checkNotNull(MarketBook.read(p,page(113))).title(CAST)=="Cast for Glassfin")
                use(offer(p, CAST))
            }
            fun line(elapsed: Int) = page().also { p ->
                val f = p[27]
                check(GlassfinCatch.active(p) && GlassfinCatch.ready(p)==(elapsed>=270))
                val book=checkNotNull(MarketBook.read(p,page(113)))
                check(book.title(REEL).contains("flint")== (elapsed>=270))
                check(GlassfinCatch.receipt(p)==when {
                    elapsed>=270 -> "Glassfin   /   +1 Lumen   +1 flint"
                    elapsed>=120 -> "Reeled in   /   +1 Lumen"
                    else -> null
                })
                check(f and (GLASS or LINE) == (GLASS or LINE) &&
                    (f ushr 12 and 7) - 2 == 1 && (f ushr 15 and 3) - 1 == -1 &&
                    (f and BITE != 0) == (elapsed >= 120) &&
                    (REEL in p.slice(3..6)) == (elapsed >= 120) &&
                    (f and SCALE != 0) == (elapsed >= 270)) {
                    "Glassfin t+$elapsed ${p.toList()}"
                }
            }

            // A real surge enters the cell above the float and washes out
            // the first cast. It cannot take the bait or resurrect the rod.
            open()
            check(page(Fordlight.PAGE)[11] >= 250 && CAST !in page().slice(3..6))
            repeat(13) { step() }
            use(offer(page(), CAST))
            line(0)
            repeat(6) { step() }
            check(page(Fordlight.PAGE)[11] >= 250)
            quiet()
            inventory(1, 5, 0, 2)

            // A higher, paid fishing step on the west bank is an ordinary
            // cast in this same basin, even at the late cue.
            open()
            step(jump = true)
            stone(-135, 0)
            repeat(28) { step(((-134.5 - pose[0]) / .068).coerceIn(-1.0, 1.0)) }
            check(meta[2] and 1L != 0L && page()[27] and GLASS == 0)
            use(offer(page(), CAST))
            repeat(270) { step() }
            check(page()[27] and (GLASS or SCALE) == 0)
            use(offer(page(), REEL))
            inventory(0, 4, 1, 2)

            start()
            line(0)
            repeat(119) { step() }
            line(119)
            step()
            line(120)
            repeat(149) { step() }
            use(offer(line(269), REEL))
            quiet()
            inventory(0, 5, 1, 2)

            // The scale disappears at the ordinary deadline. A jump also
            // breaks contact with the sill, even without horizontal motion.
            start()
            repeat(419) { step() }
            val lastQuote = line(419)
            for(bit in intArrayOf(8,9,10,11,15,17,18,19,20,21,26,27,28,29,31)) {
                val invalid=lastQuote.copyOf()
                invalid[27]=invalid[27] xor (1 shl bit)
                check(!GlassfinCatch.ready(invalid) && GlassfinCatch.receipt(invalid)==null)
            }
            val last = offer(lastQuote, REEL)
            step()
            stale(last)
            quiet()
            inventory(1, 5, 0, 2)
            start()
            repeat(270) { step() }
            val grounded = offer(line(270), REEL)
            step(jump = true)
            check(meta[2] and 1L == 0L && pose[2] < 0)
            stale(grounded)
            quiet()
            inventory(1, 5, 0, 2)

            // Neither a paid obstruction above the float nor taking back
            // the lining can leave a late order spendable.
            for (block in listOf(true, false)) {
                start()
                repeat(270) { step() }
                val pending = offer(line(270), REEL)
                if (block) {
                    stone(-132, -1)
                } else {
                    for (i in 1..64) {
                        step()
                        val result = rt.worldWorkMine(sid, meta[0], -132, 2)
                        if (result == 3) break
                        check(result == 2)
                    }
                    check(rt.worldTile(-132, 2) == 0)
                }
                stale(pending)
                quiet()
                inventory(1, if (block) 4 else 6, 0, 2)
            }

            start()
            repeat(269) { step() }
            val early = offer(line(269), REEL)
            step()
            val late = offer(line(270), REEL)
            check(late.revision != early.revision)
            stale(early)
            inventory(1, 5, 0, 2)
            use(late)
            quiet()
            inventory(0, 5, 1, 3)
            val caught = checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            val rise = WellriseJourney.verify(runner, caught.copyOf())
            rt = EidolithNativeRuntime()
            check(rt.start())
            open(caught)
            stale(late)
            quiet()
            inventory(0, 5, 1, 3)
            check(rt.worldCraft(2, 1))
            inventory(0, 4, 1, 1, knife = 1)
            open()
            inventory(1, 5, 0, 2)
            check(original.contentEquals(full))
            return "GLASSFIN_JNI_PASS seed=38 bank=-133,1 float=-132,0 early=2 late=3 moss=1 lumen=1 stale=0 cold=1\n$rise"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
