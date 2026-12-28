// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.PointF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import org.json.JSONObject

/** Real Jump touches in the reopened narrow shaft. The Vulkan mailbox
 * publishes the submitted Hero quad and Rust position together. */
internal class UndertowField(
    private val test: Instrumentation,
    private val activity: MainActivity,
    private val field: View
) {
    private val drawn = AtomicReference<DrawnPrisma>()

    private fun lumen(): JSONObject {
        lateinit var report: String
        test.runOnMainSync { report = activity.buildEidolithDiagnosticsJson() }
        return JSONObject(report).getJSONObject("renderer_backend").getJSONObject("lumen").also {
            check(it.getBoolean("proven_direct_vulkan") && it.getLong("dropped_critical_quads") == 0L)
            check(it.getLong("surface_generation") == it.getLong("proven_generation"))
        }
    }

    private fun idle(): DrawnPrisma {
        val start = SystemClock.uptimeMillis()
        val prior = drawn.get()?.tick ?: -1L
        var first = -1L
        while (SystemClock.uptimeMillis() - start < 15000) {
            val p = drawn.get()
            if (p != null && p.tick > prior && p.nativeSeed == 38L && p.grounded &&
                p.heroSlot in 136..137 && abs(p.x + 130.5) < .02 && abs(p.y + .72 - 5) < .1) {
                if (first < 0) first = p.tick
                if (p.tick >= first + 4) return p
            }
            SystemClock.sleep(8)
        }
        val last = drawn.get()
        error("No live flooded shaft at floor 5. Seed=${last?.nativeSeed} x=${last?.x} y=${last?.y} slot=${last?.heroSlot}")
    }

    fun observe(jump: PointF): String {
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT)
        val file = File(test.targetContext.filesDir, "journey/undertow.tsv")
        file.writeText("jump\telapsed_ms\ttick\tseed\tx\ty\tgrounded\thero_slot\n")
        test.runOnMainSync {
            check(field.isAttachedToWindow && field.getTag(R.id.vesper_prisma_proof) == null)
            field.setTag(R.id.vesper_prisma_proof, drawn)
        }
        try {
            val ui = test.uiAutomation
            for (attempt in 1..3) {
                val before = lumen()
                val origin = idle()
                val rows = StringBuilder()
                var last = origin
                var rise = -1
                var fall = -1
                var height = 0.0
                var airborne = false
                var settled = false
                fun record(p: DrawnPrisma) {
                    check(p.nativeSeed == 38L && abs(p.x - origin.x) < .02 && p.y.isFinite())
                    check(p.moss == 1 && p.earth == 7 && p.stone == 5 && p.lumen == 0)
                    rows.append("$attempt\t${SystemClock.elapsedRealtime()}\t${p.tick}\t${p.nativeSeed}\t" +
                        "${p.x}\t${p.y}\t${p.grounded}\t${p.heroSlot}\n")
                }
                record(origin)
                val down = SystemClock.uptimeMillis()
                fun touch(action: Int) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, jump.x, jump.y, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { check(ui.injectInputEvent(event, false)) } finally { event.recycle() }
                }
                touch(MotionEvent.ACTION_DOWN)
                var held = true
                try {
                    // No synchronous UI queries, screenshots or disk writes mid-stroke.
                    while (SystemClock.uptimeMillis() - down < 8000 && !settled) {
                        val p = checkNotNull(drawn.get())
                        if (p.tick != last.tick) {
                            check(p.tick > last.tick)
                            record(p)
                            if (!p.grounded) {
                                airborne = true
                                height = maxOf(height, origin.y - p.y)
                                if (rise < 0 && p.heroSlot in 266..271 && p.y < last.y) rise = p.heroSlot
                                if (rise >= 0 && fall < 0 && p.heroSlot in 272..277 && p.y > last.y) fall = p.heroSlot
                            } else if (airborne && p.heroSlot in 136..137 && abs(p.y - origin.y) < .15) {
                                settled = true
                            }
                            last = p
                        }
                        if (held && (airborne || SystemClock.uptimeMillis() - down > 150)) {
                            touch(MotionEvent.ACTION_UP)
                            held = false
                        }
                        SystemClock.sleep(4)
                    }
                } finally {
                    if (held) touch(MotionEvent.ACTION_UP)
                    file.appendText(rows.toString())
                }
                check(settled) { "Undertow jump $attempt did not leave and return to wet idle" }
                // A slow renderer may miss one leg. Never pool poses across jumps.
                if (rise < 0 || fall < 0 || height <= 1.2) continue
                val after = lumen()
                check(after.getLong("surface_generation") == before.getLong("surface_generation"))
                check(after.getLong("actual_presents_accepted") > before.getLong("actual_presents_accepted"))
                return "UNDERTOW_DRAW_PASS seed=38 floor=5 jump=$attempt rise=$rise fall=$fall settled=1"
            }
            error("No complete submerged rise and fall in undertow.tsv")
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof, null) }
        }
    }
}
