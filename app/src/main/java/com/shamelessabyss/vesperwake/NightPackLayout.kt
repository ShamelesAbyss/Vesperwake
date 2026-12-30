// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Text is measured by Android, including the user's font scale. Work in whole
 * pixels here so even a partially visible button always moves to More. */
internal object NightPackLayout {
    data class Header(val direct:List<Int>,val more:Boolean)

    /** The list shares a 1.32 : 1 split with the portrait. Leave the
     * fractional edge and row margins free when measuring filter buttons. */
    fun listWidth(available:Int,split:Boolean)=if(split) (available*.56f).toInt() else available

    /** Leave room to scroll the complete print into view between the header
     * and footer. Its view follows the ink, without wide empty side panels. */
    fun journalPrint(width:Int,height:Int,cap:Int,artWidth:Int,artHeight:Int):Pair<Int,Int> {
        val h=minOf(cap,height*3/4,width*artHeight/artWidth).coerceAtLeast(1)
        return (h*artWidth/artHeight).coerceIn(1,width.coerceAtLeast(1)) to h
    }

    fun header(available:Int,widths:List<Int>,active:Int,more:Int,close:Int,
               needMore:Boolean):Header {
        if(!needMore && widths.sum()+close<=available) return Header(widths.indices.toList(),false)
        var room=available-close-more
        val visible=mutableListOf<Int>()
        if(active in widths.indices && widths[active]<=room) {
            visible.add(active)
            room-=widths[active]
            for(i in widths.indices) {
                if(i==active) continue
                if(widths[i]>room) break
                visible.add(i)
                room-=widths[i]
            }
        }
        return Header(visible.sorted(),true)
    }

    /** Group detail actions in reading order. A lone oversized label wraps
     * within the row, and Cancel/Make remain distinct buttons. */
    fun rows(available:Int,widths:List<Int>):List<IntRange> {
        if(widths.isEmpty()) return emptyList()
        val result=mutableListOf<IntRange>()
        var first=0
        var used=0
        for((i,width) in widths.withIndex()) {
            if(i>first && used+width>available) {
                result.add(first until i)
                first=i
                used=0
            }
            used+=width
        }
        result.add(first..widths.lastIndex)
        return result
    }
}
