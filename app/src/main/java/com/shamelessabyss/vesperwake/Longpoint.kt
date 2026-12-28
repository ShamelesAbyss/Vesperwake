// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Presentation of one already-paid spear counter. Two reads bracket the
 * same command on WorldLane, with no simulation step between them. A timer
 * reaching zero or a projectile connecting on a later tick cannot pay it. */
internal class Longpoint private constructor(
    private val session:Long, private val start:Long, private val terrain:Long,
    private val contacts:Int, private val target:PatrolMember?,
) {
    companion object {
        fun paid(sid:Long,tick:Long,epoch:Long,before:LeviathanScene,after:LeviathanScene?):Longpoint? {
            if(sid<=0 || tick<0 || after==null || before.riposte<=0 || before.recovery!=0 ||
                after.riposte!=0 || after.recovery!=10 || after.blocks!=before.blocks ||
                after.contacts<=before.contacts || before.contacts<0)return null
            // At most two patrol members. Suppress the directional accent if
            // the contact could belong to either of two overlapping actors.
            var struck:PatrolMember?=null
            if(after.contacts-before.contacts==1) {
                val a=after.patrol(0)
                val b=after.patrol(1)
                for(i in 0..1) {
                    val old=before.patrol(i) ?: continue
                    if(!old.hostile || unchanged(old,a) || unchanged(old,b))continue
                    if(struck!=null){struck=null;break}
                    struck=old
                }
            }
            return Longpoint(sid,tick,epoch,after.contacts,struck)
        }

        private fun unchanged(old:PatrolMember,now:PatrolMember?)=now!=null &&
            old.species==now.species && old.x==now.x && old.y==now.y && old.hp==now.hp

        fun stance(base:TrailPose,armed:Boolean,moving:Boolean,grounded:Boolean,animate:Boolean,
                   field:LeviathanScene?,hit:Longpoint?):TrailPose {
            if(!armed || !grounded || moving || !animate || field==null)return base
            if(hit!=null && (base==TrailPose.LUNGE || base==TrailPose.COIL))return when(field.recovery) {
                9,10 -> TrailPose.FLECHE
                7,8 -> TrailPose.EXTEND
                in 4..6 -> TrailPose.DRAW_BACK
                in 1..3 -> TrailPose.GATHER
                else -> base
            }
            if(base!=TrailPose.NORMAL || field.recovery!=0 || field.riposte<=0)return base
            return if(field.riposte>74)TrailPose.SET_POINT else TrailPose.POISE
        }
    }

    fun current(sid:Long,tick:Long,epoch:Long,f:LeviathanScene?)=session==sid &&
        terrain==epoch && tick>=start && tick-start<10 && f?.contacts==contacts && f.recovery in 1..10

    // A planted counter can answer a hunter behind the last travel direction.
    // The contact is quantized in 1/64 tiles. Preserve facing on a vertical hit.
    fun facing(heroX:Double,fallback:Boolean):Boolean {
        val dx=(target ?: return fallback).x-heroX
        return if(!dx.isFinite() || abs(dx)<=1.0/64)fallback else dx<0
    }

    /** A pearl impact and four copper barbs shrink on the Rust cooldown.
     * Draw at the old contact, never at an extrapolated lock position. */
    fun mark(batch:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,remaining:Int) {
        val foe=target ?: return
        if(remaining !in 3..10 || !batch.canFitScene(14) || u !in 1f..2048f)return
        val x=mx+((foe.x-cx)*u).toFloat()
        val y=my+((foe.y-cy)*u).toFloat()
        if(abs(x-mx)>mx+u || abs(y-my)>my+u)return
        val q=maxOf(1f,u/22)
        val d=11-remaining
        val color=if(d<=3)0xfffff4cf.toInt() else 0xfff69d5e.toInt()
        if(d<5) {
            batch.rect(x-q,y-4*q,x+q,y+4*q,color)
            batch.rect(x-4*q,y-q,x+4*q,y+q,color)
        }
        for(s in -1..1 step 2) for(t in -1..1 step 2) {
            for(j in 0..2) {
                val dx=x+s*(d+4+j)*q
                val dy=y+t*(d+2+j)*q
                batch.rect(dx-q,dy-q,dx+q,dy+q,if(j==2)color else 0xc9e87943.toInt())
            }
        }
    }
}
