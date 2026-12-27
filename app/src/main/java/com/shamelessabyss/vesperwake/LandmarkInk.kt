// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import kotlin.math.abs
import kotlin.math.roundToInt

/** A page of small illuminated initials. Only used in a paused menu.
 * The source is the actual skyline brush, with the working socket guide
 * suppressed. A new sheet has no memory of a previous session or visit. */
internal class LandmarkInk {
    companion object {
        const val W=56
        const val H=48
        private const val FOOT=42
    }
    private val batch=LumenQuadBatch(96)

    fun badge(resources:Resources,mark:HorizonMark,height:Int):BitmapDrawable {
        val bitmap=Bitmap.createBitmap(impress(mark),W,H,Bitmap.Config.ARGB_8888)
        return BitmapDrawable(resources,bitmap).apply {
            isFilterBitmap=false
            setBounds(0,0,height*W/H,height)
        }
    }

    // Clues are charcoal silhouettes. A visit inks in the windows, roof and
    // warm sky. Only a discovered structure can show a working restoration.
    fun impress(mark:HorizonMark):IntArray {
        val known=mark.known
        val lit=known && mark.restored
        // The field brush mirrors the wreck toward its coast. Journal
        // illuminations have a fixed orientation, even before discovery.
        // Project from a local origin so coordinates never enter the ink.
        val view=mark.copy(x=0,y=0,socket=0,home=known && mark.home,restored=lit)
        batch.clear()
        LandmarkPaint.draw(batch,listOf(view),W*.5f,64f,view.x+.5,view.y+5.5,4f,0L,.91f,false,
            if(known)2048 else 800)
        val pixels=IntArray(W*H)
        val horizon=when {
            !known -> 0xa88da7
            lit -> 0x97e9c4
            mark.slot in 5..6 -> 0x98d6de
            else -> 0xffbc85
        }
        for(y in 2 until H-2) for(x in 2 until W-2) {
            val rim=minOf(x,W-1-x)+minOf(y,H-1-y)
            if(rim<8)continue
            val ridge=31+abs(x-11)%13/2+abs(x-30)%9/3
            val dx=x-(if(mark.variant and 1==0)12 else 43)
            val dy=y-14
            val color=when {
                y>=FOOT -> if(lit)0x305354 else 0x32273f
                y>=ridge -> if(known)0x755274 else 0x585476
                dx*dx+dy*dy<=36 -> if(lit)0xbffff1 else 0xffdfaf
                y<20 && (x*23+y*51)%109==0 -> 0xffedb5
                else -> shade(0x28274f,horizon,y*6)
            }
            pixels[y*W+x]=color or -0x1000000
        }
        val f=batch.floats
        for(n in 0 until batch.count) {
            val base=n*16
            val left=f[base].roundToInt().coerceAtLeast(2)
            val top=f[base+1].roundToInt()
            val right=f[base+2].roundToInt().coerceAtMost(W-2)
            val bottom=f[base+3].roundToInt()
            val start=rgb(f,base+8)
            val end=rgb(f,base+12)
            val opacity=(f[base+11]*256).roundToInt()
            val flag=start==0xff7151 || start==0x81ffe4
            for(y in maxOf(2,top) until minOf(bottom,H-2)) {
                val ink=if(!known && !flag)0x261f41 else shade(start,end,256*(y-top)/(bottom-top))
                for(x in left until right) {
                    val i=y*W+x
                    val color=if(opacity>=256)ink else shade(pixels[i],ink,opacity)
                    pixels[i]=color or -0x1000000
                }
            }
        }
        val rim=when {lit->0x81ffe4;known->0xffcb7e;else->0xcaa7b1} or -0x1000000
        for(y in 0 until H) for(x in 0 until W) {
            val a=minOf(x,W-1-x)
            val b=minOf(y,H-1-y)
            if(a+b<6)continue
            val i=y*W+x
            if(a==0 || b==0 || a+b==6)pixels[i]=rim
            else if(a==1 || b==1 || a+b==7)pixels[i]=0xff291b39.toInt()
        }
        return pixels
    }

    private fun rgb(v:FloatArray,i:Int)=((v[i]*255).roundToInt() shl 16) or
        ((v[i+1]*255).roundToInt() shl 8) or (v[i+2]*255).roundToInt()

    private fun shade(a:Int,b:Int,t:Int):Int {
        val rb=((a and 0xff00ff)*(256-t)+(b and 0xff00ff)*t) ushr 8
        val g=((a and 0xff00)*(256-t)+(b and 0xff00)*t) ushr 8
        return (rb and 0xff00ff) or (g and 0xff00)
    }
}
