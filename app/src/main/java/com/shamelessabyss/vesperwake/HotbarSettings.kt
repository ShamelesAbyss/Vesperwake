// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The number of visible slots limits the scroll window, never the inventory. */
internal data class HotbarSettings(
    val slots:Int,val scale:Int,val opacity:Int,val hideEmpty:Boolean,val autoHide:Boolean
) {
    companion object {
        fun of(slots:Int=8,scale:Int=100,opacity:Int=100,hideEmpty:Boolean=false,autoHide:Boolean=false)=
            HotbarSettings(slots.coerceIn(1,8),scale.coerceIn(70,100),opacity.coerceIn(35,100),
                hideEmpty,autoHide)

        fun weapon(action:Int)=when(action) {
            1,2,13,14,15,16,23,26,27,28,100 -> action
            else -> 0
        }

        // Segments only. Rust remains the sole owner of attack timing.
        fun recovery(action:Int,remaining:Int,span:Int)=if(weapon(action)!=0 && remaining>0 && span>0)
            kotlin.math.ceil(remaining.coerceAtMost(span)*12.0/span).toInt() else 0
    }
    fun side(height:Int,minimum:Int)=minOf(height,maxOf(minimum,height*scale/100))
    fun span(width:Int,side:Int,count:Int)=minOf(width,side*minOf(count,slots))

    // Only group when there is enough space to save a slot after accounting
    // for the unfold button. The pick and selected material stay reachable.
    fun folded(counts:IntArray,selection:Int):Int {
        if(!hideEmpty)return 0
        var mask=0
        for(i in 0..3)if(i!=selection && counts[i]==0)mask=mask or (1 shl i)
        return if(Integer.bitCount(mask)>1)mask else 0
    }
}
