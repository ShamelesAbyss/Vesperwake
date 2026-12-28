// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.WorldSlots
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sign

/** Continue the two live Lacewing captures. Leave the donor and its lamp
 * standing. Only the western Bellcap can owe this reward to the moth. */
internal class ShearlightJourney(
    private val test: Instrumentation, private val field: View,
    private val drawn: AtomicReference<DrawnPrisma>, private val log: (String) -> Unit
) {
    private val ui = test.uiAutomation
    private fun now() = SystemClock.uptimeMillis()
    private fun frame() = checkNotNull(drawn.get())
    private var down = 0L

    private fun finger(action: Int, x: Float, y: Float) {
        val time = now()
        if (action == MotionEvent.ACTION_DOWN) down = time
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try { check(ui.injectInputEvent(event, false)) } finally { event.recycle() }
    }

    private fun until(label: String, ready: () -> Boolean) {
        val limit = now() + 10000
        do {
            if (ready()) return
            SystemClock.sleep(12)
        } while (now() < limit)
        val p = frame()
        error("Waiting for $label at ${p.x},${p.y} tick=${p.tick} moss=${p.moss} lumen=${p.lumen}")
    }

    private fun walkWest() {
        val area = Rect()
        test.runOnMainSync {
            val pos = IntArray(2)
            field.getLocationOnScreen(pos)
            area.set(pos[0], pos[1], pos[0] + field.width, pos[1] + field.height)
        }
        val radius = minOf(ControlStore(test.targetContext).read().sizeDp * field.resources.displayMetrics.density,
            area.width() * .14f, area.height() * .17f)
        val x = area.left + area.width() * .20f
        val y = area.top + area.height() * .76f
        val target = -21.5
        repeat(5) {
            val offset = target - frame().x
            if (abs(offset) <= .28 && frame().grounded) return
            val direction = offset.sign.toFloat()
            var travel = 0f
            finger(MotionEvent.ACTION_DOWN, x, y)
            try {
                until("the west Bellcap") {
                    val remaining = (target - frame().x) * direction
                    if (remaining <= .13) return@until true
                    val strength = if (remaining > 1.0) .65f else .34f
                    if (travel != strength) {
                        travel = strength
                        finger(MotionEvent.ACTION_MOVE, x + radius * travel * direction, y)
                    }
                    false
                }
            } finally { finger(MotionEvent.ACTION_UP, x + radius * travel * direction, y) }
            val released = frame().tick
            until("stick release") { frame().tick >= released + 10 }
        }
        check(abs(target - frame().x) <= .28 && frame().grounded)
    }

    // Read both nodes from one published Vulkan ribbon. Resolve the action
    // by verb, since other actions can reflow when the shoot appears.
    private fun ribbon(): Pair<String, Rect?> {
        var label = ""
        var prune: Rect? = null
        test.runOnMainSync {
            val nodes = field.accessibilityNodeProvider ?: return@runOnMainSync
            label = nodes.createAccessibilityNodeInfo(45000)?.text?.toString().orEmpty()
            val button = nodes.createAccessibilityNodeInfo(40131)
            if (button != null) {
                check(button.isClickable && button.isEnabled && button.text.toString() == "Prune +Lumen")
                prune = Rect().also { button.getBoundsInScreen(it) }
            }
        }
        return label to prune
    }

    fun verify(): String {
        val context = test.targetContext
        check(expeditionPreferences(context).getString("active", null) == WorldSlot.SIX.name)
        val initial = frame()
        check(initial.nativeSeed == 142L && initial.moss == 1 && initial.lumen == 0 &&
            initial.earth == 16 && initial.stone == 8)
        walkWest()
        BankJourney(test, ::finger, log).open("Grove")
        var target: Rect? = null
        var since = 0L
        until("the Lacewing pruning offer") {
            val (label, hit) = ribbon()
            if (hit != target) { target = hit; since = frame().tick }
            hit != null && !hit.isEmpty && frame().tick - since >= 3 &&
                "Lacewing from east" in label && "3 of 3" in label && "Axe 24" in label
        }
        val at = checkNotNull(target)
        val before = frame()
        check(abs(before.x + 21.5) <= .28 && abs(before.y + .72 - 44) < .08 && before.grounded)
        check(before.heroSlot !in 234..241 && before.moss == 1 && before.lumen == 0)
        log("tap Prune +Lumen $at")
        finger(MotionEvent.ACTION_DOWN, at.exactCenterX(), at.exactCenterY())
        finger(MotionEvent.ACTION_UP, at.exactCenterX(), at.exactCenterY())

        // The whole reach may fit between presentations on a slow guest.
        // Require the lasting consequences even when no cel was sampled.
        var observed: Int? = null
        until("paid pruning and a spent shoot") {
            val p = frame()
            check(p.nativeSeed == 142L && p.grounded && p.x == before.x && p.y == before.y &&
                p.earth == initial.earth && p.stone == initial.stone)
            if (p.heroSlot in 234..241) {
                check(p.moss == 3 && p.lumen == 1)
                if (observed == null) observed = p.heroSlot
            }
            if (p.moss != 3 || p.lumen != 1 || p.tick < before.tick + 24 ||
                p.heroSlot < -1 || p.heroSlot in 234..241) return@until false
            val (label, hit) = ribbon()
            hit == null && "Sapling" in label && "Axe 23" in label &&
                "Wood 0" in label && "Seeds 0" in label
        }
        val slot = WorldSlot.SIX
        val opening = WorldSlots.inspect(slot, SlotDirectory(context.filesDir.toPath()).files(slot))
        val saved = checkNotNull(opening.world)
        check(opening.mayAutosave && saved.usesContinentalGenerator && saved.seed == 142L &&
            abs(saved.x - before.x) < .01 && saved.tile(-18, 43) == Tile.LUMEN &&
            saved.count(Tile.MOSS) == 3 && saved.count(Tile.LUMEN) == 1 &&
            saved.count(Tile.EARTH) == 16 && saved.count(Tile.STONE) == 8)
        val receipt = "SHEARLIGHT_HARVEST_PASS seed=142 receiver=-22,44 moss=1,3 lumen=0,1 axe=24,23 " +
            "sapling=1 lamp=-18,43 saved=1 heroSlot=${observed ?: "unobserved"}"
        log(receipt)
        return receipt
    }
}
