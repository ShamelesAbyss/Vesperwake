// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import com.shamelessabyss.vesperwake.core.ToolRay
import kotlin.math.*

/** An isolated control preview using the same floating bearing calculation
 * as Use. No access to Field, inventory, simulation or world commands. */
internal class AimPractice(context:Context, private val manual:Boolean):View(context) {
    private val d=resources.displayMetrics.density
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND }
    private val kite=Path()
    private val ray=FloatingAim()
    private var zone=15
    private var gain=100
    private var finger=-1
    private var x0=0f
    private var y0=0f
    private var dx=0f
    private var dy=0f
    private val radius get()=min(width*.205f,height*.395f).coerceAtLeast(1f)
    private var tx=0f
    private var ty=0f
    var active=false
        private set

    init {
        background=VesperSurface(context,VesperSurface.Kind.INK)
        contentDescription="Practice aim. Drag to compare your thumb on the left with the cursor on the right."
    }

    fun tune(dead:Int,sensitivity:Int) {
        zone=dead
        gain=sensitivity
        ray.begin(null)
        refresh()
    }

    private fun refresh() {
        val point=ray.steer(dx,dy,zone,gain,manual)
        active=point!=null
        tx=((point?.x ?: 0.0)/ToolRay.MAX_RANGE).toFloat()
        ty=((point?.y ?: 0.0)/ToolRay.MAX_RANGE).toFloat()
        invalidate()
    }

    private fun finish() {
        finger=-1
        parent?.requestDisallowInterceptTouchEvent(false)
        dx=0f
        dy=0f
        ray.begin(null)
        refresh()
    }

    override fun onDetachedFromWindow() { finish(); super.onDetachedFromWindow() }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if(!isEnabled)return false
                parent?.requestDisallowInterceptTouchEvent(true)
                finger=event.getPointerId(0)
                x0=event.x
                y0=event.y
                ray.begin(null)
                dx=0f
                dy=0f
                refresh()
            }
            MotionEvent.ACTION_MOVE -> {
                val i=event.findPointerIndex(finger)
                if(i<0)finish() else {
                    dx=(event.getX(i)-x0)/radius
                    dy=(event.getY(i)-y0)/radius
                    refresh()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finish()
            MotionEvent.ACTION_POINTER_UP -> if(event.getPointerId(event.actionIndex)==finger)finish()
        }
        return true
    }

    override fun onDraw(c:Canvas) {
        val r=radius
        val cy=height*.5f
        val first=width*.25f
        val second=width*.75f
        pen.style=Paint.Style.FILL
        pen.color=0x49ef9e62
        c.drawCircle(first,cy,r*zone/100f,pen)
        pen.style=Paint.Style.STROKE
        pen.strokeWidth=d*1.3f
        for(i in 0..1) {
            val x=if(i==0)first else second
            pen.color=0xff685579.toInt()
            c.drawCircle(x,cy,r,pen)
            c.drawCircle(x,cy,r*.5f,pen)
            for(j in 0..3) {
                val ax=when(j){0->1;1->-1;else->0}
                val ay=when(j){2->1;3->-1;else->0}
                pen.color=FieldworkSkin.amber
                c.drawLine(x+ax*r*.87f,cy+ay*r*.87f,x+ax*r*1.06f,cy+ay*r*1.06f,pen)
            }
        }
        pen.color=0xffefaa75.toInt()
        c.drawCircle(first,cy,r*zone/100f,pen)
        val scale=r/max(1f,hypot(dx,dy))
        val px=first+dx*scale
        val py=cy+dy*scale
        pen.color=FieldworkSkin.amber
        c.drawLine(first,cy,px,py,pen)
        pen.style=Paint.Style.FILL
        c.drawCircle(px,py,4.4f*d,pen)
        pen.color=if(active)FieldworkSkin.seaGlass else FieldworkSkin.dim
        val x=second+tx*r
        val y=cy+ty*r
        c.drawLine(second,cy,x,y,pen)
        val s=5f*d
        kite.rewind()
        kite.moveTo(x,y-s)
        kite.lineTo(x+s,y)
        kite.lineTo(x,y+s)
        kite.lineTo(x-s,y)
        kite.close()
        c.drawPath(kite,pen)
        pen.style=Paint.Style.STROKE
        c.drawCircle(x,y,1.55f*s,pen)
    }
}
