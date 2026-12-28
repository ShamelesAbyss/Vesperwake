// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import com.shamelessabyss.vesperwake.core.ControlProfile
import com.shamelessabyss.vesperwake.core.playTouchHeight
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/** Detached, measured deck for the pre-Activity native test. Android splits
 * the contacts. Keep a neutral thumb on Move through all three Jump taps. */
internal object ReliquaryGestures {
    data class Input(val axis: Double, val jump: Boolean)

    fun record(context: Context, wide: Boolean): List<Input> {
        val density = context.resources.displayMetrics.density
        val w = ((if (wide) 732 else 400) * density).roundToInt()
        val h = ((if (wide) 758 else 888) * density).roundToInt()
        val hud = MobileHud({}, { _, _ -> })
        hud.profile(ControlProfile(fixed = false, mirrored = wide))
        val pending = AtomicInteger()
        fun button() = Button(context)
        val jump = button().apply { jumpOnContact({ true }) { pending.incrementAndGet() } }
        val deck = NightDeck(context, HeroPreview(context, null, true), Hotbar(context, {}, {}),
            button(), button(), button(), jump, button(), button(), button(), button(), button(),
            button(), List(5) { button() }, AureliaCursor(context)) {
            hud.size(w, playTouchHeight(h, it.bottom, density), density)
        }
        deck.update(wide)
        val root = FrameLayout(context).apply {
            setMotionEventSplittingEnabled(true)
            addView(View(context).apply { setOnTouchListener { _, event -> hud.handle(event) } })
            addView(deck)
        }
        fun exact(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        root.measure(exact(w), exact(h))
        root.layout(0, 0, w, h)
        check(jump.width > 0 && jump.height > 0 && hud.touchesReady)
        val tape = mutableListOf<Input>()
        fun sample(held: Boolean, pressed: Boolean, moving: Boolean = false) {
            val intent = hud.intent
            val edges = pending.getAndSet(0)
            check(jump.isPressed == pressed && edges == if (pressed) 1 else 0)
            check(intent.moveHeld == held && !intent.aimHeld && !intent.mineRequested)
            check(intent.moveAxis == if (moving) 1.0 else 0.0)
            tape.add(Input(intent.moveAxis, edges == 1))
        }
        GenesisSmoke.TouchSession(root::dispatchTouchEvent).use { fingers ->
            val x = w * (if (wide) .81f else .19f)
            val y = h * .76f
            fingers.down(2, x, y)
            repeat(3) {
                fingers.down(9, jump.left + jump.width / 2f, jump.top + jump.height / 2f)
                sample(held = true, pressed = true)
                fingers.up(9)
                sample(held = true, pressed = false)
            }
            val radius = checkNotNull(hud.intent.moveStick).radius.toFloat()
            fingers.move(2 to (x + radius * 1.05f to y))
            sample(held = true, pressed = false, moving = true)
            fingers.up(2)
            sample(held = false, pressed = false)
        }
        return tape
    }
}
