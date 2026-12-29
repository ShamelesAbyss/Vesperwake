// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/** Track the entire upward edge on the UI lane, even when a short flick
 * starts and ends between simulation ticks. Only the worker consumes it.
 * A fresh stroke belongs either to the ground or to a live silk opening.
 * Never carry it across a landing or from the lip into the air. */
class VerticalGrip {
    private val gesture=GestureJump()
    private val pending=AtomicInteger()
    @Volatile private var down=false

    fun descending(profile:ControlProfile) = profile.stickDown && down

    fun sample(p:MobileIntent, grounded:Boolean, profile:ControlProfile, silk:Boolean=false) {
        // Stay engaged through small grip tremors. Crossing a threshold
        // twice must not drop a player through two consecutive spans.
        down=if(!down) lowering(p,profile) else {
            val s=p.moveStick
            profile.stickDown && p.moveHeld &&
                p.moveVerticalAxis in (profile.downThreshold-12)/100.0..1.0 &&
                (s==null || abs(s.dy)>=abs(s.dx)*.70)
        }
        if(!profile.stickJump) { gesture.reset(); pending.set(0); return }
        if(gesture.request(p,grounded || silk,profile.jumpThreshold)) pending.set(if(grounded)1 else 2)
    }
    fun take(grounded:Boolean, enabled:Boolean, silk:Boolean=false):Boolean {
        val stroke=pending.getAndSet(0)
        return enabled && (if(grounded) stroke==1 else silk && stroke==2)
    }

    fun reset() { gesture.reset(); pending.set(0); down=false }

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
