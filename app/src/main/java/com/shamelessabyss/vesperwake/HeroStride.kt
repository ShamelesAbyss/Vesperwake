// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorStride
import kotlin.math.abs
import kotlin.math.floor

/** Presentation only. Sample the same interval as the camera. No input
 * buffering, timer, animation object, or action queue on the render path. */
internal object HeroStride {
    // Shared by the gait and the contact marks. A span of one covers a
    // single painted cel, including the time between physics samples.
    fun frame(distance:Double,phase:Double,alpha:Double):Double {
        val previous=phase-distance*(1.0-alpha.coerceIn(0.0,1.0))/SurveyorStride.CYCLE
        return minOf((previous-floor(previous))*12.0, Math.nextDown(12.0))
    }

    fun layer(action:TrailPose,kit:RootsPanel?,grounded:Boolean,editing:Boolean,
              dx:Double,phase:Double,alpha:Double,tick:Long,animate:Boolean,landing:Boolean,
              bird:Nightjar?):TrailPose {
        if(!animate || action!=TrailPose.NORMAL || kit==null || kit.dead || kit.riding ||
            kit.hooked || kit.crouched || editing || landing || tick<0L)return action
        if(!grounded) {
            if(bird?.diving==true)return if(tick and 4L==0L) TrailPose.STOOP else TrailPose.PLUNGE
            if(bird?.action==2)return TrailPose.entries[TrailPose.SAIL_0.ordinal+((tick/7)%4).toInt()]
            return action
        }
        val distance=abs(dx)
        if(distance>1e-9) {
            if(distance>.35 || !phase.isFinite() || !alpha.isFinite())return action
            val step=frame(distance,phase,alpha).toInt()
            val start=if(distance>=.083) TrailPose.RUN_0 else TrailPose.STEP_0
            return TrailPose.entries[start.ordinal+step]
        }
        // A brief glance once in four breaths. The exhale settles a
        // frame later than the coat, so the lantern has a little weight.
        return when((tick%480).toInt()) {
            in 425..432,in 456..464 -> TrailPose.LISTEN
            in 433..455 -> TrailPose.GLANCE
            else -> when((tick%120).toInt()) {
                in 24..38 -> TrailPose.RIBS
                in 39..68 -> TrailPose.INHALE
                in 69..81 -> TrailPose.RELEASE
                else -> TrailPose.REST
            }
        }
    }
}
