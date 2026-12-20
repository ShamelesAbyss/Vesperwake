package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import com.shamelessabyss.vesperwake.core.playTouchHeight

/** Main-thread presentation only; no event interception or simulation/keyboard policy. */
internal class TouchRoomNotice {
    private val panel=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xef19132b.toInt() }
    private val text=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xfff4e8fa.toInt() }
    var limited=false; private set
    fun update(width:Int,height:Int,dockTop:Int,density:Float):Int {
        val free=playTouchHeight(height,dockTop,density)
        limited=width>0 && height>0 && (width<2 || free<2)
        return free
    }
    fun baseDescription()=if(limited) "Vesperwake world. $ACCESSIBLE" else
        "Vesperwake world. Move and aim with the sticks. Press Jump or hold Use while aiming."
    fun worldHint(hint:String)=if(limited) "Vesperwake world. $ACCESSIBLE $hint" else "Vesperwake world. $hint"
    fun statusDetail():String?=if(limited) "Keys/controller, or unfold" else null
    fun drawBeforeFrame(canvas:Canvas,width:Int,density:Float) {
        if(!limited || width<=0 || density<=0f) return
        val left=8f*density
        val right=width-left
        if(right<=left) return
        canvas.drawRoundRect(left,5f*density,right,39f*density,6f*density,6f*density,panel)
        val room=right-left-12f*density
        if(room<=0f) return
        fun line(copy:String,baseline:Float) {
            text.textSize=12f*density
            val measured=text.measureText(copy)
            if(measured>room) text.textSize*=room/measured
            canvas.drawText(copy,left+6f*density,baseline*density,text)
        }
        line("No room for thumb controls",19f)
        line("Use keys/controller or unfold",33f)
    }
    private companion object {
        const val ACCESSIBLE="Not enough room for thumb controls. Enlarge or unfold the window, or use a keyboard or controller."
    }
}
