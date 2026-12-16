package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import com.shamelessabyss.vesperwake.core.ControlProfile
import com.shamelessabyss.vesperwake.core.MobileInput
import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.StickPose
import kotlin.math.abs
import kotlin.math.min

/** Floating grips draw only while owned. Android pointer IDs survive reorder and crossings. */
internal class MobileHud(private val zoomChanged:(Float)->Unit) {
    private val reducer=MobileInput()
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    private val camera=IntArray(2){-1}
    private var zoom=1f
    private var pinchStart=1f
    private var width=0f
    private var height=0f
    private var thumbTop=.58
    private var inMineMode=true
    private var preferences=ControlProfile()
    private var lastDensity=1f
    var intent=MobileIntent(); private set

    fun size(w:Int,h:Int,density:Float) {
        cancel()
        width=w.toFloat(); height=h.toFloat(); lastDensity=density
        if(w<2 || h<2) return
        val r=min(preferences.sizeDp*density,min(width*.14f,height*.17f)).coerceAtLeast(1f)
        thumbTop=preferences.activationStart/100.0
        reducer.configure(width.toDouble(),height.toDouble(),r.toDouble(),mirrored=preferences.mirrored,
            thumbTopFraction=thumbTop,thumbSideFraction=preferences.activationWidth/100.0,
            deadZone=preferences.deadZonePercent/100.0,gain=preferences.sensitivity/100.0,fixed=preferences.fixed)
        publish()
    }
    fun profile(value:ControlProfile) {
        preferences=value.normalized()
        size(width.toInt(),height.toInt(),lastDensity)
    }
    fun mining(enabled:Boolean) {
        inMineMode=enabled
        reducer.setMineHeld(false)
        publish()
    }
    fun holdUse(held:Boolean) {
        reducer.setMineHeld(held && intent.aimActive)
        publish()
    }
    fun cancel() {
        camera.fill(-1)
        reducer.cancel()
        publish()
    }
    private fun publish() {
        reducer.armMining(inMineMode)
        intent=reducer.snapshot()
    }
    fun handle(event:MotionEvent):Boolean {
        if(width<2 || height<2) return false
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if(event.actionMasked==MotionEvent.ACTION_DOWN) cancel()
                val i=event.actionIndex
                val id=event.getPointerId(i)
                val x=event.getX(i).toDouble(); val y=event.getY(i).toDouble()
                if(!reducer.down(id,x,y) && preferences.pinch && y<height*thumbTop) {
                    val slot=camera.indexOfFirst { it<0 }
                    if(slot>=0 && reducer.downSpare(id,x,y)) {
                        camera[slot]=id
                        pinchStart=zoom
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for(i in 0 until event.pointerCount)
                    reducer.move(event.getPointerId(i),event.getX(i).toDouble(),event.getY(i).toDouble())
                if(camera[0]>=0 && camera[1]>=0) {
                    val next=(pinchStart*reducer.snapshot().pinchScale).toFloat().coerceIn(.78f,1.60f)
                    if(abs(next-zoom)>=.02f) { zoom=next; zoomChanged(zoom) }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id=event.getPointerId(event.actionIndex)
                reducer.up(id)
                for(i in camera.indices) if(camera[i]==id) camera[i]=-1
            }
            MotionEvent.ACTION_CANCEL -> { cancel(); return true }
        }
        publish()
        return true
    }
    fun draw(canvas:Canvas, controls:MobileIntent) {
        controls.moveStick?.let { drawGrip(canvas,it,"MOVE",0xffd8bfeb.toInt()) }
        controls.aimStick?.let { drawGrip(canvas,it,"AIM",0xffa9e7ce.toInt()) }
    }
    private fun drawGrip(canvas:Canvas,stick:StickPose,label:String,accent:Int) {
        val radius=stick.radius.toFloat()
        val x=stick.originX.toFloat(); val y=stick.originY.toFloat()
        val dx=(stick.dx*.70).toFloat(); val dy=(stick.dy*.70).toFloat()
        val alpha=(255*preferences.opacity/100).coerceIn(0,255)
        brush.style=Paint.Style.FILL; brush.color=(alpha*2/3 shl 24) or 0x201831
        canvas.drawCircle(x,y,radius,brush)
        brush.style=Paint.Style.STROKE; brush.strokeWidth=(.038f*radius).coerceAtLeast(1f)
        brush.color=(alpha shl 24) or (accent and 0xffffff)
        canvas.drawCircle(x,y,radius-brush.strokeWidth,brush)
        brush.style=Paint.Style.FILL
        canvas.drawCircle(x+dx,y+dy,.23f*radius,brush)
        brush.color=0xfff3e6f5.toInt(); brush.textSize=.23f*radius; brush.textAlign=Paint.Align.CENTER
        canvas.drawText(label,x,y+.67f*radius,brush)
    }
}
