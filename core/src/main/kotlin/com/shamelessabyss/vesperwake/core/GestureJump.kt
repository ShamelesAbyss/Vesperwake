package com.shamelessabyss.vesperwake.core

/**
 * Deliberate movement-stick jump with one edge per upward stroke.
 * Android vertical axes are negative upwards. A full diagonal qualifies; horizontal
 * movement and small upward drift do not. Each latch belongs to a single input producer.
 *
 * An upward edge is consumed even in the air: holding up cannot queue a landing jump.
 * Lowering the stick below [REARM_THRESHOLD] or releasing it rearms the next edge.
 * Manual jump buttons, external controllers and optional AutoHop remain independent.
 */
class GestureJump {
    companion object {
        const val TRIGGER_THRESHOLD=.60
        const val REARM_THRESHOLD=.25
    }
    private var armed=true

    /** Reset alongside the session's control generation, never serialize this latch. */
    fun reset() { armed=true }

    /** Caller gates this with ControlProfile.stickJump; reset while disabled. */
    fun request(intent:MobileIntent,grounded:Boolean,threshold:Int=60):Boolean {
        // Grazing the edge of the upward sector is not a return to
        // neutral. Require a real release before another landing jump.
        if(!VerticalGrip.vertical(intent) && intent.moveVerticalAxis < -REARM_THRESHOLD) return false
        return request(grounded,intent.moveVerticalAxis,true,threshold/100.0)
    }

    /**
     * [grounded] must describe the world's actual footing immediately before tick.
     * [verticalAxis] is MobileIntent.moveVerticalAxis, not a hardware-controller axis.
     * A missing movement contact already supplies zero; [active] also allows explicit
     * release/cancellation by the caller. Invalid samples never jump or rearm a hold.
     */
    fun request(grounded:Boolean,verticalAxis:Double,active:Boolean=true,threshold:Double=TRIGGER_THRESHOLD):Boolean {
        if(!active) { reset(); return false }
        if(!verticalAxis.isFinite() || verticalAxis !in -1.0..1.0) return false
        val upward=-verticalAxis
        if(upward<=REARM_THRESHOLD) { armed=true; return false }
        if(upward<threshold.coerceIn(.40,.90) || !armed) return false
        armed=false
        return grounded
    }
}
