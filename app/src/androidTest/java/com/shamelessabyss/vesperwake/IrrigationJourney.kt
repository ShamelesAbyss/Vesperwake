// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.util.Log
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign

/** Detached Tiny expedition through the ordinary JNI commands. The second
 * runtime receives only the saved world, with no shared survey or timers. */
internal object IrrigationJourney {
    private const val IRRIGATION = 107
    private const val IRG1 = 0x49524731
    private const val WICKWILLOW = 8
    private const val SAPLING = 1
    private const val MATURE = 2

    fun verify(runner: Instrumentation): String {
        if (!BuildConfig.EIDOLITH_NATIVE) return ""
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x2a2a2a2a2a2a2a2aL
            val start = checkNotNull(rt.forgeCreate(-121, UUID(id, id), 0, 1, null, IntArray(24)))
            var sid = rt.worldDecode(start)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(3)
            val page = IntArray(28)
            val scratch = IntArray(28)
            fun read(number: Int) {
                check(rt.waterRoad(sid, number, 0, RootsPanel.QUERY, page) == 0)
            }
            fun use(number: Int, verb: Int) {
                read(number)
                check(page[0] == RootsPanel.QUERY)
                val slot = (3..6).firstOrNull { page[it] == verb }
                    ?: error("Missing $verb at tick ${meta[0]} in ${page.contentToString()}")
                check(rt.waterRoad(sid, page[1], verb, slot + 3, scratch) == 1)
                check(rt.waterRoad(sid, page[1], verb, slot + 3, scratch) == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) {
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            }
            fun idle(ticks: Int) = repeat(ticks) { step() }
            fun grounded() = (meta[2] and 1L) != 0L
            fun walk(x: Int) {
                for (i in 0 until 1000) {
                    val dx = x + .5 - pose[0]
                    if (abs(dx) < .06) break
                    // Jump out of the one-tile drain opened by River 201.
                    val inDrain = floor(pose[0]).toInt() == 204 && (pose[1] + .72).roundToInt() == 7
                    step(sign(dx), inDrain && grounded())
                }
                idle(30)
                check(abs(x + .5 - pose[0]) < .06 && grounded()) {
                    "Failed to reach $x on Tiny -121 at ${pose.contentToString()}"
                }
            }
            fun stage(): Int {
                // At x206 the last seven words of strip 39 describe x205.
                read(39)
                check(page[21] == 205 && page[22] == 6 && page[24] == WICKWILLOW)
                return page[23]
            }
            fun reading(mode: Int, delay: Int) {
                read(IRRIGATION)
                check(page.slice(0..6) == listOf(IRG1, mode, 205, 6, WICKWILLOW, 2700, delay)) {
                    "Wickwillow reading ${page.contentToString()}"
                }
            }
            fun wheel(): List<Int> {
                read(4)
                check(page[15] == 201 && page[16] == 6 && (page[10] and 8) != 0)
                check(page[14] > 0 && page[27] > 0)
                // No Marsh Seal, knife or Chime is needed to tend this bank.
                val panel = RootsPanel(4, page, IntArray(0), IntArray(0), page)
                check(page[10] and 2 == 0 && page[23] == 0 && panel.bankCultivation)
                check(panel.waterStatus().contains("Grove for seeds"))
                val old = page.copyOf().apply { this[10] = this[10] and (1 shl 23).inv() }
                check(!RootsPanel(4, old, IntArray(0), IntArray(0), old).bankCultivation)
                return listOf(page[13], page[14], page[26], page[27])
            }

            idle(30)
            for (verb in 120..123) use(1, verb)
            walk(206)
            check(stage() == MATURE)
            read(IRRIGATION)
            check(page.all { it == 0 })
            repeat(3) {
                use(1, 124)
                idle(15)
            }
            idle(30)
            use(1, 125)
            reading(1, 2025)

            walk(201)
            use(4, 201)
            idle(6)
            read(4)
            check(page[14] == 0 && page[27] == 100) // still in transit
            idle(42)
            wheel()
            walk(206)
            val before = checkNotNull(rt.worldEncode())
            reading(2, 1350)
            check(before.contentEquals(rt.worldEncode()))
            val flow = wheel()
            val planted = meta[0]
            use(1, 126)
            check(wheel() == flow && stage() == SAPLING)
            read(IRRIGATION)
            check(page.all { it == 0 })

            idle(600)
            val flowing = wheel()
            val saved = checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            sid = rt.worldDecode(saved)
            check(sid > 0 && saved.contentEquals(rt.worldEncode()))
            check(stage() == SAPLING && wheel() == flowing)
            read(1)
            check(page[25] == 0) // no second seed on reload

            idle(749)
            check(meta[0] == planted + 1349 && stage() == SAPLING)
            idle(30) // first growth survey at or after the stored deadline
            check(stage() == MATURE)
            fun moss(): Int {
                val stock = IntArray(6)
                check(rt.worldReadSnapshot(DoubleArray(3), stock, LongArray(4)) == 0)
                return stock[1]
            }
            val turning = wheel()
            val mossBefore = moss()
            read(1)
            val quote = page.copyOf()
            read(160) // The resident strip covering 204 through 207.
            val grove = RootsPanel(1, quote, page.copyOf(), IntArray(0))
            val prune = (6..9).single { grove.verb(it) == 131 }
            check(grove.windfall && grove.label(prune) == "Prune +seed" && quote[25] == 0)
            use(1, 131)
            read(1)
            check(page[10] == 0 && page[25] == 1 && page[24] == quote[24] - 1)
            check(moss() == mossBefore + 2)
            check(RootsPanel.windfallReceipt(quote, page, mossBefore, moss()) != null)
            check(RootsPanel.windfallReceipt(quote, page, mossBefore, mossBefore) == null)
            val cut = checkNotNull(Shearlight.windfall(grove, page, mossBefore, 0, moss(), 0,
                sid, 9, 7, 1, meta[0], pose[0], pose[1]))
            read(160)
            check(cut.spent(page))
            check(wheel() == turning && stage() == SAPLING)
            val orchard = checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            sid = rt.worldDecode(orchard)
            check(sid > 0 && orchard.contentEquals(rt.worldEncode()))
            check(stage() == SAPLING && moss() == mossBefore + 2)
            read(1)
            check(page[25] == 1 && (3..6).none { page[it] == 131 })
            idle(30)
            read(IRRIGATION)
            check(page.slice(0..6) == listOf(IRG1, 2, 207, 6, WICKWILLOW, 2700, 1350))
            use(1, 126)
            read(1)
            check(page[25] == 0 && moss() == mossBefore + 2)
            read(160)
            check(cut.spent(page))
            check(page.slice(21..24) == listOf(207, 6, SAPLING, WICKWILLOW))
            Log.i("WorldForge", "IRRIGATION_JNI_PASS seed=-121 root=205,6 ambient=2025 wheel=1350 cold=1")
            return "WINDFALL_JNI_PASS seed=-121 roots=205,207 seeds=0,1,0 moss=+2 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
