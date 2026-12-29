// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorStride
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import kotlin.math.abs
import kotlin.math.floor

/** The stag and its rider share one seat and one measured gait. */
internal object Bridle {
    fun frame(grounded:Boolean,dx:Double,dy:Double,phase:Double,blend:Double,tick:Long,
              flight:SurveyorFlight.Pose,landingAge:Int,animate:Boolean,reduced:Boolean=false):Int {
        if(!animate || tick<0 || !dx.isFinite() || !dy.isFinite() ||
            phase !in 0.0..1.0 || !blend.isFinite())return 0
        if(!grounded)return when {
            dy< -.036 -> 12
            dy> .036 -> 14
            else -> 13
        }
        if(flight==SurveyorFlight.Pose.LAND && landingAge in 0..1)return 15
        if(abs(dx)<1e-9 || abs(dx)>.5)return if(reduced)0 else (tick%144/36).toInt()
        // Interpolate *distance*, including the seam at the end of a
        // stride. Repeating a presentation never advances a hoof.
        val f=phase-(1.0-blend.coerceIn(0.0,1.0))*abs(dx)/SurveyorStride.CYCLE
        val beat=((f-floor(f))*8.0).toInt().coerceIn(0,7)
        // Choose four hoof contacts without the high and low saddle extremes.
        // Both halves of the mount and the rider consume this exact frame.
        return 4+if(reduced)beat and 6 else beat
    }

    fun hoof(center:Float,origin:Float,u:Float,localY:Double,contact:Boolean):Float {
        if(contact) {
            val foot=localY+.72
            val row=kotlin.math.round(foot)
            if(abs(foot-row)<=.0046)return floor(origin+row.toFloat()*u)
        }
        return center+.72f*u
    }

    fun riderY(floor:Float,u:Float,step:Int)=floor-(BridleArt.seat(step)+6)*u/32f

    fun pose(frame:Int)=TrailPose.entries[TrailPose.BRIDLE_0.ordinal+frame]
}
