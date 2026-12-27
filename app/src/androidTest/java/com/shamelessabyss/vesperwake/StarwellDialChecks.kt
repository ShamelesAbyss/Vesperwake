// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas

internal object StarwellDialChecks {
    fun verify() {
        fun frame(focus:Int,hand:Int=1 shl 27,boss:Int=0,life:Int=65):WaterRoad {
            val p=IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=life }
            val roots=RootsPanel(0,p,IntArray(0),IntArray(0),worn=hand,focusWord=focus)
            val wild=IntArray(28).apply { this[0]=0x574c4431; this[14]=boss }
            return WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },2L,wild,roots)
        }
        val dial=StarwellDial()
        val staff=6 shl 8
        val pilot=staff or (1 shl 13)
        for(width in intArrayOf(38,54,103,180)) {
            val side=width+16
            val bitmap=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            fun pixels(alpha:Float=1f):IntArray {
                bitmap.eraseColor(0)
                dial.draw(canvas,side*.5f,side*.5f,width.toFloat(),alpha)
                val result=IntArray(side*side)
                bitmap.getPixels(result,0,side,0,0,side,side)
                for(i in result.indices)if(result[i]!=0) {
                    check(i%side in 8 until side-8 && i/side in 8 until side-8)
                }
                return result
            }
            check(!dial.update(null,true))
            val empty=pixels()
            check(empty.all { it==0 })
            val samples=mutableListOf<IntArray>()
            for(base in intArrayOf(staff,pilot))for(q in intArrayOf(0,30,59,60,90,120)) {
                val road=frame(base or q)
                check(dial.update(road,true) && !dial.update(road,true))
                check(dial.caption==(if(base==pilot)3 else 0)+q/60)
                check(dial.label.contains("Starwell")==dial.star)
                val current=pixels()
                check(!current.contentEquals(empty) && pixels(0f).contentEquals(empty))
                if(q>0) {
                    check(samples.none { it.contentEquals(current) })
                    samples.add(current)
                }
            }
            check(dial.update(frame(pilot),false))
            for(bad in listOf(frame(pilot,boss=1),frame(staff,hand=1),frame(pilot,life=0),
                    frame(pilot or 121),frame(pilot or 4096),frame(-1),frame(0))) {
                check(!dial.update(bad,true) && dial.caption== -1)
            }
            check(pixels().contentEquals(empty))
            bitmap.recycle()
        }
    }
}
