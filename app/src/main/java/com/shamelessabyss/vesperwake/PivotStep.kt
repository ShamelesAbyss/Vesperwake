// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorStride
import kotlin.math.abs

/** Layer after boots, Guard, water, crouch and the grapple have first refusal. */
internal object PivotStep {
    // A four-cel push-off. Sample the same fractional X as the camera.
    // After the front boot lands, keep that leg supporting the first run
    // stride, including when the sprint silhouette takes over a few ticks later.
    fun roll(base:TrailPose,frame:Int,dx:Double,kit:RootsPanel?,enabled:Boolean,
             distance:Double,turn:Boolean,alpha:Double):TrailPose {
        if(!enabled || !base.gait || !distance.isFinite() || !alpha.isFinite() ||
            !dx.isFinite() || dx==0.0 || distance+1e-9<abs(dx))
            return layer(base,frame,dx,kit,enabled)
        val launch=if(turn)0 else 8
        if(layer(base,launch,dx,kit,true)==base)return base
        // A late frame samples the end of this tick, never the next cel.
        val traveled=distance-abs(dx)*(1.0-alpha.coerceIn(0.0,.999999))
        val index=((traveled+1e-9)*12.0/SurveyorStride.CYCLE).toInt()
        if(index<4)return TrailPose.entries[TrailPose.PIVOT_0.ordinal+launch+index]
        // Toe x=24 on a reversal, 22 on a launch. For the next 3.52
        // texels of travel use x=22 and x=18 respectively.
        val start=if(base.slot<TrailPose.RUN_0.slot)TrailPose.STEP_0 else TrailPose.RUN_0
        return TrailPose.entries[start.ordinal+(index-(if(turn)3 else 2))%12]
    }

    fun rise(base:TrailPose,frame:Int,kit:RootsPanel?,enabled:Boolean):TrailPose {
        if(!enabled || frame !in 0..7 || (!base.gait && base.slot !in 12..17) ||
            kit==null || kit.dead || kit.riding || kit.crouched || kit.hooked || kit.guarding!=0 ||
            kit.ford!=null || kit.castWord!=0 || kit.castX!=0 || kit.castY!=0)return base
        return TrailPose.entries[TrailPose.HIGH_0.ordinal+frame]
    }

    fun layer(base:TrailPose,frame:Int,dx:Double,kit:RootsPanel?,enabled:Boolean):TrailPose {
        if(!enabled || frame !in 0..11 || !dx.isFinite() || kit==null ||
            kit.dead || kit.riding || kit.crouched || kit.hooked || kit.guarding!=0 ||
            kit.ford!=null || kit.castWord!=0 || kit.castX!=0 || kit.castY!=0)return base
        if(frame in 4..7) {
            if(base.slot !in 12..17 || dx!=0.0)return base
        } else if(!base.gait || dx==0.0)return base
        return TrailPose.entries[TrailPose.PIVOT_0.ordinal+frame]
    }
}
