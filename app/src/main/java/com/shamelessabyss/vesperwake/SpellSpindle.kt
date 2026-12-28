// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One accepted primary, even if all three bolts hit between presentations.
 * Never turn a readiness light, an old projectile, or a touch into a cast. */
internal class SpellSpindle private constructor(
    private val session:Long, private val tick:Long, private val epoch:Long,
    val left:Boolean?, private val previous:Int, private val gap:Int, val needle:Boolean
) {
    fun current(sid:Long,now:Long,terrain:Long,field:LeviathanScene?,s:RootsPanel?):Boolean {
        if(sid!=session || terrain!=epoch || now<tick || now-tick>=14 ||
            s==null || s.dead || !s.worn.hasKit(28) || s.castWord!=0 ||
            s.focusWord and 0x20ff.inv()!=0x600)return false
        val age=(now-tick).toInt()
        // Page 96 already sampled the pool. One or two points return per
        // tick, including when crossing the rim of a Starwell. No extra JNI
        // grove walk on attack. The pool caps at 120 before the spend.
        val charge=s.focusWord and 255
        val low=minOf(120,previous+gap)-60+age
        val high=minOf(120,previous+2*gap)-60+2*age
        return charge in low..high && field?.recovery==14-age
    }

    companion object {
        fun paid(sid:Long,now:Long,epoch:Long,vector:Int,reported:Long,s:RootsPanel?,
                 volley:LeviathanScene?=null,x:Double=Double.NaN,y:Double=Double.NaN):SpellSpindle? {
            if(sid<=0 || reported<0 || now<reported || now-reported>2 || s==null ||
                !s.worn.hasKit(28) || s.dead || s.castWord!=0 ||
                s.focusWord and 0x20ff.inv()!=0x600 || vector==0 ||
                vector shr 16 !in -100..100 || vector.toShort().toInt() !in -100..100)return null
            val before=s.focusWord and 255
            val gap=(now-reported).toInt()
            if(before>120 || before+gap*2<60)return null
            return SpellSpindle(sid,now,epoch,if(vector shr 16==0)null else vector<0,before,gap,
                volley?.needleRelease(x,y)==true)
        }

        // A reversal can burst on the very first tick. Its projectile age
        // then freezes, so carry the release through the twelve burst ticks.
        fun huntAge(word:Int):Int {
            val age=word ushr 4 and 255
            val burst=word ushr 12 and 15
            if(word and 15 !in 6..11 || age>32 || burst>12 || age==0 && burst>0 ||
                word ushr 16==0)return -1
            return age+if(burst==0)0 else 12-burst
        }

        fun layer(base:TrailPose,s:RootsPanel?,enabled:Boolean,duel:Boolean,staff:SpellSpindle?,
                  field:LeviathanScene?):TrailPose {
            if(!enabled || s==null || s.dead || s.hooked || s.riding || s.crouched ||
                (field?.evadeDirection ?: 0)!=0)return base
            val channel:Boolean
            val age:Int
            if(duel) {
                val kind=s.castWord and 15
                age=huntAge(s.castWord)
                if(age !in 0..13 || base!=TrailPose.NORMAL && !(base.guard && kind>=7))return base
                channel=kind==6
                if(channel && !s.worn.hasKit(28))return base
            } else {
                if(staff==null || field==null || field.recovery !in 1..14)return base
                val answer=staff.needle && base.guard && s.guarding in 1..24
                if(!answer && (s.guarding!=0 || base!=TrailPose.COIL && base!=TrailPose.LUNGE))return base
                age=14-field.recovery
                channel=true
            }
            val start=if(channel)TrailPose.CHANNEL_0 else TrailPose.CAST_0
            val cel=when(age){0,1->0;2,3->1;in 4..6->2;in 7..9->3;10,11->4;else->5}
            return TrailPose.entries[start.ordinal+cel]
        }

        fun facing(word:Int,staff:SpellSpindle?,fallback:Boolean):Boolean {
            val vx=word shl 8 shr 24
            return if(word==0)staff?.left ?: fallback else if(vx!=0)vx<0 else fallback
        }

        /** A small torn halo unfurls from the palm. The shot, its target,
         * and the hit bloom are still drawn once by the existing passes. */
        fun thread(b:LumenQuadBatch,pose:TrailPose,word:Int,x:Float,y:Float,u:Float,left:Boolean) {
            val step=pose.spellStep
            if(step in 6..9) {
                if(!b.canFitScene(9))return
                val i=step-6
                val d=if(left)-1 else 1
                val q=u/32f
                val cx=x+d*q*StaffJewel.x(pose,b.artReady)
                val cy=y+q*StaffJewel.y(pose,b.artReady)
                val r=q*(3+2*i)
                val a=(210-i*49) shl 24
                b.rect(cx-2*q,cy-2*q,cx+2*q,cy+2*q,a or 0xb7fff1)
                for(side in -1..1 step 2) {
                    val ix=cx+side*r
                    val iy=cy+side*r
                    b.rect(ix-q,cy-2*q,ix+q,cy+2*q,a or 0xd993ff)
                    b.rect(cx-2*q,iy-q,cx+2*q,iy+q,a or 0x86ffdc)
                    b.rect(ix-q,iy-q,ix+q,iy+q,a or 0xfffadd)
                    b.rect(ix-q,2*cy-iy-q,ix+q,2*cy-iy+q,a or 0xfffadd)
                }
                return
            }
            if(step !in 0..4 || !b.canFitScene(10))return
            val hue=when(word and 15) {
                7->0x86ffb9;8->0xc2f5ff;9->0xffc76d;10->0x75bcff;11->0xff815d
                else->return
            }
            val q=u/32f
            val d=if(left)-1 else 1
            val cx=x+(14+pose.handX+step)*d*q
            val cy=y+(.5f+pose.handY)*q
            val a=(242-43*step) shl 24
            for(side in -1..1 step 2) {
                for(i in 0..4) {
                    val px=cx+d*q*(if(i==0 || i==4)0 else if(i==2)2 else 1)*(1+step)
                    val py=cy+side*q*(i+1)*(1+step*.35f)
                    val w=if(i==4)q else 1.5f*q
                    b.rect(px-w,py-q,px+w,py+q,a or if(i==2)0xfffbd9 else hue)
                }
            }
        }
    }
}
