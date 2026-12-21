// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.ceil

data class NightBox(val x:Int,val y:Int,val w:Int,val h:Int)
data class NightLayout(val width:Int,val height:Int,val unit:Int,val bottom:Int,val upper:Boolean,
    val boxes:List<NightBox>,val textLeft:Int,val textRight:Int)

/** One portrait, belt, three navigation buttons and three action buttons. The
 * control floor is 48 dp. Narrow belts scroll by full cells within their lane. */
fun nightLayout(width:Int,height:Int,density:Float,lower:Boolean,mirror:Boolean,scale:Int):NightLayout {
    val gap=ceil(4*density).toInt()
    val minimum=ceil(48*density).toInt()
    val unit=(minimum*scale.coerceIn(100,135)/100).coerceAtMost((width-2*gap)/5).coerceAtLeast(minimum)
    val upper= !lower && width>=13*unit+4*gap && height>=7*unit
    val bottom=height-gap-unit
    val beltRoom=if(upper) width-5*unit-4*gap else width-3*unit-2*gap
    val bw=(beltRoom/unit).coerceIn(1,8)*unit
    val lead=if(mirror)2 else 1
    val bx=if(upper) (width-bw-unit)/2 else gap+lead*unit+(beltRoom-bw)/2
    val lift=if(upper)unit/4 else 0
    val button=if(upper)unit+unit/5 else unit
    return NightLayout(width,height,unit,bottom-lift,upper,listOf(
        NightBox(gap,gap,unit,unit),NightBox(bx,if(upper)gap else bottom,bw,unit),
        NightBox(width-gap-unit*3,gap,unit,unit), NightBox(width-gap-unit*2,gap,unit,unit),
        NightBox(width-gap-unit,gap,unit,unit),
        NightBox(if(mirror)width-gap-unit else gap,bottom,unit,unit),
        NightBox(if(mirror)gap+unit else width-gap-unit-button,bottom-(button-unit),button,button),
        NightBox(if(mirror)gap else width-gap-unit,bottom-lift,unit,unit)
    ),unit+2*gap,if(upper)bx-gap else width-3*unit-2*gap)
}

/** The arrival text shares a row with the expedition panel only if the
 * entire label and its gutter fit beyond the panel. Otherwise stack it
 * inside the space between the portrait and navigation controls. */
fun stackArrival(width: Int, density: Float, panel: Float, measure: Float): Boolean {
    val rightRoom = width - panel - 22f*density
    return panel > 0f && rightRoom < measure * 10f*density
}
