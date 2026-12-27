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
    private data class Aim(val point:WorldPoint,val relative:Boolean,val at:Long,
                           val lane:ToolRay.PickLane=ToolRay.PickLane.NONE)
    private val selected=AtomicReference<Aim?>(null)
    fun clear(){selected.set(null)}
    fun pin(point:WorldPoint,now:Long){selected.set(Aim(point,false,now))}
    val pickLane get()=selected.get()?.lane ?: ToolRay.PickLane.NONE
    fun steer(point:WorldPoint,now:Long,continuing:Boolean=false){
        val previous=if(continuing)pickLane else ToolRay.PickLane.NONE
        selected.set(Aim(point,true,now,previous.follow(point.x,point.y)))
    }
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

/** A released world tap retains its own direction and exact tile. A lower
 * thumb that is still aiming cannot retarget the pending release. */
fun MobileIntent.directTap(point:WorldPoint,x:Double,y:Double):MobileIntent? {
    val dx=point.x-x
    val dy=point.y-y
    val length=hypot(dx,dy)
    if(!length.isFinite())return null
    return copy(aimX=if(length>.0001)dx/length else 1.0,aimY=if(length>.0001)dy/length else 0.0,
        aimActive=true,mineRequested=true,aimStick=null,point=point,smart=false,locked=false,pickLane=ToolRay.PickLane.NONE)
}

/** UI-lane ownership of direct world taps. A second upper contact
 * belongs to the camera until all such pointers leave, even if a lower
 * thumb is still walking. Never synthesize a tap when a long hold ends. */
class WorldContact {
    private var upper=0
    private var startX=0f
    private var startY=0f
    private var moved=false
    private var steady=false
    private var anchor:WorldPoint?=null
    private var midX=0f
    private var midY=0f
    private var scale=0f
    val anchored get()=owner>=0 && anchor!=null
    var owner=-1;private set
    var x=0f;private set
    var y=0f;private set
    @Volatile var since=0L;private set
    @Volatile private var armed=false

    // Use permission belongs to this pointer at DOWN. An explicit Use press
    // or changing the tool or fire mode retires it without losing the aim.
    fun disarm(){armed=false}
    fun holdingUse(now:Long)=armed && now-since>=HOLD_MS
    // Transferring aim to Use or switching profile does not lift any
    // fingers. A replacement upper finger is still part of this pinch.
    fun retire() { disarm();owner=-1;anchor=null }
    fun reserve(id:Int) {
        if(id in 0..31)upper=upper or (1 shl id)
        retire()
    }
    fun cancel(){retire();upper=0}
    fun down(id:Int,px:Float,py:Float,now:Long,steady:Boolean=false,allowUse:Boolean=true):Boolean {
        if(id !in 0..31 || !px.isFinite() || !py.isFinite())return false
        val mask=1 shl id
        val first=upper==0
        upper=upper or mask
        anchor=null
        if(!first){disarm();owner=-1;return false}
        this.steady=steady
        scale=0f
        owner=id;since=now;startX=px;startY=py;x=px;y=py;moved=false
        armed=allowUse
        return true
    }
    fun move(id:Int,px:Float,py:Float,unit:Float):Boolean {
        if(id<0 || id!=owner)return false
        if(!px.isFinite() || !py.isFinite() || !unit.isFinite() || unit<=0f){disarm();owner=-1;return false}
        // Android replays the stationary pointer on every movement-stick
        // packet. Keep its world point through the same slop used for taps.
        // Filter tremor only after entering a drag. A slow first crossing
        // can be a single pixel beyond the last in-slop history sample.
        if(moved && anchor!=null && hypot(px-x,py-y)<.015f*unit)return true
        moved=moved || hypot(px-startX,py-startY)>.2f*unit
        if(moved && (px!=x || py!=y))anchor=null
        x=px;y=py
        return true
    }
    fun up(id:Int,now:Long,placeOnRelease:Boolean=false):Boolean {
        if(id !in 0..31)return false
        upper=upper and (1 shl id).inv()
        if(id!=owner)return false
        val permitted=armed
        disarm()
        owner=-1;anchor=null
        // A placed block still requires one explicit release over the shown
        // preview, even when the player has examined it for a long time.
        return permitted && !moved && (placeOnRelease || now-since in 0L until HOLD_MS)
    }

    fun project(tiles:Int,mx:Float,my:Float,cx:Double,cy:Double,unit:Float):WorldPoint? {
        if(owner<0)return null
        // A new viewport needs a new pointer. A camera pan, walk or recoil
        // on the same pane must never turn a hold into another cell edit.
        if(!mx.isFinite() || !my.isFinite() || !unit.isFinite() || unit<=0f ||
            !cx.isFinite() || !cy.isFinite() ||
            scale!=0f && (midX!=mx || midY!=my || scale!=unit)){
            retire()
            return null
        }
        anchor?.let { return it }
        midX=mx;midY=my;scale=unit
        val py=if(tiles<=0)y else (y-unit*tiles).coerceAtLeast(minOf(y,.5f*unit))
        val aim=WorldPoint.project(x,py,mx,my,cx,cy,unit)
        if(steady)anchor=aim
        return aim
    }

    companion object {const val HOLD_MS=160L}
}
