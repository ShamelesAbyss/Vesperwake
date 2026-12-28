// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Layer after boots, Guard, water, crouch and the grapple have first refusal. */
internal object PivotStep {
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
