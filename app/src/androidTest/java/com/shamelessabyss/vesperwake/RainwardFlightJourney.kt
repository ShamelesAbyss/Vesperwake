// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs

/** Observe a live flight from ordinary Tiny spawn. Only the game clock advances.
 * No detached animal, supplied pose, terrain edits, or access to player slots. */
internal object RainwardFlightJourney {
    private const val FLT1 = 0x464c5431
    private const val WLF1 = 0x574c4631

    private data class Route(
        val seed: Long, val start: Int, val landing: Int, val end: Int, val afterReopen: Int,
        val species: Int, val origin: Int, val homeX: Int, val homeY: Int,
        val siteX: Int, val siteY: Int, val food: Int,
    )

    fun verify(runner: Instrumentation) {
        if (!BuildConfig.EIDOLITH_NATIVE) return
        val owl = Route(50, 69, 489, 993, 621, 28, 12, 127, 1, 141, 2, 1)
        val moth = Route(-58, 66, 462, 954, 534, 20, 8, -307, -19, -320, -18, 111)
        for (route in listOf(owl, moth)) {
            val checkpoint = detached(runner) { runtime -> observe(runtime, route) }
            detached(runner) { runtime ->
                val run = Field(runtime, checkpoint)
                check(run.page().all { it == 0 })
                repeat(route.afterReopen - 150) { run.tick() }
                val landed = run.page()
                check(landed[1] == 2)
                val mark = checkNotNull(FlightReading.read(landed))
                check("Feeding" in mark.heading && "Windgrass" in mark.detail && mark.progress == 1f)
                run.verifyActor(landed, route)
                run.verifySite(landed, route)
            }
        }
        android.util.Log.i("Rainward", "RAINWARD_FLIGHT_JNI_PASS seeds=50,-58 arrivals=489,462 reopen=621,534")
    }

    private fun <T> detached(runner: Instrumentation, block: (EidolithNativeRuntime) -> T): T {
        val runtime = EidolithNativeRuntime()
        try {
            check(runtime.start())
            return block(runtime)
        } finally {
            runner.runOnMainSync { runtime.close() }
        }
    }

    private fun observe(runtime: EidolithNativeRuntime, r: Route): ByteArray {
        val id = 0x4949494949494949L
        val initial = checkNotNull(runtime.forgeCreate(r.seed, UUID(id, id), 0, 1, null, IntArray(24)))
        val run = Field(runtime, initial)
        var checkpoint: ByteArray? = null
        var previous: IntArray? = null
        var changes = 0
        var crossed = false
        for (t in 1..r.end) {
            run.tick()
            if (t % 3 != 0) continue
            val p = run.page()
            if (t < r.start || t == r.end) {
                check(p.all { it == 0 })
                continue
            }
            val phase = when {
                t < r.landing -> 1
                t < r.landing + 156 -> 2
                else -> 3
            }
            check(p[0] == FLT1 && p[1] == phase && p[12] == t - r.start) {
                "Flight seed ${r.seed} tick $t ${p.toList()}"
            }
            check(p.slice(2..8) == listOf(r.species, r.origin, 11, r.homeX, r.homeY, r.siteX, r.siteY))
            check(p[11] == r.food && p[13] in 5..12 && (14..27).all { p[it] == 0 })
            val mark = checkNotNull(FlightReading.read(p))
            check(mark.owl == (r.species == 28))
            check(mark.west == (if (phase == 3) r.homeX < r.siteX else r.homeX > r.siteX))
            check(mark.progress in 0f..1f && "Windgrass" in mark.detail)
            if (t == r.start) check(p[13] == r.origin)
            if (p[13] == 11) crossed = true
            if (t == r.landing) run.verifySite(p, r)
            previous?.let { old ->
                val distance = abs(p[9] - old[9]) + abs(p[10] - old[10])
                check(distance <= 3)
                if (distance > 0) changes++
            }
            if (t % 30 == 0 || previous?.get(1) != phase) run.verifyActor(p, r)
            if (t == 150) {
                val bytes = checkNotNull(runtime.worldEncode())
                repeat(5) { check(p.contentEquals(run.page())) }
                check(bytes.contentEquals(runtime.worldEncode()))
                checkpoint = bytes
            }
            previous = p
        }
        // The holdout moth yields to its local sprig on reaching its home
        // column. Only the owl makes the full descent to its original perch.
        val last = checkNotNull(previous)
        check(changes > 90 && crossed && last[13] == r.origin)
        check(Math.floorDiv(last[9], 16) == r.homeX)
        if (r.species == 28) check(last[9] == 16 * r.homeX + 8 && last[10] == 16 * (r.homeY - 3) + 8)
        return checkNotNull(checkpoint)
    }

    private class Field(private val rt: EidolithNativeRuntime, bytes: ByteArray) {
        private val sid = rt.worldDecode(bytes)
        private val pose = DoubleArray(3)
        private val meta = LongArray(3)
        init { check(sid > 0 && bytes.contentEquals(rt.worldEncode())) }

        fun tick() {
            check(rt.worldStepTick(0.0, false, pose, meta) >= 0)
        }

        fun page() = IntArray(28).also { check(rt.waterRoad(sid, 109, 0, RootsPanel.QUERY, it) == 0) }

        fun verifySite(p: IntArray, r: Route) {
            check(p[0] == FLT1 && p[1] == 2 && p[13] == 11 && p[11] == r.food)
            check(p[7] == r.siteX && p[8] == r.siteY)
            check(p[9] == 16 * r.siteX + 8 && p[10] == 16 * (r.siteY - 1) + 8)
            check(rt.worldElevation(r.siteX) == r.siteY)
            check(rt.worldTile(r.siteX, r.siteY - 1) == 0 && rt.worldTile(r.siteX, r.siteY) in 1..3)
        }

        fun verifyActor(p: IntArray, r: Route) {
            val rows = IntArray(28)
            var count = 0
            repeat(5) { index ->
                check(rt.waterRoad(sid, index, 0, WLF1, rows) == 0 && rows[0] == WLF1)
                for (j in 1 until rows.size step 9) {
                    if (rows[j] != r.species || rows[j + 7] != r.homeX || rows[j + 8] != r.homeY) continue
                    check(rows[j + 1] == p[9] && rows[j + 2] == p[10])
                    if (p[1] == 2) check(rows[j + 4] == if (r.food == 1) 4 else 11)
                    count++
                }
            }
            check(count == 1)
        }
    }
}
