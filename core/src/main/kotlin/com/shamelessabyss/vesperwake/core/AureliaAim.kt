// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.atomic.AtomicReference
import kotlin.math.hypot

/** HK, a read-only query on RRT1. Input comes from the same signed axes as
 * Hook. Anchor geometry is always resolved on the native simulation lane. */
data class GrapplePreview(val query:Int,val column:Int,val row:Int,val generation:Long) {
    companion object {
        fun page(command:Int):Int {
            val dx=command shr 16
            val dy=command.toShort().toInt()
            if(dx !in -100..100 || dy !in -100..-1)return 0
            return 0x484b0000 or ((dx and 255) shl 8) or (dy and 255)
        }

        fun read(query:Int,words:IntArray,generation:Long):GrapplePreview? {
            if(query ushr 16!=0x484b || words.size!=28 || words[0]!=query)return null
            return GrapplePreview(query,words[1],words[2],generation)
        }
    }
}

/** A touch pins a world coordinate. An attack stick leaves a direction
 * relative to the moving player. Retire old selections once walking
 * actually takes over, so they cannot snap back when the player stops. */
class WorldAimMemory {
    private data class Aim(val point:WorldPoint,val relative:Boolean,val at:Long)
    private val selected=AtomicReference<Aim?>(null)
    fun clear(){selected.set(null)}
    fun pin(point:WorldPoint,now:Long){selected.set(Aim(point,false,now))}
    fun steer(point:WorldPoint,now:Long){selected.set(Aim(point,true,now))}
    fun release(now:Long){
        val old=selected.get() ?: return
        selected.compareAndSet(old,old.copy(at=now))
    }
    fun target(x:Double,y:Double,walk:Boolean,now:Long):WorldPoint? {
        val choice=selected.get() ?: return null
        if(walk && now-choice.at>=650 && selected.compareAndSet(choice,null))return null
        return if(choice.relative)WorldPoint(x+choice.point.x,y+choice.point.y) else choice.point
    }
}

/** UI-lane ownership of direct world taps. A second upper contact
 * belongs to the camera until all such pointers leave, even if a lower
 * thumb is still walking. Never synthesize a tap when a long hold ends. */
class WorldContact {
    private var upper=0
    private var startX=0f
    private var startY=0f
    private var moved=false
    var owner=-1;private set
    var x=0f;private set
    var y=0f;private set
    var since=0L;private set

    fun cancel(){owner=-1;upper=0}
    fun down(id:Int,px:Float,py:Float,now:Long):Boolean {
        if(id !in 0..31 || !px.isFinite() || !py.isFinite())return false
        val mask=1 shl id
        val first=upper==0
        upper=upper or mask
        if(!first){owner=-1;return false}
        owner=id;since=now;startX=px;startY=py;x=px;y=py;moved=false
        return true
    }
    fun move(id:Int,px:Float,py:Float,unit:Float):Boolean {
        if(id<0 || id!=owner)return false
        if(!px.isFinite() || !py.isFinite() || !unit.isFinite() || unit<=0f){owner=-1;return false}
        x=px;y=py
        moved=moved || hypot(x-startX,y-startY)>.2f*unit
        return true
    }
    fun up(id:Int,now:Long,placeOnRelease:Boolean=false):Boolean {
        if(id !in 0..31)return false
        upper=upper and (1 shl id).inv()
        if(id!=owner)return false
        owner=-1
        // A placed block still requires one explicit release over the shown
        // preview, even when the player has examined it for a long time.
        return !moved && (placeOnRelease || now-since in 0L until HOLD_MS)
    }

    fun project(tiles:Int,mx:Float,my:Float,cx:Double,cy:Double,unit:Float):WorldPoint? {
        if(owner<0 || !mx.isFinite() || !my.isFinite())return null
        val py=if(tiles<=0)y else (y-unit*tiles).coerceAtLeast(minOf(y,.5f*unit))
        return WorldPoint.project(x,py,mx,my,cx,cy,unit)
    }

    companion object {const val HOLD_MS=160L}
}
