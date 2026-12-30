// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.ControlProfile
import com.shamelessabyss.vesperwake.core.playTouchHeight
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/** Detached, measured deck for the pre-Activity native test. Android splits
 * the contacts. Keep a neutral thumb on Move through all three Jump taps. */
internal object ReliquaryGestures {
    data class Input(val axis: Double, val jump: Boolean)

    // A live reading may last only a few frames. It must never outlive
    // the control generation, become an action, or move a held button.
    private class CueButton(context:Context):Button(context) {
        var ticks=0
        // Supply just the window signals a detached test deck lacks.
        override fun isShown()=true
        override fun hasWindowFocus()=true
        override fun performHapticFeedback(effect:Int):Boolean {
            check(effect==android.view.HapticFeedbackConstants.CLOCK_TICK)
            ticks++
            return true
        }
    }

    private fun silkState(deck:NightDeck,jump:CueButton,held:Boolean) {
        val bounds=android.graphics.Rect().also(jump::getHitRect)
        val trail=IntArray(28).apply { this[27]=0x54524c31; this[10]=3 }
        val health=IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=100 }
        val root=RootsPanel(0,health,IntArray(0),IntArray(0))
        fun scene(signal:Int):WaterRoad {
            val p=IntArray(28)
            intArrayOf(0x56454c31,-19,44,-1,-24,34,36,-18,43,1,15,10,signal).copyInto(p,15)
            return WaterRoad(trail,7,IntArray(28),root,velvet=Velvetdeep.read(p))
        }
        val ready=scene(0x4c4f4f4d)
        fun checkButton(silk:Boolean) {
            val expected=if(silk)ReliquaryCue.SILK.spoken else "Jump"
            check(jump.tooltipText?.toString()==expected)
            check(jump.contentDescription=="Jump")
            check(ViewCompat.getStateDescription(jump)?.toString()==expected.takeIf { silk })
            check(android.graphics.Rect().also(jump::getHitRect)==bounds && jump.isPressed==held)
        }
        val ticks=jump.ticks
        repeat(3) {
            deck.combat(ready,3)
            checkButton(true)
        }
        check(jump.ticks==ticks+if(held)1 else 0)
        deck.combat(ready,3,liveCue=false)
        checkButton(false)
        for(state in listOf(0,1)) {
            deck.combat(ready,3)
            checkButton(true)
            deck.combat(scene(state),3)
            checkButton(false)
        }
        check(jump.ticks==ticks+if(held)3 else 0)
        if(held)return
        deck.combat(ready,3)
        deck.resetControls()
        checkButton(false)
    }

    fun record(context: Context, wide: Boolean): List<Input> {
        val density = context.resources.displayMetrics.density
        val w = ((if (wide) 732 else 400) * density).roundToInt()
        val h = ((if (wide) 758 else 888) * density).roundToInt()
        val hud = MobileHud({}, { _, _ -> })
        hud.profile(ControlProfile(fixed = false, mirrored = wide))
        val pending = AtomicInteger()
        fun button() = Button(context)
        val jump = CueButton(context).apply {
            contentDescription="Jump"
            jumpOnContact({ true }) { pending.incrementAndGet() }
        }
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
        silkState(deck,jump,held=false)
        check(jump.ticks==0 && pending.get()==0)
        deck.update(wide,haptics=true)
        root.measure(exact(w), exact(h))
        root.layout(0, 0, w, h)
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
                if(it==0) silkState(deck,jump,held=true)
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
