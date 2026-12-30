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
        for(slot in 84..93) {
            val p=TrailPose.entries[TrailPose.AIR_LAUNCH.ordinal+slot-84]
            check(p.slot==slot && p.arcfall && HeroMotion.essential(p,true)==p)
            jump(p,page,reference,field)
        }
        for(step in 0..5) {
            val p=TrailPose.entries[TrailPose.LIFT_TOOL.ordinal+step]
            check(p.slot==54+step && p.toolStep==step && HeroMotion.essential(p,true)==p)
            workStroke(p,page,reference,field)
        }
        // Includes every unrelated cell, portrait, reserved strip and gutter.
        check(reference.contentEquals(field)) { "Field motion escaped gait, jump or tool cuts" }
    }

    private fun workStroke(p:TrailPose,page:IntArray,old:ByteArray,field:ByteArray) {
        val stride=TrailSheet.WIDTH
        val origin=TrailSheet.top(p)*stride+TrailSheet.left(p)
        fun ink(x:Int,y:Int)=page[origin+y*stride+x] ushr 24!=0
        // The same slots and grip drive both tools and both facing directions.
        check(ink(27+p.handX,24+p.handY))
        for(i in 0..1) {
            val foot=if(i==0)p.heel else p.toe
            val y=if(i==0)p.heelY else p.toeY
            check(ink(foot,y+1))
            for(row in y-11..y-7)for(x in foot-2..foot+2)check(ink(x,row)) { "Unsupported $p plate at $x,$row" }
            for(row in y-5..y-3)for(x in foot-2..foot+4)check(ink(x,row)) { "Unsupported $p cuff at $x,$row" }
        }
        for(x in 0..31) {
            val rear=p.heelY==44 && x in p.heel-3..p.heel+6
            check(ink(x,45)==(x in 21..28 || rear)) { "Wrong $p contact at $x" }
        }
        var upper=0
        var lower=0
        for(y in 0..47)for(x in 0..31) {
            val at=(origin+y*stride+x)*4
            if((0..3).all { old[at+it]==field[at+it] })continue
            val sleeve=x in 14..29 && y in 17+p.headY..34
            val hem=x in 5..17 && y in 28+p.chest..35+p.chest
            val leg=x in 2..30 && y in minOf(p.heelY,p.toeY)-11..45
            check(sleeve || hem || leg) { "Outside $p joints at $x,$y" }
            if(x in p.lampX until p.lampX+6 && y in p.lampY until p.lampY+9)
                check(page[(y-p.lampY+31)*stride+x-p.lampX+5]==0)
            if(y<30)upper++ else lower++
            old.copyInto(field,at,at,at+4)
        }
        check(upper>=8 && lower>=50) { "Missing $p work stroke" }
    }

    private fun jump(p:TrailPose,page:IntArray,old:ByteArray,field:ByteArray) {
        val stride=TrailSheet.WIDTH
        val origin=TrailSheet.top(p)*stride+TrailSheet.left(p)
        val arc=checkNotNull(p.arc)
        fun ink(x:Int,y:Int)=page[origin+y*stride+x] ushr 24!=0
        fun solid(x:Int,y:Int,width:Int,height:Int) {
            for(j in y until y+height)for(i in x until x+width)
                check(ink(i,j)) { "Unsupported $p equipment at $i,$j" }
        }
        // Exact KitArt knee plates and cuffs, even on the horizontal fold.
        solid(arc.leadX-2,arc.leadY-2,5,5)
        solid(arc.rearX-2,arc.rearY-2,5,5)
        solid(p.toe-2,p.toeY-5,7,3)
        solid(p.heel-2,p.heelY-5,7,3)
        check(ink(27+p.handX,24+p.handY))
        check(ink(p.toe,p.toeY+1) && ink(p.heel,p.heelY+1))
        for(x in 0..31) {
            val contact=when(p) {
                TrailPose.LAND_TOUCH -> x in p.toe-3..p.toe+2
                TrailPose.LAND_SINK,TrailPose.LAND_RISE ->
                    x in p.heel-3..p.heel+6 || x in p.toe-3..p.toe+6
                else -> false
            }
            check(ink(x,45)==contact) { "Wrong $p contact at $x" }
        }
        val low=maxOf(p.heelY,p.toeY)+1
        var changes=0
        var silhouette=0
        for(y in 0..47)for(x in 0..31) {
            if(y>low)check(!ink(x,y))
            val at=(origin+y*stride+x)*4
            if((0..3).all { old[at+it]==field[at+it] })continue
            val scarf=x<=14 && y in minOf(arc.scarfY-3,14)..35
            val elbow=x in arc.elbowX-3..arc.elbowX+3 && y in arc.elbowY-2..arc.elbowY+2
            val glove=x in 24+p.handX..31+p.handX && y in 22+p.handY..27+p.handY
            val leg=x>=3 && y in 25+p.chest..low
            check(scarf || elbow || glove || leg) { "Drift outside $p joints at $x,$y" }
            // Any opaque pixel in the tailored face or lamp must remain
            // byte-identical. Empty space behind the cut may show cloth.
            if(x in 8+p.headX..25+p.headX && y in 3+p.headY..16+p.headY)
                check(page[(y-p.headY+2)*stride+x-p.headX+2]==0)
            if(x in p.lampX until p.lampX+6 && y in p.lampY until p.lampY+9)
                check(page[(y-p.lampY+31)*stride+x-p.lampX+5]==0)
            changes++
            if(field[at+3]!=old[at+3])silhouette++
            old.copyInto(field,at,at,at+4)
        }
        check(changes>=120 && silhouette>=20) { "Missing $p redraw" }
    }
}
