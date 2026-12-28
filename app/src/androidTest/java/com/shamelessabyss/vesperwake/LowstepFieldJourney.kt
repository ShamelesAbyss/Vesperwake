// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.shamelessabyss.vesperwake.core.ControlProfile
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONObject

/** Use the live Whalefall landing and its existing standing picture. Hold
 * the move stick down through a breath, then release it without walking,
 * mining or dropping through the ordinary stone under the Hero. */
internal object LowstepFieldJourney {
    fun verify(test: Instrumentation, activity: MainActivity, field: View,
               drawn: AtomicReference<DrawnPrisma>, folder: File, stamp: Long,
               log: (String) -> Unit): String {
        fun standing(p: DrawnPrisma) = p.heroSlot in 12..17 || p.heroSlot in 216..221
        val start = checkNotNull(drawn.get())
        check(start.nativeSeed == 142L && start.grounded && start.fossilStage == 2 &&
            abs(start.x + 8.5) < .03 && abs(start.y + .72 - 44) < .08 && standing(start))
        fun pose(): DrawnPrisma {
            val p = checkNotNull(drawn.get())
            check(p.grounded && p.nativeSeed == start.nativeSeed && p.fossilStage == 2 &&
                abs(p.x - start.x) < .01 && abs(p.y - start.y) < .01 && p.miningProgress == 0f &&
                p.moss == start.moss && p.earth == start.earth && p.stone == start.stone && p.lumen == start.lumen)
            return p
        }

        val area = Rect()
        val helmet = Rect()
        var unit = 0.0
        test.runOnMainSync {
            val a = field.tag as DoubleArray
            val pos = IntArray(2)
            field.getLocationOnScreen(pos)
            area.set(pos[0], pos[1], pos[0] + field.width, pos[1] + field.height)
            unit = a[0]
            val cx = area.exactCenterX() - a[1] * unit
            val cy = area.exactCenterY() - a[2] * unit
            helmet.set((cx - .5 * unit).roundToInt(), (cy - .74 * unit).roundToInt(),
                (cx + .5 * unit).roundToInt(), (cy + .32 * unit).roundToInt())
            check(unit > 0 && area.contains(helmet))
        }
        fun crown(name: String): Int {
            val image = checkNotNull(BitmapFactory.decodeFile(File(folder, "$stamp-nightfall-$name.png").path))
            try {
                // The default Hero's silver crest is a horizontal row over
                // the visor. Ignore single glints and the amber lamp nearby.
                for (y in helmet.top until helmet.bottom) {
                    var run = 0
                    for (x in helmet.left until helmet.right) {
                        val c = image.getPixel(x, y)
                        if (abs((c ushr 16 and 255) - 183) <= 4 && abs((c ushr 8 and 255) - 177) <= 4 &&
                            abs((c and 255) - 179) <= 4) run++ else run = 0
                        if (run >= maxOf(3, (.15 * unit).roundToInt())) return y
                    }
                }
                error("Missing silver crown in $name at $helmet")
            } finally { image.recycle() }
        }
        val high = crown("whalefall")
        fun presents(): LongArray {
            var data = ""
            test.runOnMainSync { data = activity.buildEidolithDiagnosticsJson() }
            val vk = JSONObject(data).getJSONObject("renderer_backend").getJSONObject("lumen")
            check(vk.getBoolean("proven_direct_vulkan") && vk.getLong("dropped_critical_quads") == 0L)
            return longArrayOf(1, vk.getLong("request_epoch"), vk.getLong("surface_generation"),
                vk.getLong("frames_presented_this_gen"))
        }
        val ui = test.uiAutomation
        val x = area.left + .20f * area.width()
        val y = area.top + .76f * area.height()
        val radius = minOf(ControlProfile().sizeDp * field.resources.displayMetrics.density,
            area.width() * .14f, area.height() * .17f)
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int, dy: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y + dy, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(ui.injectInputEvent(event, false)) } finally { event.recycle() }
        }

        var first: DrawnPrisma? = null
        var second: DrawnPrisma? = null
        var presented = NightPresentation()
        var end = -1L
        val release: Long
        touch(MotionEvent.ACTION_DOWN, 0f)
        try {
            touch(MotionEvent.ACTION_MOVE, radius)
            while (SystemClock.uptimeMillis() - down < 9000) {
                val p = pose()
                if (p.tick > start.tick && p.heroSlot in 180..183) {
                    val a = first
                    if (a == null) first = p
                    else if (p.tick > a.tick && p.heroSlot != a.heroSlot && second == null) second = p
                    // The two deep breathing poses clear even the lowest
                    // standing lantern pose by at least nine texels. Flush
                    // any shallower listening pose from the staging slots.
                    if (p.heroSlot !in 180..181) {
                        if (presented.start >= 0) presented = NightPresentation()
                    } else if (presented.start < 0) {
                        presented.ready(true, presents())
                    } else if (a != null && second != null && p.tick >= a.tick + 12) {
                        val proof = presents()
                        if (presented.ready(true, proof)) {
                            end = proof[3]
                            break
                        }
                    }
                } else check(first == null) { "Lost crouch on tick ${p.tick}" }
                SystemClock.sleep(24)
            }
            check(end >= 0 && pose().heroSlot in 180..183) { "Missing sustained Lowstep on the lit ledge" }
            val image = checkNotNull(ui.takeScreenshot())
            try {
                val file = File(folder, "$stamp-nightfall-lowstep.png")
                check(file.createNewFile())
                file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                log("image ${file.name}")
            } finally { image.recycle() }
            release = pose().also { check(it.heroSlot in 180..183) }.tick
        } finally { touch(MotionEvent.ACTION_UP, radius) }

        val low = crown("lowstep")
        // Tallow alone moves at most five texels (5/32 of a tile).
        check((low - high) / unit in 0.22..0.56) { "Crown moved from $high to $low at $unit px/tile" }
        fun lantern(): String {
            val deadline = SystemClock.uptimeMillis() + 16000
            var firstLift: DrawnPrisma? = null
            val guard = NightPresentation()
            while (SystemClock.uptimeMillis() < deadline) {
                val p = pose()
                if (p.heroSlot in 216..219) firstLift = p
                if (p.heroSlot in 220..221) {
                    val a = firstLift
                    val proof = presents()
                    if (guard.ready(true, proof) && a != null && p.tick - a.tick in 1L..50L) {
                        val frame = checkNotNull(ui.takeScreenshot())
                        try {
                            val file = File(folder, "$stamp-nightfall-tallow.png")
                            check(file.createNewFile())
                            file.outputStream().use { check(frame.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            log("image ${file.name}")
                        } finally { frame.recycle() }
                        return "TALLOW_DRAW_PASS seed=142 floor=44 first=${a.heroSlot} raised=${p.heroSlot} " +
                            "ticks=${a.tick},${p.tick} presents=${guard.start}..${proof[3]}"
                    }
                } else if (guard.start >= 0) guard.ready(false, longArrayOf())
                SystemClock.sleep(20)
            }
            error("No lamp lift after releasing Lowstep")
        }
        val limit = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < limit) {
            val p = pose()
            if (p.tick > release && standing(p)) {
                val a = checkNotNull(first)
                val b = checkNotNull(second)
                val line = "LOWSTEP_DRAW_PASS seed=142 floor=44 first=${a.heroSlot} next=${b.heroSlot} " +
                    "idle=${p.heroSlot} crown=$high,$low scale=$unit presents=${presented.start}..$end " +
                    "ticks=${a.tick},${b.tick},$release,${p.tick}"
                log(line)
                val lift=lantern()
                log(lift)
                return "$line\n$lift"
            }
            SystemClock.sleep(24)
        }
        error("Hero remained low after the move stick was released")
    }
}
