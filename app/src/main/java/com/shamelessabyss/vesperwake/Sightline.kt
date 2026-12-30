// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.duelPlates
import com.shamelessabyss.vesperwake.core.overlaps

/** Project the ordinary mapping once at layout time. Never react to camera,
 * encounters or inventory changes. Keep the entire touch deck if neither
 * edge has space for two full cells and the original combat readouts. */
internal fun NightLayout.dockBelt(mirror:Boolean,minimum:Int):NightLayout {
    val belt=boxes[1]
    val gap=(minimum+11)/12
    if(!upper || minimum<=0 || belt.h<minimum || belt.y<unit+gap ||
        belt.y+belt.h>2*(unit+gap) || belt.y+belt.h>height*2/5)return this
    val cells=minOf(4,belt.w/belt.h,maxOf(2,(width*3/10-gap)/belt.h))
    if(cells<2 || 2*belt.h+gap>width*2/5)return this
    val prior=duelPlates()
    fun preserves(old:NightBox?,next:NightBox?)=
        old==null || next!=null && next.w>=old.w && next.h>=old.h
    for(count in cells downTo 2)for(left in listOf(mirror,!mirror)) {
        val span=belt.h*count
        val dock=belt.copy(x=if(left)gap else width-gap-span,w=span)
        if(boxes.indices.any { it!=1 && boxes[it].overlaps(dock) })continue
        val next=copy(boxes=boxes.toMutableList().apply { this[1]=dock },sightline=belt)
        val plates=next.duelPlates()
        if(preserves(prior.life,plates.life) && preserves(prior.boss,plates.boss) &&
            preserves(prior.cue,plates.cue))return next
    }
    return this
}
