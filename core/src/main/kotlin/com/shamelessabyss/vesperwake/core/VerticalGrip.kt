// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/** Track the entire upward edge on the UI lane, even when a short flick
 * starts and ends between simulation ticks. Only the worker consumes it.
 * Both samples need real footing. A held stick never jumps on landing. */
class VerticalGrip {
    private val gesture=GestureJump()
    private val pending=AtomicBoolean()

    fun sample(p:MobileIntent, grounded:Boolean, profile:ControlProfile) {
        if(!profile.stickJump) { reset(); return }
        if(gesture.request(p,grounded,profile.jumpThreshold)) pending.set(true)
    }
    fun take(grounded:Boolean, enabled:Boolean):Boolean =
        pending.getAndSet(false) && grounded && enabled

    fun reset() { gesture.reset(); pending.set(false) }

    companion object {
        // Compare raw directions before sensitivity and easing. Diagonal
        // running jumps remain deliberate at every movement sensitivity.
        internal fun vertical(intent:MobileIntent):Boolean {
            val s=intent.moveStick ?: return true
            return abs(s.dy)>=abs(s.dx)*.85
        }
        fun lowering(p:MobileIntent,profile:ControlProfile):Boolean =
            profile.stickDown && p.moveHeld && p.moveVerticalAxis in profile.downThreshold/100.0..1.0 &&
                vertical(p)
    }
}
