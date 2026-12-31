// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.WorldSlots
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

/** One real touch on the spent western Bellcap, following the restored belt.
 * Keep a separate timeline so the three Sightline exposures remain independent. */
internal class GillTouch(private val test: Instrumentation, private val field: View,
    private val drawn: AtomicReference<DrawnPrisma>, private val folder: File) {
    private val stamp = System.currentTimeMillis()
    private val trace = File(folder, "$stamp.tsv")
    private val start = frame()
    private fun frame() = checkNotNull(drawn.get())
    private fun now() = SystemClock.uptimeMillis()
    private fun record(p: DrawnPrisma, event: String) {
        trace.appendText("${now()}\t${p.tick}\t${p.x}\t${p.y}\tnightfall\t$event\n")
    }

    private fun sameShoot(p: DrawnPrisma) {
        check(p.nativeSeed == 142L && p.grounded && abs(p.x + 21.5) <= .28 &&
            abs(p.y + .72 - 44) < .08 && p.x == start.x && p.y == start.y &&
            p.lumen == 1 && p.earth == 16 && p.stone == 8)
    }

    // The shoot only offers a useful saving during the first six seconds
    // after pruning. Resolve the verb by its live ID, never the old slot.
    private fun grove(offered: Boolean): Rect? {
        // The UI retires its old virtual nodes while a new road snapshot
        // is in flight. Only wait for a published strip. Never retry a tap.
        val until = now() + 500
        do {
            var hit: Rect? = null
            var available = false
            test.runOnMainSync {
                val nodes = field.accessibilityNodeProvider ?: return@runOnMainSync
                val line = nodes.createAccessibilityNodeInfo(45000)?.text?.toString() ?: return@runOnMainSync
                check("Sapling" in line && "Axe 23" in line && "Wood 0" in line && "Seeds 0" in line) { line }
                val key = nodes.createAccessibilityNodeInfo(40136)
                if (offered) {
                    check(key != null && key.isClickable && key.isEnabled && key.isVisibleToUser &&
                        key.text.toString() == "Feed 1 moss" && "grow sooner" in line) { line }
                    hit = Rect().also { key.getBoundsInScreen(it); check(!it.isEmpty) }
                } else check(key == null && "Stand clear" in line) { line }
                available = true
            }
            if (available) return hit
            SystemClock.sleep(8)
        } while (now() < until)
        error("Missing Grove ribbon at tick ${frame().tick}")
    }

    private fun waitForPayment(minTick: Long): DrawnPrisma {
        val limit = now() + 6000
        do {
            val p = frame()
            sameShoot(p)
            if (p.tick >= minTick && p.moss == 2 && p.velvetDrawn && p.mycelithFrame in 0..33) return p
            SystemClock.sleep(8)
        } while (now() < limit)
        error("Feed not presented by tick ${frame().tick}, moss=${frame().moss}")
    }

    // Bracket acquisition before encoding, which may outlast the entire cue.
    // These are submitted frames. A screenshot can show an older presentation.
    private inline fun <T> capture(name: String, inspect: (Bitmap, Long) -> T): T {
        val first = frame()
        val bitmap = checkNotNull(test.uiAutomation.takeScreenshot())
        val last = frame()
        try {
            sameShoot(first)
            sameShoot(last)
            check(first.moss == 2 && last.moss == 2 && last.tick >= first.tick)
            record(last, "capture $name ticks=${first.tick},${last.tick} moss=2")
            val file = File(folder, "$stamp-nightfall-gills-$name.png")
            check(file.createNewFile())
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            record(frame(), "image ${file.name}")
            val pixels = if (bitmap.config == Bitmap.Config.HARDWARE)
                checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) else bitmap
            try { return inspect(pixels, first.tick) }
            finally { if (pixels !== bitmap) pixels.recycle() }
        } finally { bitmap.recycle() }
    }

    fun verify(): String {
        sameShoot(start)
        val context = test.targetContext
        val slot = WorldSlot.SIX
        check(start.moss == 3 && expeditionPreferences(context).getString("active", null) == slot.name)
        check(trace.createNewFile())
        trace.writeText("uptime_ms\ttick\tx\ty\tleg\tevent\n")
        val at = checkNotNull(grove(true))
        val origin = IntArray(2)
        lateinit var camera: DoubleArray
        test.runOnMainSync {
            field.getLocationOnScreen(origin)
            origin[0] += field.width / 2
            origin[1] += field.height / 2
            camera = (field.tag as DoubleArray).copyOf(3)
        }
        check(grove(true) == at)
        val before = frame()
        sameShoot(before)
        check(before.moss == 3)
        record(before, "tap Feed 1 moss $at")
        val down = now()
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val touch = MotionEvent.obtain(down, now(), action, at.exactCenterX(), at.exactCenterY(), 0)
            touch.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(test.uiAutomation.injectInputEvent(touch, false)) } finally { touch.recycle() }
        }

        val paid = waitForPayment(before.tick + 1)
        record(paid, "paid moss=2")
        waitForPayment(paid.tick + 22)
        val observed = capture("paid") { first, exposure ->
            waitForPayment(paid.tick + GillPearls.TICKS + 6)
            grove(false)
            capture("settled") { last, _ ->
                var still = false
                test.runOnMainSync { still = camera.contentEquals((field.tag as DoubleArray).copyOf(3)) }
                val u = camera[0]
                val x = (origin[0] + (-21.5 - start.x - camera[1]) * u).roundToInt()
                val y = (origin[1] + (44 - start.y - camera[2]) * u).roundToInt()
                check(first.width == last.width && first.height == last.height && u > 0 &&
                    x > u && x + u < first.width && y > 2 * u && y < first.height)
                val glints = GillHighlights.count(x, y, u, first::getPixel, last::getPixel)
                val age = exposure - before.tick
                record(frame(), "shoot x=$x y=$y tile=$u highlights=$glints still=$still ticksSinceTap=$age")
                still && age in 1L until GillPearls.TICKS.toLong() && glints >= 2
            }
        }

        val opening = WorldSlots.inspect(slot, SlotDirectory(context.filesDir.toPath()).files(slot))
        val saved = checkNotNull(opening.world)
        check(opening.mayAutosave && saved.usesContinentalGenerator && saved.seed == 142L &&
            abs(saved.x - start.x) < .01 && saved.tile(-18, 43) == Tile.LUMEN &&
            saved.count(Tile.MOSS) == 2 && saved.count(Tile.LUMEN) == 1 &&
            saved.count(Tile.EARTH) == 16 && saved.count(Tile.STONE) == 8)
        val result = "GILL_FEED_TOUCH_PASS seed=142 receiver=-22,44 moss=3,2 lumen=1 axe=23 " +
            "lamp=-18,43 saved=1 taps=1 pearls=" + if (observed) "visible" else "unobserved"
        record(frame(), result)
        return result
    }
}

/** Count separate frost reflections near the projected five pearl heads.
 * The Hero, keeper and a slow compositor can mask a valid payment. A receipt
 * alone never counts as pixels. Ignore any frost still there after expiry. */
internal object GillHighlights {
    fun count(x: Int, y: Int, unit: Double,
              paid: (Int, Int) -> Int, settled: (Int, Int) -> Int): Int {
        val px = unit / 24.0
        fun frost(c: Int) = (c ushr 16 and 255) in 237..245 &&
            (c ushr 8 and 255) >= 251 && (c and 255) >= 247
        var heads = 0
        for (i in -2..2) {
            val left = x + (i * 7 * px).roundToInt()
            val top = y - ((29 - abs(i) - 1.75 * i * i) * px).roundToInt()
            val radius = (3 * px).roundToInt()
            var fresh = 0
            for (v in top - radius..top + radius) for (u in left - radius..left + radius) {
                if (frost(paid(u, v)) && !frost(settled(u, v))) fresh++
            }
            if (fresh >= 3) heads++
        }
        return heads
    }
}
