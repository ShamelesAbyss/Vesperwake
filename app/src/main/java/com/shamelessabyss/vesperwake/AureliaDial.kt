// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.Button
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.MobileIntent
import kotlin.math.atan2
import kotlin.math.roundToInt

/** One read-only compass on the movable Use rim. Quantization limits
 * invalidations in a quiet scene. It never changes the submitted vector. */
internal class AureliaDial {
    private val needle=Path().apply {
        moveTo(48f,0f);lineTo(32f,-9f);lineTo(35f,0f);lineTo(32f,9f);close()
    }
    private val facet=Path().apply {
        moveTo(45f,0f);lineTo(34f,-7f);lineTo(36f,0f);close()
    }
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin=Paint.Join.ROUND
        strokeCap=Paint.Cap.ROUND
    }
    private var bearing=-1
    private var mode=-1
    private var tracking=false
    private var automatic=false
    private var requesting=false
    private var smart=false
    val visible get()=bearing>=0

    /** All labels stay on their original controls, including on pre-30
     * devices. Never announce an event for every angular adjustment. */
    fun update(input:MobileIntent?,cursor:AureliaCursor,armed:Boolean,tools:List<Button>):Boolean {
        val next=if(input==null || !input.aimActive || input.point==null ||
            !input.aimX.isFinite() || !input.aimY.isFinite() || input.aimX==0.0 && input.aimY==0.0) -1
            else ((atan2(input.aimY,input.aimX)*72/Math.PI).roundToInt()+144)%144
        val lock=input?.locked==true
        val auto=cursor.fire
        val work=input?.mineRequested==true
        val assisted=input?.smart ?: cursor.smart
        val state=(if(cursor.smart)1 else 0) or (if(auto)2 else 0) or (if(armed)4 else 0) or
            (if(cursor.locked)8 else 0) or (if(lock)16 else 0) or (cursor.profile shl 5)
        val redraw=bearing!=next || tracking!=lock || requesting!=work || smart!=assisted || mode!=state
        bearing=next
        tracking=lock
        automatic=auto
        requesting=work
        smart=assisted
        if(mode!=state) {
            mode=state
            val aim=if(auto)"Aim and Use" else "Aim Only"
            val target=when {
                lock -> "Tracking"
                cursor.locked -> "Lock paused by manual aim"
                armed -> "Weapon drawn"
                else -> "Unlocked"
            }
            describe(tools[0],if(cursor.smart)"Smart Cursor" else "Manual Cursor",
                if(cursor.smart)"Find the first reachable surface" else "Aim at an exact tile")
            describe(tools[1],aim,if(auto)"Hold a world target to use" else "Aim first, then tap Use")
            describe(tools[2],target,"Tap to track · hold to draw or sheathe")
            describe(tools[4],cursor.profileName,"Switch targeting profile")
        }
        return redraw
    }
    private fun describe(v:Button,state:String,hint:String) {
        ViewCompat.setStateDescription(v,state)
        v.tooltipText="$state · $hint"
    }
    fun draw(c:Canvas,use:Button) {
        if(!visible || use.visibility!=View.VISIBLE || use.alpha<=0f)return
        val side=minOf(use.width,use.height)
        if(side<=0)return
        val save=c.save()
        c.translate(use.left+use.width*.5f,use.top+use.height*.5f)
        c.rotate(bearing*2.5f)
        c.scale(side*.01f,side*.01f)
        val shade=0xff180f27.toInt()
        val color=when {
            tracking -> 0xffff8fa4.toInt()
            smart -> 0xffffd075.toInt()
            else -> 0xff85ffdf.toInt()
        }
        fun paint(ink:Int,width:Float) {
            brush.style=if(width==0f)Paint.Style.FILL else Paint.Style.STROKE
            brush.strokeWidth=width
            brush.color=ink
            brush.alpha=(255*use.alpha).roundToInt()
        }
        // A dark outline crosses the cooldown ring without concealing its
        // span. A hollow point means Aim Only, a filled point Aim and Use.
        paint(shade,4f);c.drawPath(needle,brush)
        paint(if(automatic)color else shade,0f);c.drawPath(needle,brush)
        if(automatic) {
            paint(0xfffff6da.toInt(),0f);c.drawPath(facet,brush)
        } else {
            paint(color,2.1f);c.drawPath(needle,brush)
        }
        // Capped wings mark a real lock. The pearl indicates a request,
        // never a claim of a successful strike or resource expenditure.
        if(tracking)for(sideSign in -1..1 step 2) {
            val y=sideSign*12f
            paint(shade,5f);c.drawLine(30f,y,36f,y,brush)
            paint(color,2f);c.drawLine(30f,y,36f,y,brush)
        }
        if(requesting) {
            paint(shade,0f);c.drawCircle(29f,0f,4f,brush)
            paint(0xfffff9eb.toInt(),0f);c.drawCircle(29f,0f,2.4f,brush)
        }
        c.restoreToCount(save)
    }
}
