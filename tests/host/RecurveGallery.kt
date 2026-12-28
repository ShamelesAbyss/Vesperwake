// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.io.File

/** Run with PivotGallery.kt on the host classpath. The plate shows only
 * the articulated throw and catch, leaving projectile flight to gameplay. */
internal object RecurveGallery {
    @JvmStatic fun main(args:Array<String>) {
        val poses=TrailPose.entries.filter { it.recurve }
        check(poses.map { it.slot }==(208..215).toList())
        check(poses.map { it.recurveStep }==(0..7).toList())
        check(TrailPose.entries.all { it.recurve || it.recurveStep == -1 })
        val captions=listOf("THROW    RELEASE   FLICK   ROLL   FOLLOW THROUGH",
            "RETURN   OPEN   REACH   CATCH   GUARD")
        trailGallery(File(args.single()),"RECURVE",poses,captions,"WEST   SWORD AND SHIELD",true) { p,atlas,drawn ->
            check(p.combat && !p.alive && p.arc!=null && maxOf(p.heelY,p.toeY)==44)
            val w=TrailSheet.WIDTH
            val base=TrailSheet.top(p)*w+TrailSheet.left(p)
            fun visible(x:Int,y:Int) {
                val ink=atlas[base+y*w+x]
                if(ink!=0)check(ink==drawn(x,y)) { "$p gear covered $x,$y" }
            }
            // Sample the actual glove, lamp and the tailored mouth and eyes
            // after stowing the weapon. The helmet owns the brow above them.
            val hx=27+p.handX
            val hy=24+p.handY
            check(drawn(hx,hy)==0xffe0ae72.toInt())
            for(y in hy-4..hy+3)for(x in hx-3..hx+3)visible(x,y)
            for(y in p.lampY..p.lampY+8)for(x in p.lampX..p.lampX+5)visible(x,y)
            for(y in 10..16)for(x in 15..25) {
                val original=atlas[(y+2)*w+x+2]
                if(original!=0)check(drawn(x+p.headX,y+p.headY)==original) { "$p face $x,$y" }
            }
        }
    }
}
