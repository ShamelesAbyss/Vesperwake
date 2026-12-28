// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

/** Two different positions of the peach thorax below its white crown.
 * The only crop is the search area. Keep both whole compositor images.
 * This uses no phase prediction and never asks the guest to stop time. */
internal class LacewingPixels(
    private val test: Instrumentation, private val field: View,
    private val drawn: AtomicReference<DrawnPrisma>, private val folder: File,
    private val stamp: Long
) {
    private val area=Rect()
    private var scale=0.0

    fun visit(captured:(String)->Unit):String {
        test.runOnMainSync {
            val input=field.tag as DoubleArray
            val p=checkNotNull(drawn.get())
            val pos=IntArray(2)
            field.getLocationOnScreen(pos)
            scale=input[0]
            val x=pos[0]+field.width/2+(-20.0-p.x-input[1])*scale
            val y=pos[1]+field.height/2+(42.5-p.y-input[2])*scale
            area.set((x-.94*scale).roundToInt(),(y-.30*scale).roundToInt(),
                (x+.94*scale).roundToInt(),(y+.33*scale).roundToInt())
        }
        val deadline=SystemClock.uptimeMillis()+15000
        var first=-1
        var start=0L
        while(SystemClock.uptimeMillis()<deadline) {
            val p=checkNotNull(drawn.get())
            check(p.grounded && p.nativeSeed==142L && p.lumen==0 && abs(p.x+18.4)<.04)
            if(p.tick<=start) { SystemClock.sleep(16);continue }
            val frame=checkNotNull(test.uiAutomation.takeScreenshot())
            val pixels=if(frame.config==Bitmap.Config.HARDWARE)
                checkNotNull(frame.copy(Bitmap.Config.ARGB_8888,false)) else frame
            try {
                check(area.left>=0 && area.top>=0 && area.right<=pixels.width && area.bottom<=pixels.height)
                val x=thorax(pixels)
                if(x<0 || (first>=0 && abs(x-first)<.50*scale))continue
                val name=if(first<0)"lacewing" else "lacewing-next"
                val file=File(folder,"$stamp-nightfall-$name.png")
                check(file.createNewFile())
                file.outputStream().use { check(frame.compress(Bitmap.CompressFormat.PNG,100,it)) }
                captured(file.name)
                if(first>=0)return "LACEWING_VISIBLE rect=$area scale=$scale x=$first,$x ticks=$start,"+p.tick
                first=x
                start=p.tick
            } finally {
                if(pixels!==frame)pixels.recycle()
                frame.recycle()
            }
        }
        error("No moving lacewing between the two crowns in $area, first=$first")
    }

    private fun thorax(pixels:Bitmap):Int {
        val radius=maxOf(1,(scale*.07).roundToInt())
        val above=maxOf(1,(scale*.10).roundToInt())
        val reach=(scale*.27).roundToInt()
        var sum=0
        var count=0
        var left=area.right
        var right=area.left
        for(y in area.top+above until area.bottom)for(x in area.left until area.right) {
            val c=pixels.getPixel(x,y)
            val r=c ushr 16 and 255
            val g=c ushr 8 and 255
            val b=c and 255
            // Background paint passes through the 48% deep-air wash,
            // amber bounce, clay backing and cave shadow on this ledge.
            // Reject the brighter gold on the train and the copper bark.
            if(r !in 123..158 || g !in 80..104 || b !in 63..81 ||
                r-g !in 37..56 || g-b !in 11..29)continue
            var crown=false
            for(v in maxOf(area.top,y-reach)..y-above) {
                for(u in maxOf(area.left,x-radius)..minOf(area.right-1,x+radius)) {
                    val h=pixels.getPixel(u,v)
                    val red=h ushr 16 and 255
                    val green=h ushr 8 and 255
                    val blue=h and 255
                    if(red in 125..161 && green in 114..140 && blue in 110..134 &&
                        abs(red-r)<=17 && green-g>=22 && blue-b>=33)
                        crown=true
                }
            }
            if(crown) { count++;sum+=x;left=minOf(left,x);right=maxOf(right,x) }
        }
        // The thorax is .083 tiles wide. Scattered flecks do not form a body.
        return if(count>=8 && right-left in 1..(scale*.12).roundToInt())sum/count else -1
    }
}
