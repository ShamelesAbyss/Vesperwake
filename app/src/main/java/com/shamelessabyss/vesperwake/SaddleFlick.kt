// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** The saddle alone owns this gesture. Direction is in world coordinates,
 * even on a mirrored or repositioned deck. No attack or movement state. */
internal class SaddleFlick {
    enum class Result { WAIT, TAP, LEFT, RIGHT, CANCEL }
    var owner=-1;private set
    private var startX=0f
    private var startY=0f
    private var began=0L
    private var slop=0f
    private var distance=0f
    private var moved=false

    fun begin(id:Int,x:Float,y:Float,time:Long,width:Int,height:Int,density:Float,touchSlop:Int):Boolean {
        if(owner>=0 || id !in 0..31 || time<0 || !density.isFinite() || density<=0 ||
            width<=0 || height<=0 || x !in 0f..width.toFloat() || y !in 0f..height.toFloat())return false
        owner=id
        startX=x;startY=y;began=time
        moved=false
        // Leave room for an outward flick starting at the centre of a
        // minimum-size button next to a gesture inset on a cover screen.
        val size=minOf(width,height).toFloat()
        slop=touchSlop.toFloat().coerceIn(4f*density,10f*density)
        distance=(size*.34f).coerceIn(maxOf(14f*density,slop*1.6f),26f*density)
        return true
    }

    fun cancel() { owner=-1 }

    fun sample(id:Int,x:Float,y:Float,time:Long,end:Boolean):Result {
        if(owner<0 || owner!=id)return Result.WAIT
        val dx=x-startX
        val dy=y-startY
        val dt=time-began
        if(abs(dx)>slop || abs(dy)>slop)moved=true
        val result=when {
            !dx.isFinite() || !dy.isFinite() || dt<0 -> Result.CANCEL
            moved && (dt>320 || abs(dy)>slop && abs(dy)>abs(dx)*.75f) -> Result.CANCEL
            abs(dx)>=distance && abs(dy)<=abs(dx)*.58f -> if(dx<0)Result.LEFT else Result.RIGHT
            !end -> Result.WAIT
            moved -> Result.CANCEL
            else -> Result.TAP
        }
        // A threshold crossing on MOVE consumes UP and every subsequent
        // sample. A coalesced fast flick ending directly in UP also works.
        if(result!=Result.WAIT)cancel()
        return result
    }
}

internal enum class EvadeState { HIDDEN, BLOCKED, REST, READY }

internal fun evadeState(road:WaterRoad?,scene:LeviathanScene?):EvadeState {
    if(road==null || road.session<=0 || !road.expedition || road.verb==11 ||
        road.wild?.get(14)!=0 || road.roots?.dead!=false)return EvadeState.HIDDEN
    val stance=road.roots
    return when {
        stance.riding || stance.hooked || stance.crouched || stance.guarding>0 -> EvadeState.BLOCKED
        scene==null || scene.evadeRest==0 -> EvadeState.READY
        scene.evadeRest<0 -> EvadeState.BLOCKED
        else -> EvadeState.REST
    }
}

/** Captured at contact. Starting in cooldown cannot arm a future dodge. */
internal data class SaddlePress(val session:Long,val controls:Long,val tool:Long,val ready:Boolean) {
    fun matches(sid:Long,generation:Long,revision:Long)=session>0 && sid==session &&
        controls==generation && tool==revision
}

/** One world-lane submission. Discard instead of carrying a direction
 * through pause, stance changes, a different expedition or a long stall. */
internal class EvadeRequest(val press:SaddlePress,val direction:Int,private val tick:Long) {
    fun valid(now:Long,sid:Long,generation:Long,revision:Long)=press.ready &&
        (direction==1 || direction== -1) && press.matches(sid,generation,revision) &&
        tick>=0 && now>=tick && now-tick<=6L
}
