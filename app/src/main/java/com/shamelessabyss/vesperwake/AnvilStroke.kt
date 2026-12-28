// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Receipt for one field swing. The opening, contact, and the other
 * hunter breaking off its attack must all belong to the same command. */
internal class AnvilStroke private constructor(
    private val sid:Long,private val start:Long,private val epoch:Long,
    val left:Boolean?,private val hit:Boolean,private val counter:Boolean,
    private val flank:PatrolMember?,private val west:PatrolMember?,private val east:PatrolMember?,
    private val origin:Double,private val floor:Double
) {
    val stoppedFlank get()=flank!=null

    val heelstrike get()=west!=null && east!=null

    companion object {
        // Both interrupted warnings, no damage, one spent opening. The
        // before/after pair is sampled around the same accepted Rust call.
        private fun broken(before:LeviathanScene,after:LeviathanScene,i:Int):PatrolMember? {
            val a=before.patrol(i) ?: return null
            val b=after.patrol(i) ?: return null
            return if(a.hostile && a.state==7 && b.state==9 && a.species==b.species &&
                a.x==b.x && a.y==b.y && a.hp==b.hp)b else null
        }

        fun between(field:LeviathanScene,x:Double):Boolean {
            val a=field.patrol(0) ?: return false
            val b=field.patrol(1) ?: return false
            return a.hostile && b.hostile && a.state==7 && b.state==7 &&
                (a.x-x)*(b.x-x)<0 && maxOf(abs(a.x-x),abs(b.x-x))<=4.5
        }

        fun read(sid:Long,start:Long,epoch:Long,x:Double,y:Double,aim:Int,
                 before:LeviathanScene?,after:LeviathanScene?):AnvilStroke? {
            if(sid<=0L || start<0L || after?.recovery!=20 || !x.isFinite() || !y.isFinite() ||
                aim==0 || (aim shr 16) !in -100..100 || aim.toShort().toInt() !in -100..100)return null
            val hit=before!=null && before.recovery==0 && after.contacts>before.contacts
            val counter=hit && before.riposte>0 && after.riposte==0
            var flank:PatrolMember?=null
            if(counter && after.contacts-before.contacts==1 && after.blocks==before.blocks) {
                // LEV1 compacts the pair when a hunter falls. Compare the
                // exact unmoved, unhurt flanker rather than its old slot.
                for(i in 0..1) {
                    val old=before.patrol(i) ?: continue
                    if(!old.hostile || old.state!=7)continue
                    for(j in 0..1) {
                        val now=after.patrol(j) ?: continue
                        if(now.state==9 && old.species==now.species && old.hp==now.hp &&
                            old.x==now.x && old.y==now.y)flank=now
                    }
                }
            }
            val left=if((aim shr 16)==0)null else aim<0
            var west:PatrolMember?=null
            var east:PatrolMember?=null
            if(!hit && aim.toShort()>0 && before!=null && before.recovery==0 &&
                before.riposte>0 && after.riposte==0 && after.blocks==before.blocks &&
                after.contacts==before.contacts && between(before,x)) {
                val a=broken(before,after,0)
                val b=broken(before,after,1)
                if(a!=null && b!=null) {
                    west=if(a.x<b.x)a else b
                    east=if(a.x<b.x)b else a
                }
            }
            return AnvilStroke(sid,start,epoch,left,hit,counter,flank,west,east,x,y+.72)
        }

        fun stance(base:TrailPose,enabled:Boolean,field:LeviathanScene?,swing:AnvilStroke?):TrailPose {
            if(!enabled || field==null || field.evadeDirection!=0)return base
            // Plant in advance while the opening is still live. The
            // counter can start from any of these poses without waiting.
            if(base==TrailPose.NORMAL && field.recovery==0 && field.riposte>0)return when {
                field.riposte>=78 -> TrailPose.MAUL_LOAD
                field.riposte>=28 -> TrailPose.ANVIL_TURN
                else -> TrailPose.MAUL_LIFT
            }
            if(swing==null || (base!=TrailPose.LUNGE && base!=TrailPose.COIL))return base
            val r=field.recovery
            if(r !in 1..20)return base
            // Contact is immediate. Only a swing through empty air plays
            // a full windup. Neither the arc nor its sparks apply damage.
            return when {
                r<=4 -> TrailPose.MAUL_RETURN
                swing.heelstrike && r>=18 -> TrailPose.ANVIL_CRUSH
                swing.heelstrike && r>=10 -> TrailPose.MAUL_DRAG
                swing.heelstrike -> TrailPose.ANVIL_RELEASE
                swing.counter && r>=19 -> TrailPose.ANVIL_CHOP
                swing.counter && r>=13 -> TrailPose.ANVIL_CRUSH
                swing.counter -> TrailPose.ANVIL_RELEASE
                swing.hit && r>=12 -> TrailPose.MAUL_STRIKE
                swing.hit || r<=7 -> TrailPose.MAUL_DRAG
                r<=10 -> TrailPose.MAUL_STRIKE
                r<=13 -> TrailPose.MAUL_DRIVE
                r<=17 -> TrailPose.MAUL_LIFT
                else -> TrailPose.MAUL_LOAD
            }
        }
    }

    fun current(session:Long,tick:Long,terrain:Long,field:LeviathanScene?,worn:Int)=
        sid==session && epoch==terrain && worn.hasKit(16) && tick>=start && tick-start<20 &&
            field!=null && field.recovery==20-(tick-start).toInt()

    /** A wave traveling away from the swing. The gold line ends below
     * the interrupted hunter. Keep the contact fixed even if it retreats. */
    fun wave(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,recovery:Int) {
        if(recovery !in 7..20 || !b.canFitScene(14) || u !in 1f..2048f)return
        val y=my+((floor-cy)*u).toFloat()
        val d=21-recovery
        val q=maxOf(1f,u/28f)
        val a=mx+((origin-cx)*u).toFloat()
        if(west!=null && east!=null) {
            // Seven cuts per side. A moving ivory edge turns to gold and
            // then dies back under the original two positions.
            if(abs(y-my)>my+u || abs(a-mx)>mx+u)return
            repeat(2) { side ->
                val span=(((if(side==0)west else east).x-origin)*u).toFloat()
                for(i in 0..6) {
                    val age=d-i
                    if(age !in 1..8)continue
                    val x=a+span*((i+1)/7f)
                    val h=if(i==6)2f else if(i%2==0)1f else .55f
                    val edge=if(age<=2)0xfff3be else if(i==6)0x68f4d8 else 0xff944a
                    b.rect(x-q*1.5f,y-(9-age)*q*h,x+q*1.5f,y+q,((270-age*27) shl 24) or edge)
                }
            }
            return
        }
        val f=flank ?: return
        val z=mx+((f.x-cx)*u).toFloat()
        if(abs(y-my)>my+u || abs(z-mx)>mx+u)return
        for(i in 0..6) {
            val age=d-i
            if(age !in 1..8)continue
            val x=a+(z-a)*((i+1)/7f)
            val t=y-(9-age)*q*(if(i==6)1.5f else .6f)
            val opacity=(270-age*27) shl 24
            b.rect(x-3*q,y-q,x+3*q,y+q,opacity or 0xff9643)
            b.rect(x-q,t-2*q,x+q,t,opacity or if(i%2==0)0xffedb0 else 0x5cf4d3)
        }
    }
}
