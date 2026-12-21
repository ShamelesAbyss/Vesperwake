// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*

/** A personal pencil mark. Coordinates refer to the player's observed tile,
 * never to the current screen, camera, raster or native trailmark list. */
internal data class NightWaypoint(val slot:Int,val x:Int,val y:Int) {
    companion object {
        const val COUNT=3
        fun name(slot:Int)="ABC"[slot]
        fun color(slot:Int)=when(slot) {
            0 -> 0xff78f6ee.toInt()
            1 -> 0xffffae6a.toInt()
            else -> 0xfff2a2e9.toInt()
        }
    }
    val name get()=name(slot)
    val color get()=color(slot)
    val heading=NightHeading("Pin $name",name,x,y,color)
    fun compass(fromX:Int,fromY:Int)=heading.compass(fromX,fromY)
    fun directions(fromX:Int,fromY:Int)=heading.directions(fromX,fromY)
}

/** A straight-line bearing only. It says nothing about terrain or safe footing
 * between the player and a previously published destination. */
internal data class NightHeading(val title:String,val code:Char,val x:Int,val y:Int,val color:Int) {
    companion object {
        fun inBounds(point:NightStores.Location)=point.x in -1_000_096..1_000_096 && point.y in -1024..1024
        fun location(point:NightStores.Location):NightHeading? {
            if(!inBounds(point)) return null
            val code=when(point.label) {
                "Home" -> 'H'
                "Spawn" -> 'S'
                "Repair home" -> 'R'
                "Pack" -> 'P'
                else -> return null
            }
            return NightHeading(point.label,code,point.x,point.y,
                if(code=='P') 0xffff8f92.toInt() else 0xffffd373.toInt())
        }
    }

    fun compass(fromX:Int,fromY:Int):String {
        val dx=x-fromX
        val dy=y-fromY
        if(dx==0 && dy==0) return "$code HERE"
        val ax=abs(dx)
        val ay=abs(dy)
        // Half a compass sector is 22.5 degrees. Map rows increase down.
        val north=if(ay<=ax*.41421356) "" else if(dy<0) "N" else "S"
        val east=if(ax<=ay*.41421356) "" else if(dx<0) "W" else "E"
        return "$code $north$east "+hypot(dx.toDouble(),dy.toDouble()).roundToInt()
    }
    fun directions(fromX:Int,fromY:Int):String {
        val dx=x-fromX
        val dy=y-fromY
        if(dx==0 && dy==0) return "$title · here · at $x, $y"
        val east=when { dx==0->"";dx>0->" · east $dx";else->" · west ${-dx}" }
        val down=when { dy==0->"";dy>0->" · down $dy";else->" · up ${-dy}" }
        val unit=if(abs(dx)<=1 && abs(dy)<=1) " tile" else " tiles"
        return title+compass(fromX,fromY).drop(1)+unit+east+down+" · at $x, $y"
    }

    /** Three by five large, outlined map letters. */
    val glyph get()=when(code) {
        'A' -> 0b010_101_111_101_101
        'B' -> 0b110_101_110_101_110
        'C' -> 0b011_100_100_100_011
        'H' -> 0b101_101_111_101_101
        'S' -> 0b111_100_111_001_111
        'R' -> 0b110_101_110_101_101
        'P' -> 0b110_101_110_100_100
        else -> 0
    }
}

/** Only present while the pin tool is open. Each painted pixel remembers the
 * exact cell that won the renderer's visibility and priority tests. A terrain
 * query at the inverse-projected pixel center could select unexplored space
 * on a compressed chart. Legend dots, flags and crosshairs supply no hits. */
internal class NightHits(val width:Int,val height:Int) {
    init { require(width in 32..400 && height in 32..216) }
    internal val cells=LongArray(width*height)
    internal var source:NightChart?=null
    internal var revision=0L
    internal fun prepare(w:Int,h:Int,chart:NightChart,stamp:Long) {
        require(width==w && height==h)
        source=chart
        revision=stamp
        cells.fill(Long.MIN_VALUE)
    }
    fun pixel(px:Float,py:Float,w:Int,h:Int):Int {
        if(w<=0 || h<=0 || !(px>=0f && px<w && py>=0f && py<h)) return -1
        val col=(px*width/w).toInt().coerceAtMost(width-1)
        val row=(py*height/h).toInt().coerceAtMost(height-1)
        return row*width+col
    }
}
