// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Paint the six recovery ticks of an accepted cut. Neither the aim
 * nor the crossed-hit flash can be changed by a later thumb sample. */
internal object Crosscut {
    fun stance(base:TrailPose,kit:RootsPanel?,field:LeviathanScene?,enabled:Boolean):TrailPose {
        if(!enabled || kit==null || field==null || kit.dead || kit.riding || kit.hooked ||
            kit.crouched || kit.guarding!=0 || kit.castWord!=0 || kit.castY!=0 ||
            !kit.worn.hasKit(14) || field.evadeDirection!=0 || field.recovery !in 1..6 ||
            (base!=TrailPose.NORMAL && base!=TrailPose.COIL && base!=TrailPose.LUNGE))return base
        val word=kotlin.math.abs(kit.castX)
        if(field.recovery<=3 && word==1300+field.recovery)return when(field.recovery) {
            3 -> TrailPose.CROSS_1
            2 -> TrailPose.CROSS_3
            else -> TrailPose.CROSS_5
        }
        if(word!=300+field.recovery && word!=400+field.recovery)return base
        return when(field.recovery) {
            6 -> TrailPose.CROSS_0
            5 -> TrailPose.CROSS_1
            4 -> TrailPose.CROSS_2
            3 -> TrailPose.CROSS_3
            2 -> TrailPose.CROSS_4
            else -> TrailPose.CROSS_5
        }
    }
}
