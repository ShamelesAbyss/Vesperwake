// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import kotlin.math.roundToInt

internal object TrailPoseChecks {
    private fun page(worn:Int=0,low:Boolean=false,riding:Boolean=false,line:IntArray?=null,alive:Boolean=true)=
        RootsPanel(0,IntArray(28).apply { this[7]=if(alive) 70 else 0 },IntArray(0),IntArray(0),
            worn=worn,crouched=low,riding=riding,hooked=line!=null,hookX=38,hookY=6,cord=line)

    fun verify() {
        val low=page(low=true)
        val line=IntArray(28).apply { this[0]=0x43524431; this[1]=38; this[2]=6; this[3]=7012; this[4]=7012 }
        val rope=page(line=line)
        fun choose(s:RootsPanel?,ground:Boolean=false,t:Long=0L,animate:Boolean=true,edit:Boolean=false)=
            TrailPose.choose(s,ground,edit,true,t,animate)
        check(choose(low,true)==TrailPose.KNEEL && choose(low,true,8)==TrailPose.PROWL)
        check(choose(low,true,24)==TrailPose.PLANT && choose(low,true,24,false)==TrailPose.KNEEL)
        check(choose(low)==TrailPose.NORMAL && choose(low,true,edit=true)==TrailPose.NORMAL)
        check(choose(page(low=true,alive=false),true)==TrailPose.NORMAL)
        check(choose(page(low=true,riding=true),true)==TrailPose.NORMAL)
        check(choose(rope)==TrailPose.HANG && choose(rope,true)==TrailPose.NORMAL)
        line[4]-=825
        check(choose(rope)==TrailPose.REACH && choose(rope,animate=false)==TrailPose.HAUL)
        line[4]+=535
        check(choose(rope)==TrailPose.HAUL && choose(rope,edit=true)==TrailPose.NORMAL)
        line[1]++
        check(choose(rope)==TrailPose.NORMAL && choose(null)==TrailPose.NORMAL)
        check(choose(page(line=IntArray(6)))==TrailPose.NORMAL)
        val b=LumenQuadBatch(64,64)
        for(i in 0 until PrismaAtlas.SURVEYOR_COUNT) {
            b.clear()
            b.surveyor(i,16f,24f,32f,false)
            val r=PrismaAtlas.surveyor(i)
            check((b.floats[4]*396).roundToInt()==r.left && (b.floats[5]*156).roundToInt()==r.top)
            check((b.floats[6]*396).roundToInt()==r.left+32 && (b.floats[7]*156).roundToInt()==r.top+48)
        }
        var peak=0
        fun item(id:Int)=1 shl (id-1)
        val full=item(21) or item(7) or item(22) or item(9) or item(10) or item(5) or item(25)
        for(pose in TrailPose.entries.drop(1)) for(left in listOf(false,true)) for(foundry in listOf(false,true)) {
            b.artReady=foundry
            for(id in listOf(0,1,2,13,14,15,16,23,26,27,28)) {
                val hand=if(id==0) 0 else item(id)
                val shield=if(id in listOf(0,1,13,27)) item(6) else 0
                val s=page(worn=full or hand or shield)
                b.clear()
                b.surveyor(22,16f,24f,32f,left,pose)
                val f=b.floats
                check(b.count==1 && b.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                check(f[0]==0f && f[1]==0f && f[2]==32f && f[3]==48f)
                val x=326+pose.slot%2*36
                val y=2+pose.slot/2*52
                check((f[4]*396).roundToInt()==(if(left)x+32 else x))
                check((f[6]*396).roundToInt()==(if(left)x else x+32))
                check((f[5]*156).roundToInt()==y && (f[7]*156).roundToInt()==y+48)
                check(s.outfit(b,16f,24f,32f,left,22,false,pose=pose)==(!pose.rope && id!=0))
                peak=maxOf(peak,b.count)
                check(b.dropped==0 && b.count<=64)
                for(j in 0 until b.count) {
                    val k=j*16
                    check(f[k]<f[k+2] && f[k+1]<f[k+3])
                    check(f[k+3]<=50f && f[k+1]>=-18f)
                }
            }
        }
        val source=IntArray(324*156) { i -> if(i%324>=216 && i/324>=104)
            BlightSheet.pixels[(i/324-104)*108+i%324-216] else 0xffad4381.toInt()+i }
        verifySheet(source)
        println("TRAIL_POSES_PASS six actions, 24 frames, CRB1 bytes, mirror, two gear paths, reduced motion, peak $peak/64")
    }

    // Invoked with both synthetic pigments and the fitted production page.
    fun verifySheet(source:IntArray) {
        val page=IntArray(396*156)
        for(y in 0 until 156) source.copyInto(page,y*396,y*324,y*324+324)
        val rgba=TrailSheet.rgba(page)
        check(rgba.size==396*156*4)
        for(i in page.indices) {
            val x=i%396
            val y=i/396
            val color=page[i]
            if(x<324) check(color==source[y*324+x])
            else if(x%36 !in 2..33 || y%52 !in 2..49) check(color==0)
            for(channel in 0..3) check(rgba[i*4+channel]==(color ushr (((2-channel) and 3)*8)).toByte())
        }
        val marks=mutableSetOf<Int>()
        for(p in TrailPose.entries.drop(1)) {
            val base=TrailSheet.top(p)*396+TrailSheet.left(p)
            val pose=IntArray(32*48) { i -> page[base+i/32*396+i%32] }
            check(marks.add(pose.contentHashCode()))
            check(pose[32*(p.headY+10)+p.headX+21]==source[12*324+23])
            check(pose[32*(p.lampY+3)+p.lampX+2]==source[34*324+7])
            if(p.low) check(pose.sliceArray(45*32 until 46*32).any { it!=0 })
        }
    }
}
