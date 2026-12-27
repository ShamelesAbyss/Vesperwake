// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor

/** A detached Tiny expedition. Beyond 128 columns the chart must remember
 * the Net's design without promising its service from an old skyline. */
internal object VellumJourney {
    fun verify(runner: Instrumentation): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val id = 0x2323232323232323L
            val start = checkNotNull(rt.forgeCreate(83L, UUID(id, id), 0, 1, null, IntArray(24)))
            var sid = rt.worldDecode(start)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(3)
            val reply = IntArray(28)
            fun step(axis: Double = 0.0, jump: Boolean = false) {
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            }
            fun grounded() = meta[2] and 1L != 0L
            fun walk(x: Int) {
                var stuck = 0
                repeat(1350) {
                    val before = pose[0]
                    val dx = x + .5 - before
                    if (abs(dx) < .05 && grounded()) return
                    step((dx / .11).coerceIn(-1.0, 1.0), stuck == 1 && grounded())
                    if (grounded()) stuck = if (pose[0] == before) stuck + 1 else 0
                }
                error("Vellum walk to $x stalled at ${pose.contentToString()}")
            }
            fun pick(x: Int, y: Int) {
                repeat(32) {
                    step()
                    when (rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Vellum pick refused at $x,$y")
                    }
                }
                error("Vellum pick timed out at $x,$y")
            }
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun market(verb: Int) {
                val p = page(3)
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 0)
            }
            fun survey() = checkNotNull(SitePage().sample(sid, meta[0]) {
                rt.waterRoad(sid, SitePage.PAGE, 0, RootsPanel.QUERY, it) == 0
            })
            fun net() = HorizonWindow().sample(sid, meta[0], floor(pose[0]).toInt(),
                meta[1], page(SitePage.PAGE)[1], grounded()) {
                rt.waterRoad(sid, HorizonWindow.PAGE, 0, RootsPanel.QUERY, it) == 0
            }.singleOrNull { it.slot == 4 }

            repeat(30) { step() }
            check(survey().places.isEmpty() && page(SitePage.PAGE)[21] == 0)
            check(net()?.known == false)
            pick(310, 6)
            walk(384)
            market(169)
            repeat(120) { step() }
            market(174)
            check(page(113)[5] == 2)
            check(rt.worldPlace(sid, meta[0], 382, 4, 4) == 0)
            val paid = checkNotNull(net())
            check(paid.known && paid.restored && paid.variant == 2 && paid.socket == -1)
            check(page(113)[5] == 1)

            // Cut the moss lip and spend it as a step to climb inland.
            walk(352)
            pick(351, 4)
            step()
            step(jump = true)
            for (i in 1..15) {
                step()
                if (pose[1] + .72 < 5) break
            }
            check(rt.worldPlace(sid, meta[0], 352, 5, 1) == 0)
            walk(352)
            walk(255)
            check(net() == null && page(HorizonWindow.PAGE)[1] and 16 == 0)
            val away = page(SitePage.PAGE)
            val oldPin = survey().places.single { it.code == '5' }
            val save = checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt = EidolithNativeRuntime()
            check(rt.start())
            sid = rt.worldDecode(save)
            check(sid > 0 && save.contentEquals(rt.worldEncode()))
            check(net() == null && away.contentEquals(page(SitePage.PAGE)))
            val far = survey()
            check(far.current == null && far.sketch(oldPin) == null)
            val pin = far.places.single { it.code == '5' }
            val ink = checkNotNull(far.sketch(pin))
            check(ink.archived && ink.known && !ink.restored && ink.socket == 0)
            check(ink.variant == paid.variant && ink.x == paid.x && ink.y == paid.y)
            check(pin.x - floor(pose[0]).toInt() == 129)
            walk(pin.x)
            check(net() == paid && survey().current == pin)
            pick(382, 4)
            check(net()?.restored == false && page(113)[5] == 2)
            return "VELLUM_JNI_PASS seed=83 variant=2 far=129 cold=1"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
