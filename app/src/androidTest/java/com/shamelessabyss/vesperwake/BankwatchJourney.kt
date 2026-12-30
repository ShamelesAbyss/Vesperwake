// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Tile
import java.util.UUID
import kotlin.math.abs

/** Build a river home and leave Sedge to mind one ordinary Market cast.
 * A live bite is transient. The loft and the catch must survive reopening. */
internal object BankwatchJourney {
    fun verify(rt: EidolithNativeRuntime, checkpoint: ((ByteArray) -> Unit)? = null): String {
        val id = 0x0b0b0b0b0b0b0b0bL
        val start = checkNotNull(rt.forgeBirth(54L, UUID(id, id), 0, 1, null, IntArray(24), 0))
        var sid = rt.worldDecode(start)
        check(sid > 0)
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val reply = IntArray(28)
        fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
        fun waitTicks(n: Int) = repeat(n) { step() }
        fun walk(x: Int) {
            repeat(250) {
                val dx = x + .5 - pose[0]
                if (abs(dx) < .01 && meta[2] and 1L != 0L) return
                step((dx / .11).coerceIn(-1.0, 1.0))
            }
            error("Bankwatch cannot reach $x from ${pose.contentToString()}")
        }
        fun save() = checkNotNull(rt.worldEncode())
        fun reopen() {
            val bytes = save()
            val last = sid
            sid = rt.worldDecode(bytes)
            check(sid > 0 && sid != last && bytes.contentEquals(save()))
        }
        fun ledger(moss: Int, lumen: Int) {
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(stock[1] == moss && stock[4] == lumen) { "Bankwatch stock ${stock.contentToString()}" }
        }
        fun page(key: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, key, 0, RootsPanel.QUERY, it) == 0)
        }
        fun act(key: Int, verb: Int): Int {
            val p = page(key)
            check((3..6).any { p[it] == verb }) { "Missing $verb at ${pose[0]} ${p.contentToString()}" }
            check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            return p[1]
        }
        fun deny(verb: Int, revision: Int? = null) {
            val p = page(3)
            check((3..6).none { p[it] == verb })
            val before = save()
            check(rt.waterRoad(sid, revision ?: p[1], verb, 0, reply) == 0)
            check(before.contentEquals(save()))
        }
        fun build(verb: Int) {
            val plan = checkNotNull(HomePlan.read(sid, 11, page(6), page(8), null))
            val quote = plan.actions.single { it.verb == verb }
            val orders = HomeOrders()
            check(orders.queue(plan, quote, sid, 11))
            val work = checkNotNull(orders.take(sid, 12))
            check(rt.waterRoad(sid, work.revision, work.verb, 0, reply) == 1)
            work.afterMask?.let { check(page(8)[10] == it) }
        }
        fun watch(boards: Int, stage: Int = 0) {
            val hom = page(HomesteadWindow.PAGE)
            val house = checkNotNull(HomesteadWindow().sample(sid, meta[0], meta[1]) {
                hom.copyInto(it)
                true
            })
            check(house.x == 42 && house.y == 6 && house.boards == boards)
            val post = boards == 1
            check(hom[18] == (if (post) HomesteadWindow.BANK else 0) &&
                house.bankOffset == (if (post) 4 else 0) && house.bankStage == stage) {
                "Bankwatch expected boards=$boards stage=$stage at ${pose[0]} ${hom.contentToString()}"
            }
            val batch = LumenQuadBatch(Bankwatch.LIMIT)
            Bankwatch.draw(batch, house, 256f, 96f, pose[0], pose[1], 32f, false, pose[0], pose[1], meta[0])
            check((batch.count > 0) == post && batch.dropped == 0)
            // The guest returns from the Market to Trail at this same post.
            // A flag on the way home is a bearing, never a remote catch.
            val state = IntArray(28)
            val wild = IntArray(28)
            check(rt.waterRoad(sid, 0, 0, 0, state) >= 0 && rt.waterRoad(sid, 0, 0, 0x574c4431, wild) == 0)
            val market = page(3)
            val tide = market.takeIf { page(96)[25] in 601..612 && it[27] and 512 != 0 }
            val cached = if (stage == 0) FieldChoice.nearby(market)
                else if (tide == null) FieldChoice.FISH else 0 // Deliberately one tile behind.
            val site = FieldChoice.trailSite(cached, tide, stage)
            val trail = RootsPanel(0, page(1), IntArray(0), IntArray(0), page(4), siteHint = site, tide = tide)
            val road = WaterRoad(state, sid, wild, trail, house = house)
            val key = FieldRibbon.forBank(road, pose[0], pose[1], meta[2] and 1L != 0L, true, sid)
            if (stage == 0) check(key == null) else {
                val dx = 46 - kotlin.math.floor(pose[0]).toInt()
                val expected = when {
                    dx == 0 -> "Open Trail"
                    stage == 1 -> "Trail · Sedge E $dx"
                    else -> "Trail · Bite E $dx"
                }
                check(key?.items?.single()?.label == expected && road.permits(17))
                check(FieldRibbon.forBank(road, pose[0], pose[1], true, true, 0L) == null)
                check(!road.quietField(true) && road.command(3) == "Cut down")
                check(road.permits(3) && FieldChoice.watchedCut(road))
                val hand = FieldChoice.best(road, Tile.AIR, false, false, site)
                check(FieldChoice.fishingHere(trail) == (dx == 0))
                check(if (dx == 0) hand == FieldChoice.FISH else hand != 3 && hand != FieldChoice.FISH)
                check(FieldChoice.best(road, Tile.AIR, true, true, site) != 3)
                check(FieldChoice.best(road, Tile.EARTH, false, true, site, validBuild = true) == FieldChoice.BUILD)
                check(FieldChoice.best(road, Tile.AIR, false, false, site, vault = true) == FieldChoice.VAULT)
            }
        }

        waitTicks(30)
        ledger(0, 0)
        for (verb in 120..123) act(1, verb)
        for (x in listOf(31, 34)) {
            walk(x)
            repeat(page(1)[19]) {
                act(1, 124)
                waitTicks(15)
            }
            waitTicks(30)
            act(1, 125)
        }
        walk(30)
        for (verb in listOf(163, 165, 165)) act(3, verb)
        for (stroke in 1..40) {
            step()
            when (val cut = rt.worldWorkMine(sid, meta[0], 29, 6)) {
                2 -> Unit
                3 -> break
                else -> error("Bankwatch bait cut $cut")
            }
        }
        ledger(1, 0)
        walk(42)
        build(215)
        build(218)
        watch(0)
        build(132)
        watch(1)
        // The live River walk starts at the cabin. Its first cast and
        // every step to the post belong to the player-facing controls.
        if (checkpoint != null) {
            ledger(1, 0)
            check(abs(pose[0] - 42.5) < .01 && abs(pose[1] + .72 - 6) < .08)
            check(page(3)[27] and 512 == 0)
            checkpoint(save())
        }
        fun checkPrompt(stage: Int) {
            watch(1, stage)
            val market = page(3)
            val desk = checkNotNull(MarketBook.read(market, page(113), stage))
            val field = RootsPanel(3, market, IntArray(0), IntArray(0), bankStage = stage)
            val stores = NightStores.read(rt, sid, true, false)
            check(("Sedge" in stores.market.first()) == (stage == 1))
            check(("Sedge" in desk.location) == (stage == 1))
            check(("amber flag" in field.status) == (stage == 1))
            if (stage == 2) check("bite" in field.title)
        }
        // Reclaiming the only board during a visit must end that watch.
        // Returning it should welcome Sedge back without restoring the line.
        walk(46)
        act(3, 169)
        walk(42)
        watch(1, 1)
        build(133)
        watch(0)
        step()
        build(132)
        watch(1)
        ledger(1, 0)

        // The neighbouring bank reaches the same float. It cannot steal
        // this cast or replace it with another one. Neither can the cabin.
        walk(46)
        checkPrompt(0)
        act(3, 169)
        checkPrompt(1)
        walk(45)
        deny(169)
        walk(42)
        watch(1, 1)
        waitTicks(120)
        watch(1, 2)
        deny(170)
        walk(45)
        deny(170)
        watch(1, 2)
        walk(46)
        checkPrompt(2)
        val bite = page(3)
        check((3..6).any { bite[it] == 170 })
        ledger(1, 0)
        reopen()
        ledger(1, 0)
        watch(1)
        waitTicks(10)
        check(169 in page(3).slice(3..6))
        deny(170, bite[1])
        deny(170)

        // Cast again, return to the house, wait for the signal and reel
        // once at the exact post. A repeated tap cannot pay a second light.
        act(3, 169)
        walk(42)
        watch(1, 1)
        waitTicks(120)
        watch(1, 2)
        walk(46)
        val paid = act(3, 170)
        deny(170, paid)
        ledger(0, 1)
        watch(1)
        reopen()
        ledger(0, 1)
        watch(1)
        deny(170)
        return "BANKWATCH_JNI_PASS seed=54 home=42,6 bank=46,6 boards=0,1,0,1 stages=0,1,2,0 " +
            "wrong=0 replay=0 moss=1,0 lumen=0,1 reopen=2"
    }
}
