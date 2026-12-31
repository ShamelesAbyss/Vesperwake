// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorFlight
import kotlin.math.abs

/**
 * Sample the last completed displacement. A press never waits for a windup,
 * and a low ceiling, interrupted fall or second jump owns the very next pose.
 * The thresholds are visual only. Gravity and collision stay in Rust.
 */
internal object Arcfall {
    // Keep the suspension frames at the same height when turning to
    // shoot. Reverse each six-frame half cycle about its planted step.
    fun stride(body:TrailPose,dx:Double,shotLeft:Boolean?):TrailPose {
        if(!body.gait || shotLeft==null || dx==0.0 || !dx.isFinite() || (dx<0)==shotLeft)return body
        if(body.windrun)return TrailPose.entries[TrailPose.WINDRUN_0.ordinal+(15-body.windStep)%12]
        val start=if(body.slot<TrailPose.RUN_0.slot) TrailPose.STEP_0 else TrailPose.RUN_0
        val beat=body.ordinal-start.ordinal
        return TrailPose.entries[start.ordinal+(16-beat)%12]
    }

    fun layer(base:TrailPose,kit:RootsPanel?,flight:SurveyorFlight.Pose,landingAge:Int,
              dy:Double,enabled:Boolean):TrailPose {
        if(!enabled || base!=TrailPose.NORMAL || kit==null || kit.dead || kit.hooked ||
            kit.riding || kit.crouched || kit.guarding!=0 || kit.castWord!=0 ||
            !dy.isFinite() || abs(dy)>.43) return base
        return when(flight) {
            SurveyorFlight.Pose.RISE -> when {
                dy>=0.0 -> base
                dy< -.24 -> TrailPose.AIR_LAUNCH
                dy< -.15 -> TrailPose.AIR_RISE
                dy< -.04 -> TrailPose.AIR_TUCK
                else -> TrailPose.AIR_APEX
            }
            SurveyorFlight.Pose.FALL -> when {
                dy<=0.0 -> base
                dy<.04 -> TrailPose.AIR_APEX
                dy<.12 -> TrailPose.AIR_TIP
                dy<.24 -> TrailPose.AIR_FALL
                else -> TrailPose.AIR_REACH
            }
            SurveyorFlight.Pose.LAND -> when {
                dy<0.0 || landingAge !in 0 until SurveyorFlight.LAND_TICKS -> base
                landingAge==0 -> TrailPose.LAND_TOUCH
                landingAge<=2 -> TrailPose.LAND_SINK
                else -> TrailPose.LAND_RISE
            }
            // AIR also represents an unobserved tick on a cold load.
            else -> base
        }
    }
}

/** The worker follows one consecutive fall and contact. The only feedback
 * from Vulkan is the tick of a fall still on screen. If the entire landing
 * passed between draws, finish with the rising knee on that same floor.
 * No delayed action, extra contact, or feedback into physics. */
internal class LandingWitness {
    @Volatile private var shownFall=-1L
    private var last=-1L
    private var fallingSince=-1L
    private var contact=-1L

    // UI thread, after proof of a live present.
    fun presented(tick:Long,slot:Int,live:Boolean) {
        val value=if(live && slot in 88..90)tick else -1L
        if(shownFall!=value)shownFall=value
    }

    // World worker only, including when a menu, viewport or session resets.
    fun clear() {
        shownFall=-1L
        last=-1L
        fallingSince=-1L
        contact=-1L
    }

    fun observe(tick:Long,pose:SurveyorFlight.Pose,age:Int,still:Boolean) {
        if(tick==last || (last<0 && pose==SurveyorFlight.Pose.NONE))return
        if(tick<0 || last<0 || tick-last!=1L)clear()
        last=tick
        when {
            pose==SurveyorFlight.Pose.FALL -> {
                if(contact>=0 || fallingSince<0)fallingSince=tick
                contact=-1L
            }
            !still -> clear()
            pose==SurveyorFlight.Pose.LAND && age==0 && fallingSince>=0 -> contact=tick
            contact<0 || tick-contact>=SurveyorFlight.LAND_TICKS*2 ||
                (pose!=SurveyorFlight.Pose.NONE && pose!=SurveyorFlight.Pose.LAND) -> clear()
        }
    }

    fun missed(tick:Long):Boolean {
        if(tick!=last || contact<0 || tick-contact<SurveyorFlight.LAND_TICKS)return false
        val shown=shownFall
        return shown>=fallingSince && shown<contact && tick-shown<=16L
    }
}
