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
        // The Continental save mirror accepts 4096 rows on either side
        // of the datum. Sky shelves and the deep furnace exceed 1024.
        const val VERTICAL=4096
        val CAIRN_INK=0xffbad5ff.toInt()
        fun inBounds(x:Int,y:Int)=x in -1_000_096..1_000_096 && y in -VERTICAL until VERTICAL
        fun inBounds(point:NightStores.Location)=inBounds(point.x,point.y)
        fun location(point:NightStores.Location):NightHeading? {
            if(!inBounds(point)) return null
            val code=when(point.label) {
                "Home" -> 'H'
                "Spawn" -> 'S'
                "Repair home" -> 'R'
                "Pack" -> 'P'
                "Nest" -> 'N'
                NightStores.ClaimedCairn.LABEL -> 'D'
                else -> return null
            }
            return NightHeading(point.label,code,point.x,point.y,
                when(code){'P'->0xffff8f92.toInt(); 'N'->0xff94ebce.toInt(); 'D'->CAIRN_INK;else->0xffffd373.toInt()})
        }
    }

    private fun sector(dx:Int,dy:Int,spoken:Boolean):String {
        val ax=abs(dx)
        val ay=abs(dy)
        // Half a compass sector is 22.5 degrees. Map rows increase down.
        val north=when {
            ay<=ax*.41421356 -> ""
            dy<0 -> if(spoken) "north" else "N"
            else -> if(spoken) "south" else "S"
        }
        val east=when {
            ax<=ay*.41421356 -> ""
            dx<0 -> if(spoken) "west" else "W"
            else -> if(spoken) "east" else "E"
        }
        return north+east
    }
    private fun range(dx:Int,dy:Int)=hypot(dx.toDouble(),dy.toDouble()).roundToInt()

    fun compass(fromX:Int,fromY:Int):String {
        val dx=x-fromX
        val dy=y-fromY
        if(dx==0 && dy==0) return "$code HERE"
        return "$code ${sector(dx,dy,false)} ${range(dx,dy)}"
    }

    /** A spoken equivalent for short map codes such as “R SE 17”. */
    fun spoken(fromX:Int,fromY:Int):String {
        val dx=x-fromX
        val dy=y-fromY
        if(dx==0 && dy==0) return "$title, here. At $x, $y."
        val distance=range(dx,dy)
        val unit=if(distance==1) "tile" else "tiles"
        val offsets=if(dx!=0 && dy!=0) {
            val horizontal=if(dx>0) "east" else "west"
            val vertical=if(dy>0) "down" else "up"
            " ${abs(dx)} $horizontal, ${abs(dy)} $vertical."
        } else ""
        return "$title, $distance $unit ${sector(dx,dy,true)}.$offsets At $x, $y."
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
        'G' -> 0b111_100_101_101_111
        'V' -> 0b101_101_101_101_010
        'X' -> 0b101_101_010_101_101
        'T' -> 0b111_010_010_010_010
        'N' -> 0b101_111_111_101_101
        'A' -> 0b010_101_111_101_101
        'B' -> 0b110_101_110_101_110
        'C' -> 0b011_100_100_100_011
        'D' -> 0b110_101_101_101_110
        'H' -> 0b101_101_111_101_101
        'S' -> 0b111_100_111_001_111
        'R' -> 0b110_101_110_101_101
        'P' -> 0b110_101_110_100_100
        '1' -> 0b010_110_010_010_111
        '2' -> 0b110_001_010_100_111
        '3' -> 0b110_001_010_001_110
        '4' -> 0b101_101_111_001_001
        '5' -> 0b111_100_110_001_110
        '6' -> 0b011_100_111_101_111
        '7' -> 0b111_001_010_010_010
        '8' -> 0b111_101_111_101_111
        '9' -> 0b111_101_111_001_110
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
