// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Computed once when a player moves a control or the window changes. */
data class DuelPlates(val life:NightBox?, val boss:NightBox?, val cue:NightBox?)

fun NightLayout.duelPlates():DuelPlates = huntBands

internal fun NightLayout.fitDuelPlates():DuelPlates {
    val gap=maxOf(1,unit/14)
    val hero=boxes[0]
    val occupied=boxes.filter { it.w>0 && it.h>0 }.toMutableList()
    val start=hero.x+hero.w
    val top=hero.y+hero.h/6
    val end=occupied.filter { it.x>=start && it.y<top+hero.h*2/3 && it.y+it.h>top }
        .minOfOrNull { it.x } ?: width
    val space=(end-start-gap).coerceAtLeast(0)
    val lifeWidth=if(space<unit*3)space else minOf(space*38/100,unit*365/100)
    val life=NightBox(start,top,lifeWidth,hero.h*2/3)
        .takeIf { it.w>=unit*6/10 && occupied.none(it::overlaps) }
    if(life!=null)occupied.add(life)
    // An open view must not tempt the boss plate into a narrower row.
    sightline?.let { occupied.add(it) }

    // Try the original Aurelia position first. A moved belt or portrait
    // can divide the band, so also try both sides and the next clear row.
    fun place(y:Int,h:Int,ideal:Int,minimum:Int):NightBox? {
        val rows=listOf(y,gap,unit+gap*2,unit*2+gap*3)+occupied.map { it.y+it.h+gap }
        var fallback:NightBox?=null
        for(row in rows.distinct()) {
            if(row<0 || row+h>height*42/100)continue
            val cross=occupied.filter { it.y<row+h && it.y+it.h>row }.sortedBy { it.x }
            var left=gap
            var best:NightBox?=null
            for(i in 0..cross.size){
                val right=if(i==cross.size)width-gap else cross[i].x-gap
                val size=minOf(ideal,right-left)
                if(size>=minimum){
                    val candidate=NightBox(((width-size)/2).coerceIn(left,right-size),row,size,h)
                    if(size>(best?.w ?: 0))best=candidate
                }
                if(i<cross.size)left=maxOf(left,cross[i].x+cross[i].w+gap)
            }
            if(best!=null){
                if(best.w>=minOf(ideal,3*unit))return best
                if(best.w>(fallback?.w ?: 0))fallback=best
            }
        }
        return fallback
    }
    // Large touch controls must not force the labels to scale up with
    // them. First try the full size, then fit a denser pair of plaques.
    val preferredY=if(upper)unit*2+gap*3 else unit+gap*3
    var best=DuelPlates(life,null,null)
    for(size in listOf(unit,unit*5/6,unit*7/10).distinct()) {
        val boss=place(gap,size,size*78/10,size*16/10)
        if(boss!=null)occupied.add(boss)
        val cue=place(preferredY,size*2/3,size*7,size*24/10)
        if(boss!=null && cue!=null)return DuelPlates(life,boss,cue)
        if(boss!=null)occupied.removeAt(occupied.lastIndex)
        if(best.boss==null)best=DuelPlates(life,boss,cue)
    }
    return best
}
