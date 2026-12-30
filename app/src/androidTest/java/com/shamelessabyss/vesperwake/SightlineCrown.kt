// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import kotlin.math.roundToInt

/** Guest-only. The stained glass in eidolith_velvetdeep.hpp is centred on
 * texel 62,18. Project it from the eastern host, independently of the HUD.
 * On this bank it sits behind the selected tool until the belt moves. */
internal class SightlineCrown(private val test:Instrumentation,private val field:View,
    private val start:DrawnPrisma) {
    private var ordinary:List<Rect>?=null

    fun inspect(image:Bitmap,edge:Boolean):String {
        val boxes=mutableListOf<Rect>()
        val eye=Rect()
        val slots=if(edge)4 else 8
        test.runOnMainSync {
            val parent=field.parent as ViewGroup
            val deck=(0 until parent.childCount).map(parent::getChildAt).filterIsInstance<NightDeck>().single()
            check(deck.width==988 && deck.height==869 && deck.childCount==17)
            val pos=IntArray(2)
            for(i in 0 until deck.childCount) {
                val v=deck.getChildAt(i)
                check(v.isShown && v.width>=65 && v.height>=65)
                v.getLocationOnScreen(pos)
                boxes.add(Rect(pos[0],pos[1],pos[0]+v.width,pos[1]+v.height))
            }
            val belt=deck.getChildAt(1) as Hotbar
            val window=belt.getChildAt(0) as HorizontalScrollView
            val row=window.getChildAt(0) as ViewGroup
            check(window.isShown && window.width==slots*65 && belt.width==window.width)
            check(row.width==8*65 && (0..7).all { row.getChildAt(it).isShown })
            val pick=row.getChildAt(4)
            check(pick.isSelected && pick.left>=window.scrollX && pick.right<=window.scrollX+window.width)
            val input=field.tag as DoubleArray
            field.getLocationOnScreen(pos)
            val u=input[0]
            val x=pos[0]+field.width*.5+(-18.0-62.5/24-start.x-input[1])*u
            val y=pos[1]+field.height*.5+(34+18.5/24-start.y-input[2])*u
            val r=u*.21
            eye.set((x-r).roundToInt(),(y-r).roundToInt(),(x+r).roundToInt(),(y+r).roundToInt())
        }
        check(image.width==988 && image.height==1024 && !eye.isEmpty)
        if(ordinary==null)ordinary=boxes
        val original=checkNotNull(ordinary)
        check(original[1].contains(eye) && boxes.indices.all { it==1 || boxes[it]==original[it] })
        if(edge)check(boxes[1].right==982 && boxes.none { Rect.intersects(it,eye) })
        else check(original==boxes)
        var mint=0
        var frost=0
        for(y in eye.top until eye.bottom)for(x in eye.left until eye.right) {
            val c=image.getPixel(x,y)
            val r=c ushr 16 and 255
            val g=c ushr 8 and 255
            val b=c and 255
            if(g>=208 && b>=190 && g>=r+40 && b>=r+34 && r in 100..166)mint++
            if(g>=210 && b>=196 && g>=r-14 && r in 185..240)frost++
        }
        check(if(edge)mint>=8 && frost>=5 else mint<8) {
            "Unexpected crown through $slots slots at $eye mint=$mint frost=$frost"
        }
        // Check the far gills too. With Rain in the location caption the
        // eye could be clear while the entire east lip was still behind it.
        if(edge) {
            val x=eye.centerX()
            val y=eye.centerY()
            // Device and zoom fixed above. Project from the same glass.
            var gills=0
            for(j in y+20 until y+41)for(i in x+38 until x+76) {
                val c=image.getPixel(i,j)
                val red=c ushr 16 and 255
                val green=c ushr 8 and 255
                if(green>175 && (c and 255)>=176 && green>=red+40)gills++
            }
            check(gills>=100) { "Right rim obscured at $eye. Saw $gills gill pixels" }
        }
        return "SIGHTLINE_VISIBLE slots=$slots belt=${boxes[1]} eye=$eye mint=$mint frost=$frost"
    }
}
