// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Detached Tiny 38 Market fields. Both the handheld rod and fallback
 * line must place the same fish below the upper cell, even at low tide. */
fun main() {
    val px=-132.5
    val tick=63L
    for(side in listOf(-1,1))for(stage in 0..2)for(fitted in listOf(false,true)) {
        val ready=stage==2
        val quote=IntArray(28).apply {
            this[0]=RootsPanel.QUERY
            this[1]=797
            this[2]=1
            if(stage>0)this[3]=170
            this[7]=100
            this[27]=256 or 512 or 2048 or ((side+2) shl 12) or (1 shl 29)
            if(stage>0)this[27]=this[27] or 1024
            if(ready)this[27]=this[27] or (1 shl 30)
        }
        val panel=if(fitted)RootsPanel(0,IntArray(28),IntArray(0),IntArray(0),tide=quote)
            else RootsPanel(3,quote,IntArray(0),IntArray(0))
        val rod=if(!fitted)null else if(stage==0)TrailPose.TIDE_4 else TrailPose.TIDE_8
        val line=if(fitted)53 else 21
        val water=ShortArray(10)
        val top=2+side
        val lower=top+5
        water[lower]=0x41ff
        water[lower+side]=0x61ff
        fun paint(ids:ShortArray?=water,cx:Double=px,cy:Double=0.0,space:Int=128,defer:Boolean=false):LumenQuadBatch {
            val b=LumenQuadBatch(space+64,64)
            panel.drawCast(b,128f,96f,cx,cy,32f,px,.277,tick,ids,-135,0,5,rod,128f,105f,defer)
            check(b.attempted==b.count && b.dropped==0 && b.count<=space)
            return b
        }
        val fish=LumenQuadBatch(47)
        Glassfin.draw(fish,128f+side*32f,128f,32f,tick,side,ready)
        val room=line+fish.count
        for(level in 4..15) {
            water[top]=(0x4100 or (239+level)).toShort()
            val b=paint(space=room)
            check(b.count==room)
            for(i in 0 until fish.count*16)check(b.floats[line*16+i]==fish.floats[i])
            check(paint(space=room-1).count==line)
        }
        check(paint(defer=true).count==0)
        check(paint(ids=null).count==line && paint(ids=water.copyOf(5)).count==line)
        check(paint(cy=-1.0,cx=px-side*1.5).count==room)
        check(paint(cy=-1.01).count==line && paint(cx=px-side*1.51).count==line)
        // A paid lamp must not introduce an extra fish on the upper surface.
        quote[27]=quote[27] or (1 shl 25)
        check(paint().count==room)
        for(i in listOf(lower,lower+side))for(bad in listOf(0,0x41fd,0x62ff)) {
            val clipped=water.copyOf()
            clipped[i]=bad.toShort()
            check(paint(clipped).count==line)
        }
        // The ordinary lit line still owns its original seven-quad fish.
        quote[27]=quote[27] and ((1 shl 29) or (1 shl 30)).inv()
        check(paint().count==line+7)
    }
    println("Glassfin projection passed for both banks, three offer stages, two rods and 12 float depths")
}
