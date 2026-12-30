// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Check the actual field bake against the already verified reference.
 * Reuse its scratch page after the last original atlas and gear check. */
internal object BootRollChecks {
    fun verify(source:IntArray,page:IntArray,reference:ByteArray) {
        val stride=TrailSheet.WIDTH
        page.fill(0)
        for(y in 0 until 156)source.copyInto(page,y*stride,y*324,y*324+324)
        val field=TrailSheet.fieldRgba(page)
        GreaveChecks.verify(page)
        for(slot in 18..41) {
            val p=TrailPose.entries[TrailPose.STEP_0.ordinal+slot-18]
            val origin=TrailSheet.top(p)*stride+TrailSheet.left(p)
            fun ink(x:Int,y:Int)=field[(origin+y*stride+x)*4+3].toInt()!=0
            check(p.slot==slot && p.gait)
            check(ink(p.heel,p.heelY+1) && ink(p.toe,p.toeY+1)) { "Lost $p sole pin" }
            val low=maxOf(p.heelY,p.toeY)+1
            for(y in low+1..47)for(x in 0..31)check(!ink(x,y)) { "Foot below $p" }
            for(x in 0..31)if(ink(x,45))
                check(p.heelY==44 && x in p.heel-3..p.heel+6 ||
                    p.toeY==44 && x in p.toe-3..p.toe+6) { "Extra ground contact on $p" }
            // At heel strike the leading toe clears the ground. The
            // trailing heel lifts before that foot passes the standing leg.
            if(slot==18 || slot==30)check(!ink(p.toe+5,45) && !ink(p.heel-2,p.heelY+1))
            if(slot==24 || slot==36)check(!ink(p.heel+5,45) && !ink(p.toe-2,p.toeY+1))
            // Count under the real knee plates and brass boot cuffs. A
            // passing foot can briefly share the far leg's silhouette.
            fun support(x:Int,y:Int,w:Int,h:Int) {
                var old=0
                var live=0
                for(row in y until y+h)for(col in x until x+w) {
                    check(row in 0..47 && col in 0..31)
                    if(reference[(origin+row*stride+col)*4+3].toInt()!=0)old++
                    if(ink(col,row))live++
                }
                check(live>=old && live>0) { "Lost $p armour coverage at $x,$y" }
            }
            for(i in 0..1) {
                support(p.strideKneeX(i==1)-2,p.strideKneeY(i==1)-2,5,5)
                support((if(i==1)p.toe else p.heel)-2,(if(i==1)p.toeY else p.heelY)-5,7,3)
            }
            var changes=0
            for(y in 30..45) {
                val start=(origin+y*stride)*4
                for(i in start until start+128)if(field[i]!=reference[i])changes++
                reference.copyInto(field,start,start,start+128)
            }
            check(changes>0) { "Unchanged $p boot" }
        }
        // Includes every unrelated cell, portrait, reserved strip and gutter.
        check(reference.contentEquals(field)) { "Boot roll escaped the lower gait cuts" }
    }
}
