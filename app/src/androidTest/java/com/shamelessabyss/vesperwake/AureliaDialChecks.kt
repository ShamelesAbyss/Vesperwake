// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.*
import kotlin.math.abs
import kotlin.math.hypot

/** The same input mixer and Vulkan command stream used by Field. Isolate
 * settings even when dispatched from an active expedition window. */
internal object AureliaDialChecks {
    fun verify(context:Context,mirror:Boolean) {
        val prefs=context.getSharedPreferences("fixture_sail_27",0)
        val scope=object:ContextWrapper(context) {
            override fun getSharedPreferences(name:String?,mode:Int):SharedPreferences {
                check(name=="night_hud")
                return prefs
            }
        }
        check(prefs.edit().clear().putInt("current_wide",2).commit())
        try {
            check(rightStickX { true }==MotionEvent.AXIS_RX)
            check(rightStickX { it!=MotionEvent.AXIS_RY }==MotionEvent.AXIS_Z)
            check(rightStickX { it==MotionEvent.AXIS_RX || it==MotionEvent.AXIS_RZ }==-1)
            val cursor=AureliaCursor(scope)
            cursor.pane("cover")
            val pad=ExternalAxes(.7,.3,-.4)
            val idle=MobileIntent(aimStick=StickPose(0.0,0.0,0.0,0.0,46.0))
            fun mix(axes:ExternalAxes=pad,touch:MobileIntent=idle,push:Boolean=false,
                    seen:AimEncounter=cursor.encounter)=cursor.resolveLive(
                touch,axes,push,false,.5,7.28,null,false,seen)
            fun reaches(intent:MobileIntent,distance:Double) {
                val p=checkNotNull(intent.point)
                check(abs(hypot(p.x-.5,p.y-7.28)-distance)<1e-7)
            }
            val smart=mix()
            check(smart.aimActive && smart.aimHeld && smart.smart && !smart.mineRequested && smart.aimStick==null)
            check(abs(smart.aimX-.6)<1e-7 && abs(smart.aimY+.8)<1e-7)
            reaches(smart,(ToolRay.MIN_RANGE+ToolRay.MAX_RANGE)*.5)
            check(mix(push=true).mineRequested)
            check(!mix(ExternalAxes(),push=true).mineRequested)
            check(!mix(push=true,seen=AimEncounter(null)).mineRequested)
            cursor.pane("wide") // Building defaults to Manual and Aim Only
            val manual=mix()
            reaches(manual,ToolRay.MAX_RANGE*.5)
            check(!manual.smart && !manual.mineRequested && mix(push=true).mineRequested)
            reaches(mix(ExternalAxes(0.0,-.02,.0)),.65)
            reaches(mix(ExternalAxes(0.0,-1.0,.0)),ToolRay.MAX_RANGE)
            // Stale auto-use on a lower thumb cannot bypass Aim Only just
            // because an independent connected pad is also deflected.
            val thumb=MobileIntent(moveAxis=-1.0,aimX=-1.0,aimActive=true,mineRequested=true,
                aimStick=StickPose(0.0,0.0,-10.0,0.0,40.0))
            val mixed=mix(touch=thumb)
            check(mixed.aimX<-.999 && mixed.moveAxis<0 && !mixed.mineRequested)
            reaches(mixed,ToolRay.MAX_RANGE*.25)
            cursor.press()
            cursor.drag(0f,1f)
            check(mix(push=true).let { it.aimY>.99 && !it.mineRequested })
            cursor.release()
            val down=mix(ExternalAxes())
            check(down.aimY>.99 && !down.mineRequested && cursor.confirmsPoint(down,.5,7.28))
            check(!cursor.confirmsPoint(down.copy(locked=true),.5,7.28))
            check(!cursor.confirmsPoint(manual,.5,7.28))
            val locked=smart.copy(locked=true,mineRequested=true)
            val batch=LumenQuadBatch(29,4)
            fun draw(input:MobileIntent,tick:Long) {
                batch.clear()
                cursor.draw(batch,input,.5,7.28,240f,160f,22f,Tile.AIR,null,null,false,tick,still=true)
                check(batch.dropped==0 && batch.count in 1..25)
            }
            draw(manual,0)
            check(batch.count==25)
            draw(locked,12)
            val still=batch.floats.copyOf(16*batch.count)
            draw(locked,29)
            check(still.contentEquals(batch.floats.copyOf(16*batch.count)))
            val compact=LumenQuadBatch(22,4)
            cursor.draw(compact,manual,.5,7.28,240f,160f,22f,Tile.AIR,null,null,false,42)
            check(compact.count in 1..18 && compact.dropped==0)
            val dial=AureliaDial()
            val tools=List(5){ Button(context) }
            val use=Button(context)
            val east=manual.copy(aimX=1.0,aimY=0.0)
            check(dial.update(east,cursor,false,tools) && dial.visible)
            check(!dial.update(east,cursor,false,tools))
            check(ViewCompat.getStateDescription(tools[0])=="Manual Cursor")
            check(ViewCompat.getStateDescription(tools[1])=="Aim Only")
            val image=Bitmap.createBitmap(308,160,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(image)
            for(size in listOf(48,96,128)) {
                val left=if(mirror)10 else image.width-10-size
                use.layout(left,10,left+size,10+size)
                image.eraseColor(0)
                dial.draw(canvas,use)
                check(image.getPixel(left+size*9/10,10+size/2)!=0)
                check(image.getPixel(left+size/10,10+size/2)==0)
            }
            use.visibility=View.INVISIBLE
            image.eraseColor(0)
            dial.draw(canvas,use)
            check(image.getPixel(use.right-12,use.top+64)==0)
            image.recycle()
            cursor.pane("cover")
            check(dial.update(null,cursor,false,tools) && !dial.visible)
            check(ViewCompat.getStateDescription(tools[1])=="Aim and Use")
        } finally { check(prefs.edit().clear().commit()) }
    }
}
