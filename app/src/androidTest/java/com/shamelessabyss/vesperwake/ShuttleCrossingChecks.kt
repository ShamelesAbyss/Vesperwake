// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Cross a real one-tile cut in Tiny 50. The board is a route to the
 * stump. Only the companion at the stump can shorten growth here. */
internal object ShuttleCrossingChecks {
    private const val GAP = 167
    private const val FLOOR = 7
    private const val STUMP = 170

    private fun PathlightJourney.Field.window() = checkNotNull(BuildWindow.read { page(it) })

    private fun PathlightJourney.Field.checkDeck() {
        val built = window()
        check(built.stock[6] == 9 && built.capture(GAP, FLOOR) == BuildWindow.PLATFORM)
    }

    fun plant(rt: EidolithNativeRuntime, field: PathlightJourney.Field): ByteArray = with(field) {
        val start = page(106)
        check(start[16] == 166 * 16 && start[17] == FLOOR * 16 - 8)
        check(rt.worldTile(GAP, FLOOR) == 1 && rt.worldWorkMine(sid, 651L, GAP, FLOOR) == 3)
        val plan = window()
        val cell = plan.index(GAP, FLOOR)
        check(plan.stock[6] == 10 && plan.status(cell, BuildWindow.PLATFORM) == 0)
        val board = (BuildWindow.PLATFORM shl 10) or cell
        check(act(plan.revision, BuildWindow.EDIT, board) == 1)
        check(act(plan.revision, BuildWindow.EDIT, board) == 0)
        check(rt.worldTile(GAP, FLOOR) == 0)
        checkDeck()

        var west = false
        var crossed = false
        var previous = start[16]
        var earlier: IntArray? = null
        for (elapsed in 1..440) {
            step()
            val child = page(106)
            val x = Math.floorDiv(child[16], 16)
            check(kotlin.math.abs(child[16] - previous) <= 4) { "Fawn jumped at +$elapsed" }
            previous = child[16]
            val quote = page(107)
            check(quote[0] == 0x49524731 && quote[2] == STUMP && quote[3] == FLOOR &&
                quote[4] == 12 && quote[5] == 2280)
            if (x == STUMP) {
                val here = bond()
                check(crossed && here.slice(8..14) == listOf(STUMP, 6, STUMP, FLOOR, 126, 2, 1))
                verifyGuide(here, arrived = true)
                check(quote[1] == 3 && quote[6] == 1520)
                check("Companion" in checkNotNull(PlantingWindow.read(quote)).message)
                val original = save()
                check(act(checkNotNull(earlier)[1], 126, 6) == 0 && save().contentEquals(original))
                check(page(1)[25] == 1)
                grove(126)
                check(poplar() == 1 && page(107).all { it == 0 })
                return@with save()
            }
            check(quote[1] == 0 && quote[6] == 2280) { "Bonus before arrival at +$elapsed, fawn x=$x" }
            if (x == 164) west = true
            if (x == GAP && !crossed) {
                val passing = bond()
                check(west && child[17] == FLOOR * 16 - 8)
                check(passing.slice(8..14) == listOf(GAP, 6, STUMP, FLOOR, 126, 2, 0))
                verifyGuide(passing, arrived = false)
                check("Companion" !in checkNotNull(PlantingWindow.read(quote)).message)
                earlier = page(1).also { check(it[3] == 126 && it[25] == 1) }
                crossed = true
            }
        }
        error("Tiny 50 guide never reached the stump after crossing $GAP")
    }

    fun reopen(field: PathlightJourney.Field) = with(field) {
        checkDeck()
        check(bond()[15] == 20 && poplar() == 1)
        repeat(1519) { step() }
        check(poplar() == 1)
        repeat(31) { step() }
        check(poplar() == 2 && page(1)[25] == 0)
        android.util.Log.i("Pathlight", "SHUTTLE_CROSSING_JNI_PASS seed=50 deck=167,7 stump=170,7 cycle=2280,1520 cold=1")
    }
}
