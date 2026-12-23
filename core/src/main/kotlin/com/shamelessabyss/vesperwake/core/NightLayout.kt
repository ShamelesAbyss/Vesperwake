// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.ceil
import kotlin.math.roundToInt

data class NightBox(val x:Int,val y:Int,val w:Int,val h:Int)
data class NightLayout(val width:Int,val height:Int,val unit:Int,val bottom:Int,val upper:Boolean,
    val boxes:List<NightBox>,val textLeft:Int,val textRight:Int)

/** The first eight indices retain the original toolbar and accessibility order.
 * Indices 8..11 are hook, saddle, ward and interact. */
fun nightLayout(width:Int,height:Int,density:Float,lower:Boolean,mirror:Boolean,scale:Int):NightLayout {
    val gap=ceil(4*density).toInt()
    val minimum=ceil(48*density).toInt()
    val unit=(minimum*scale.coerceIn(100,135)/100).coerceAtMost(minOf((width-2*gap)/5,(height-2*gap)/6)).coerceAtLeast(minimum)
    val compact=height<unit*5.5f+gap*3
    val upper=(!lower && height>=unit*6+gap*2) || compact
    val bottom=height-gap-unit
    val slots=((width-2*gap)/unit - if(compact)4 else 0).coerceIn(1,8)
    val bw=slots*unit
    val beltY=if(upper) unit+gap*2 else bottom
    val by=if(upper)height-gap else beltY-gap
    val radius=(unit*1.45f).toInt()
    val side=unit
    val cx=if(mirror)gap+side/2+radius else width-gap-side/2-radius
    val cy=by-side/2-(unit*1.25f).toInt()
    fun key(x:Float,y:Float,size:Int=side)=NightBox(
        (cx+(if(mirror)-1 else 1)*unit*x-size*.5f).toInt().coerceIn(0,maxOf(0,width-size)),
        (cy+unit*y-size*.5f).toInt().coerceIn(0,maxOf(0,height-size)),size,size)
    return NightLayout(width,height,unit,bottom,upper,listOf(
        NightBox(gap,gap,unit,unit),NightBox(if(!compact)(width-bw)/2 else if(mirror)width-gap-bw else gap,beltY,bw,unit),
        NightBox(width-gap-3*unit,gap,unit,unit),NightBox(width-gap-2*unit,gap,unit,unit),
        NightBox(width-gap-unit,gap,unit,unit),
        key(.81f,-1.25f),key(0f,0f,unit*14/10),key(-1.45f,0f),
        key(-.81f,-1.25f),key(1.45f,0f),key(-.81f,1.25f),key(.81f,1.25f)
    ),unit+2*gap,width-3*unit-2*gap)
}

fun NightBox.overlaps(b:NightBox)=x<b.x+b.w && b.x<x+w && y<b.y+b.h && b.y<y+h
fun NightLayout.adjusted(index:Int,x:Int,y:Int,size:Int,minimum:Int):NightLayout {
    val before=boxes.getOrNull(index) ?: return this
    val h=size.coerceIn(minimum,minimum*2)
    val w=if(index==1) minOf(h*8,width) else h
    if(w>width || h>height)return this
    val box=NightBox((x-w/2).coerceIn(0,width-w),(y-h/2).coerceIn(0,height-h),w,h)
    if(boxes.indices.any { it!=index && boxes[it].overlaps(box) })return this
    return copy(boxes=boxes.toMutableList().apply {set(index,box)})
}

// Move the action to another socket, leaving both target sizes in place.
fun NightLayout.swapActions(a:Int,b:Int):NightLayout {
    if(a !in 5..11 || b !in 5..11 || a==b)return this
    return copy(boxes=boxes.toMutableList().apply {set(a,boxes[b]);set(b,boxes[a])})
}

fun NightLayout.record():String =
    (listOf(width,height,unit)+boxes.flatMap { listOf(it.x,it.y,it.w,it.h) }).joinToString(",")

// Restore the whole layout atomically. Applying edits one at a time can
// lose a swap if a destination is still occupied by the previous action.
fun NightLayout.restore(record:String?,minimum:Int):NightLayout {
    if(record==null || record.length>1024)return this
    val values=record.split(',').map { it.toIntOrNull()?.takeIf { v->v in 0..1000000 } ?: return this }
    if(values.size!=3+4*boxes.size || values.take(3).any { it==0 })return this
    val next=mutableListOf<NightBox>()
    for(i in boxes.indices){
        val n=3+i*4
        val x=values[n];val y=values[n+1];val w=values[n+2];val h=values[n+3]
        if(h==0 || w<h || (i!=1 && w!=h) || w>8*h ||
            x+w>values[0] || y+h>values[1])return this
        val bh=(h.toDouble()*unit/values[2]).roundToInt().coerceIn(minimum,minimum*2)
        val bw=(w.toDouble()*bh/h).roundToInt().coerceAtMost(width)
        if(bw<bh || bh>height)return this
        fun place(pos:Int,span:Int,old:Int,space:Int)=
            if(old<=span)space/2 else (pos.toDouble()*space/(old-span)).roundToInt()
        val box=NightBox(place(x,w,values[0],width-bw),place(y,h,values[1],height-bh),bw,bh)
        if(next.any { it.overlaps(box) })return this
        next.add(box)
    }
    return copy(boxes=next)
}

/** The arrival text shares a row with the expedition panel only if the
 * entire label and its gutter fit beyond the panel. Otherwise stack it
 * inside the space between the portrait and navigation controls. */
fun stackArrival(width: Int, density: Float, panel: Float, measure: Float): Boolean {
    val rightRoom = width - panel - 22f*density
    return panel > 0f && rightRoom < measure * 10f*density
}
