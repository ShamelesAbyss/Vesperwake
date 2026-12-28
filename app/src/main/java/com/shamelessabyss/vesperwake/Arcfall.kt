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
