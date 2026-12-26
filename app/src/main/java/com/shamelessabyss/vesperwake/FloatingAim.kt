// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.hypot

/** UI input only. A displacement from the actual thumb-down position is
 * either a player-relative bearing or a fine nudge around one world pin. */
internal class FloatingAim {
    private var origin:WorldPoint?=null
    private var last:WorldPoint?=null
    val absolute get()=origin!=null

    fun begin(pin:WorldPoint?) {
        origin=pin
        last=pin
    }

    fun steer(dx:Float,dy:Float,dead:Int,sensitivity:Int,manual:Boolean):WorldPoint? {
        val mag=hypot(dx.toDouble(),dy.toDouble())
        val zone=dead/100.0
        if(!mag.isFinite() || mag<=zone || mag==0.0)return null
        val gain=sensitivity/100.0
        if(!manual){
            val range=(mag*gain).coerceIn(.06,1.0)*ToolRay.MAX_RANGE
            return WorldPoint(dx/mag*range,dy/mag*range)
        }
        // Reserve the whole active radius for small distance changes. A
        // re-grip on a pin starts with zero offset, even at a large dead zone.
        val t=((mag-zone)*gain/(1-zone)).coerceIn(0.0,1.0)
        val pin=origin
        val range=if(pin==null).65+(ToolRay.MAX_RANGE-.65)*t else 2.0*t
        val x=(pin?.x ?: 0.0)+dx/mag*range
        val y=(pin?.y ?: 0.0)+dy/mag*range
        // One small spatial tolerance, no tick-dependent easing or drift.
        // Replayed MOVE events cannot advance the cursor on their own.
        last?.let { if(hypot(x-it.x,y-it.y)<.02)return it }
        return WorldPoint(x,y).also { last=it }
    }

    companion object {
        // A fixed-layout resting knob is a drawing pose. Its zero strength
        // cannot override a world pin or the Use button's stored bearing.
        fun activeStick(input:MobileIntent,manual:Boolean)=input.aimStick?.takeIf { input.aimActive && !manual }

        /** The lower aim stick already contains its sensitivity-adjusted
         * displacement. Its normalized direction alone loses the radius. */
        fun lower(input:MobileIntent,x:Double,y:Double):WorldPoint? {
            val stick=input.aimStick ?: return null
            if(!input.aimActive || !stick.radius.isFinite() || stick.radius<=0)return null
            val r=hypot(stick.dx,stick.dy)/stick.radius
            if(!r.isFinite() || r<=0)return null
            val range=(r*ToolRay.MAX_RANGE).coerceIn(.65,ToolRay.MAX_RANGE)
            return WorldPoint(x+input.aimX*range,y+input.aimY*range)
        }
    }
}

/** Own only the pointer which pressed Use, even if a second finger
 * lands inside the same remapped button. Coordinates are local pixels. */
internal class UseContact {
    var owner=-1;private set
    private var x=0f
    private var y=0f
    var dx=0f;private set
    var dy=0f;private set

    fun begin(id:Int,px:Float,py:Float) {
        owner=id
        x=px
        y=py
        dx=0f
        dy=0f
    }
    fun move(id:Int,px:Float,py:Float,width:Int,height:Int):Boolean {
        if(owner<0 || id!=owner || width<=0 || height<=0 || !px.isFinite() || !py.isFinite())return false
        dx=(px-x)*2/width
        dy=(py-y)*2/height
        return true
    }
    /** A fast flick may have no MOVE. Only the owning UP has authority to
     * finish this drag. A null result leaves the actual owner untouched. */
    fun finish(id:Int,px:Float,py:Float,width:Int,height:Int):Boolean? {
        if(owner<0 || id!=owner)return null
        val valid=move(id,px,py,width,height)
        release(id)
        return valid
    }
    fun release(id:Int):Boolean {
        if(owner<0 || id!=owner)return false
        owner=-1
        return true
    }
}
