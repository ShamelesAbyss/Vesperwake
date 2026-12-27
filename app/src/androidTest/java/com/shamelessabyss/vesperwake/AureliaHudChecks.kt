// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.adjusted
import com.shamelessabyss.vesperwake.core.nightLayout

/** A real Canvas crop of the upper HUD. No Activity, timers or game mutation. */
internal object AureliaHudChecks {
    fun verify() {
        StarwellDialChecks.verify()
        val layers=HorizonWindow()
        val page=intArrayOf(0x485a4e31,392,264,119539712,0,0,0,0,0,0,15,6,0,0,0,0,
            0,0,-48,6,25,6,256,264,264,136,256,512)
        val markers=layers.sample(1,788,25,1,264){page.copyInto(it);true}
        page[27]=512 or 1024
        val wards=layers.sample(1,789,25,2,264){page.copyInto(it);true}
        check(markers.none { it.guarded } && wards.any { it.guarded })
        fun frame(on:Boolean,hp:Int=78,phase:Int=0,open:Boolean=true):WaterRoad {
            val panel=IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=hp }
            val roots=RootsPanel(if(open)1 else 0,panel,IntArray(0),IntArray(0))
            val wild=IntArray(28).apply {
                this[0]=0x574c4431
                if(phase>0) {
                    this[4]=180; this[11]=1; this[12]=152; this[14]=phase
                    this[15]=11; this[16]=5; this[19]=2
                }
            }
            val trail=IntArray(28).apply { this[27]=0x54524c31 }
            return WaterRoad(trail,1L,wild,roots,landmarks=if(on)wards else markers)
        }
        val hud=AureliaHud()
        val off=frame(false)
        val on=frame(true)
        check(hud.update(off,3))
        check(!hud.update(frame(false),3))
        check(hud.update(frame(false,79),3)) // Same heart count, different number.
        check(hud.update(off,3))
        fun inspect(deck:NightLayout) {
            val a=deck.boxes[0]
            val width=minOf(deck.width-a.x,a.w+4*deck.unit)
            val bitmap=Bitmap.createBitmap(width,a.h,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            canvas.translate(-a.x.toFloat(),-a.y.toFloat())
            fun crop():IntArray {
                bitmap.eraseColor(0)
                hud.draw(canvas,deck)
                return IntArray(width*a.h).also {bitmap.getPixels(it,0,width,0,0,width,a.h)}
            }
            val unguarded=crop()
            check(hud.update(on,3) && !hud.update(on,3))
            val lit=crop()
            check(crop().contentEquals(lit))
            var teal=0
            for(i in lit.indices)if(lit[i]!=unguarded[i]) {
                val x=i%width+a.x
                val y=i/width+a.y
                check(x>=a.x+a.w && x<a.x+a.w+3.65f*deck.unit)
                check(y<a.y+.32f*a.h || y>=a.y+.68f*a.h) { "Glint over life readout" }
                for(b in deck.boxes)check(x<b.x || x>=b.x+b.w || y<b.y || y>=b.y+b.h)
                val pixel=lit[i]
                if((pixel ushr 8 and 255)-(pixel ushr 16 and 255)>60 && pixel and 255>90)teal++
            }
            check(teal>=4)
            check(hud.update(off,3) && crop().contentEquals(unguarded))
            bitmap.recycle()
        }
        inspect(nightLayout(640,320,1f,false,true,135))
        inspect(nightLayout(720,1480,2f,false,false,100))
        inspect(nightLayout(1080,2300,3.3f,true,true,125)) // Text-only plaque.
        val fold=nightLayout(1800,2160,2.75f,false,false,100)
        inspect(fold)
        val moved=fold.adjusted(0,310,620,184,132)
        check(moved!==fold)
        inspect(moved)
        check(hud.update(frame(true,open=false),3))
        check(!hud.update(frame(true,open=false),3))
        check(hud.update(frame(true,open=false),2))
        for(phase in 1..5) {
            check(hud.update(frame(false,phase=phase),3))
            check(!hud.update(frame(true,phase=phase),3))
        }
        check(hud.update(on,3) && !hud.update(on,3))
        check(hud.update(null,3) && !hud.update(null,3))
    }
}
