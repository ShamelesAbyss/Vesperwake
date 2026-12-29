// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.RainShelterStatus

/** A quiet cave gesture. Time belongs to the current world frame. The
 * wick lights the face only, never the map, veins or a lamp puzzle. */
internal object Tallow {
    fun quiet(input:MobileIntent)=!input.aimActive && !input.mineRequested && !input.aimHeld &&
        !input.moveHeld && input.moveAxis==0.0 && input.moveVerticalAxis==0.0 &&
        !input.locked && input.point==null

    fun age(prior:Int,elapsed:Long,sameSpot:Boolean,ready:Boolean):Int=when {
        !ready -> -1
        !sameSpot || prior !in 0..359 || elapsed !in 0L..12L -> 0
        else -> (prior+elapsed.toInt())%360
    }

    // A real reading from the Hero's own column. The same idle clock
    // serves both gestures, resetting on the first tick under a new roof.
    fun exposed(status:RainShelterStatus)=status==RainShelterStatus.WET_EXPOSED

    fun rain(pose:TrailPose,age:Int,kit:RootsPanel?,enabled:Boolean):TrailPose {
        if(!enabled || age !in 72..109 || pose.slot !in 12..17 || kit==null ||
            kit.dead || kit.riding || kit.hooked || kit.crouched || kit.guarding!=0 ||
            kit.castWord!=0 || kit.castX!=0 || kit.castY!=0 || kit.ford!=null)return pose
        return when(age) {
            in 72..77 -> TrailPose.RAINRUFF_0
            in 78..83 -> TrailPose.RAINRUFF_1
            in 84..90 -> TrailPose.RAINRUFF_2
            in 91..94 -> TrailPose.RAINRUFF_3
            in 95..101 -> TrailPose.RAINRUFF_4
            else -> TrailPose.RAINRUFF_5
        }
    }

    fun layer(pose:TrailPose,age:Int,kit:RootsPanel?,enabled:Boolean):TrailPose {
        if(!enabled || age !in 48..128 || pose.slot !in 12..17 || kit==null ||
            kit.dead || kit.riding || kit.hooked || kit.crouched || kit.guarding!=0 ||
            kit.castWord!=0 || kit.ford!=null)return pose
        return when(age) {
            in 48..52 -> TrailPose.TALLOW_0
            in 53..57,in 119..123 -> TrailPose.TALLOW_1
            in 58..62,in 114..118 -> TrailPose.TALLOW_2
            in 63..68,in 108..113 -> TrailPose.TALLOW_3
            in 69..82,in 100..107 -> TrailPose.TALLOW_4
            in 83..99 -> TrailPose.TALLOW_5
            else -> TrailPose.TALLOW_0
        }
    }
}
