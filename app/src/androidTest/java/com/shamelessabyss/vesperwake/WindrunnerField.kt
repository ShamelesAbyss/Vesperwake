// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** One continuous thumb contact after the Yew shot and Guard. The paid
 * archer mined the square at 53, so take the level path west from 52. */
internal class WindrunnerField(
    private val test: Instrumentation,
    private val field: View,
    private val drawn: AtomicReference<DrawnPrisma>
) {
    fun verify(capture: File, log: (String) -> Unit): String {
        val area = Rect()
        var radius = 0f
        test.runOnMainSync {
            val profile = ControlStore(test.targetContext).read()
            check(field.isShown && field.hasWindowFocus() && !profile.fixed && !profile.mirrored)
            val pos = IntArray(2)
            field.getLocationOnScreen(pos)
            area.set(pos[0], pos[1], pos[0] + field.width, pos[1] + field.height)
            radius = minOf(profile.sizeDp * field.resources.displayMetrics.density,
                area.width() * .14f, area.height() * .17f)
        }
        check(!area.isEmpty && radius > 0f)
        val start = checkNotNull(drawn.get())
        check(start.nativeSeed == 142L && abs(start.x - 52.5) < .08 && abs(start.y + .72 - 2) < .08)
        val trace = mutableListOf<String>()
        fun sample(label: String, after: DrawnPrisma, accept: (DrawnPrisma) -> Boolean): DrawnPrisma {
            val deadline = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < deadline) {
                val p = checkNotNull(drawn.get())
                if (p.tick > after.tick) {
                    check(p.nativeSeed == start.nativeSeed && p.grounded && abs(p.y - start.y) < .02 &&
                        p.x in 41.4..52.6 && p.weaponDrawn && p.mineMode) {
                        "Left the west path during $label at ${p.tick} x=${p.x} y=${p.y} slot=${p.heroSlot}"
                    }
                    check(p.moss == start.moss && p.earth == start.earth &&
                        p.stone == start.stone && p.lumen == start.lumen)
                    if (accept(p)) {
                        trace.add("windrunner $label tick=${p.tick} x=${p.x} y=${p.y} heroSlot=${p.heroSlot}")
                        return p
                    }
                }
                SystemClock.sleep(4)
            }
            error("No Windrunner $label after ${after.tick} at ${drawn.get()?.heroSlot}")
        }

        val idle = sample("idle", start, GuardRun::standing)
        val x = area.left + area.width() * .20f
        val y = area.top + area.height() * .76f
        val ui = test.uiAutomation
        var image: Bitmap? = null
        try {
            val walk: DrawnPrisma
            val run: DrawnPrisma
            val next: DrawnPrisma
            val ease: DrawnPrisma
            GenesisSmoke.TouchSession { ui.injectInputEvent(it, false) }.use { fingers ->
                fun west(amount: Float) = fingers.move(2 to (x - radius * amount to y))
                fingers.down(2, x, y)
                west(.41f)
                walk = sample("walk", idle) { it.heroSlot in 18..29 && idle.x - it.x > .15 }
                west(1f)
                run = sample("sprint", walk) {
                    it.heroSlot in 299..310 && it.tick >= walk.tick + 9 && walk.x - it.x > .85
                }
                next = sample("sprint-next", run) {
                    it.heroSlot in 299..310 && it.heroSlot != run.heroSlot && run.x - it.x > .3
                }
                check((run.x - next.x) / (next.tick - run.tick) in .09.. .115)
                // Capture while still running. The compositor may advance
                // beyond the trigger pose. Defer compression until stopped.
                image = checkNotNull(ui.takeScreenshot())
                west(.43f)
                ease = sample("ease", next) { it.heroSlot in 18..29 && next.x - it.x > .12 }
                fingers.up(2)
            }
            val rest = sample("released", ease, GuardRun::standing)
            val stop = sample("stopped", rest) {
                it.tick >= rest.tick + 4 && GuardRun.standing(it) && abs(it.x - rest.x) < .001
            }
            check(capture.createNewFile())
            capture.outputStream().use { check(checkNotNull(image).compress(Bitmap.CompressFormat.PNG, 100, it)) }
            log("image ${capture.name}")
            return "WINDRUN_DRAW_PASS seed=142 floor=2 west=1 walk=${walk.heroSlot} " +
                "sprint=${run.heroSlot},${next.heroSlot} ease=${ease.heroSlot} stop=${stop.heroSlot} stock=unchanged"
        } finally {
            image?.recycle()
            trace.forEach(log)
        }
    }
}
