// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.WorldPoint
import kotlin.math.*

/** A presentation of a single live LEV1 actor, never a combat command. */
internal class PatrolMember(val slot:Int,val count:Int,val species:Int,val state:Int,
                           val x:Double,val y:Double,val hp:Int) {
    // wake_patrol uses the second species in each non-aquatic habitat.
    // Only actively stalking, flanking, winding up, attacking or recovering
    // actors qualify. Never lock an idle, foraging or retreating silhouette.
    val hostile get()=species in 5..43 && species%2==1 && species!=15 && species!=17 &&
        state in 4..9 && hp in 1..40
}

/** The wire has no entity ID. Keep the original ordered slot only while
 * composition and motion are unambiguous. Never search for a replacement. */
internal class PatrolLock private constructor(private val member:PatrolMember,
    private val session:Long,private val tick:Long,private val token:Any,private val hitTick:Long?) {
    val point=WorldPoint(member.x,member.y)
    val hp=member.hp

    // Only the already tracked actor may light the quill. A change to
    // the packed composition invalidates it until follow() resolves.
    fun pointsAt(sid:Long,foe:PatrolMember)=sid==session && member.slot==foe.slot &&
        member.count==foe.count && member.species==foe.species && foe.hp<=member.hp

    fun admits(current:PatrolLock?,now:Long)=token===current?.token && now-tick in 0L..8L

    fun aim(road:WaterRoad?,base:MobileIntent,x:Double,y:Double,manual:Boolean,use:Boolean):MobileIntent? {
        if(manual || base.aimActive || road?.session!=session || road.duel)return null
        val dx=point.x-x
        val dy=point.y-y
        val distance=hypot(dx,dy)
        if(!distance.isFinite() || distance<.01)return null
        return base.copy(aimX=dx/distance,aimY=dy/distance,point=point,aimActive=true,locked=true,
            mineRequested=use,aimStick=null)
    }

    companion object {
        fun select(road:WaterRoad?,scene:LeviathanScene?,tick:Long,x:Double,y:Double,
                   halfWidth:Double,halfHeight:Double,prior:PatrolLock?,steer:MobileIntent?,
                   open:(Int,Int)->Boolean):PatrolLock? {
            if(road==null || scene==null || !road.expedition || road.session<=0 || road.verb==11 ||
                road.roots?.dead!=false || road.wild?.getOrNull(14)!=0 || tick<0 ||
                !x.isFinite() || !y.isFinite() || halfWidth<=0 || halfHeight<=0)return null
            val dt=if(prior==null)0 else tick-prior.tick
            if(prior!=null && (prior.session!=road.session || dt !in 0L..12L))return null
            val first=scene.patrol(0) ?: return null
            val second=scene.patrol(1)
            var best:PatrolMember?=null
            var score=Double.POSITIVE_INFINITY
            for(i in 0..1){
                val actor=if(i==0)first else second ?: continue
                if(!actor.hostile)continue
                if(prior!=null){
                    val was=prior.member
                    if(was.slot!=i || was.count!=actor.count || was.species!=actor.species || actor.hp>was.hp)continue
                    val tolerance=.06+dt*.065
                    // Give the same injured slot room for the horizontal impulse
                    // in the Rust adapter (11 tiles/s for at most ten ticks).
                    // Never expand vertical, visibility or identity tolerance.
                    val age=prior.hitTick?.let { tick-it }
                    val kick=if(actor.hp<was.hp || age!=null && age in 0L..10L)
                        minOf(1.02,dt*(11.0/60.0)) else 0.0
                    fun near(a:PatrolMember)=hypot(maxOf(0.0,abs(a.x-was.x)-kick),a.y-was.y)<=tolerance
                    if(!near(actor))continue
                    val other=if(i==0)second else first
                    if(other!=null && other.species==was.species &&
                        near(other))return null
                }
                val dx=actor.x-x
                val dy=actor.y-y
                val distance=hypot(dx,dy)
                if(distance !in .01..13.0 || abs(dx)>halfWidth || abs(dy)>halfHeight ||
                    !clear(x,y,actor.x,actor.y,open))continue
                val cost=if(steer?.aimActive==true)
                    distance+8*(1-(dx*steer.aimX+dy*steer.aimY)/distance) else distance
                if(cost<score){score=cost;best=actor}
            }
            val actor=best ?: return null
            if(second!=null && first.species==second.species &&
                hypot(first.x-second.x,first.y-second.y)<.1)return null
            val hit=if(prior!=null && actor.hp<prior.hp)tick else prior?.hitTick
            return PatrolLock(actor,road.session,tick,prior?.token ?: Any(),hit)
        }

        // Supercover the short visible segment, including both faces at a
        // corner. Rust checks actual hits, reach, ammo and terrain again.
        private fun clear(x:Double,y:Double,tx:Double,ty:Double,open:(Int,Int)->Boolean):Boolean {
            var col=floor(x).toInt()
            var row=floor(y).toInt()
            val endX=floor(tx).toInt()
            val endY=floor(ty).toInt()
            val sx=endX.compareTo(col)
            val sy=endY.compareTo(row)
            val dx=abs(tx-x)
            val dy=abs(ty-y)
            if(!open(col,row))return false
            repeat(28){
                if(col==endX && row==endY)return true
                val a=if(col==endX)Double.POSITIVE_INFINITY else (if(sx>0)col+1-x else x-col)/dx
                val b=if(row==endY)Double.POSITIVE_INFINITY else (if(sy>0)row+1-y else y-row)/dy
                if(abs(a-b)<1e-9){
                    if(!open(col+sx,row) || !open(col,row+sy))return false
                    col+=sx
                    row+=sy
                }else if(a<b)col+=sx else row+=sy
                if(!open(col,row))return false
            }
            return false
        }
    }
}
