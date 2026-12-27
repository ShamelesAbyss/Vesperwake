// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.NightLayout
import kotlin.math.ceil
import kotlin.math.floor

/** Presentation thread only. Buffer the actual Vulkan controls and readouts
 * separately until present succeeds. No frame allocation for moving labels. */
internal class FieldNoticeSpace {
    // Arrival, minimap, status, actions. Header holds viewport and used length.
    private val pending=IntArray(3+4*4)
    private val shown=IntArray(pending.size)
    var revision=0L
        private set

    fun begin(width:Int,height:Int) {
        pending[0]=width
        pending[1]=height
        pending[2]=3
    }

    fun reserve(left:Float,top:Float,right:Float,bottom:Float) {
        if(right<=left || bottom<=top)return
        val i=pending[2]
        if(i+4>pending.size) {
            // Future additions fail closed for the transient seal alone.
            pending[0]=0
            return
        }
        // Include the edge pixels of inclusive hit boxes.
        pending[i]=floor(left).toInt()-1
        pending[i+1]=floor(top).toInt()-1
        pending[i+2]=ceil(right).toInt()+1
        pending[i+3]=ceil(bottom).toInt()+1
        pending[2]=i+4
    }

    fun publish():Boolean {
        val end=pending[2]
        for(i in 0 until end) if(pending[i]!=shown[i]) {
            pending.copyInto(shown,endIndex=end)
            revision++
            return true
        }
        return false
    }

    fun matches(deck:NightLayout)=shown[0]==deck.width && shown[1]==deck.height

    fun blocks(box:NightBox):Boolean {
        for(i in 3 until shown[2] step 4) if(box.x<shown[i+2] && box.x+box.w>shown[i] &&
            box.y<shown[i+3] && box.y+box.h>shown[i+1])return true
        return false
    }

    fun addTo(taken:MutableList<NightBox>) {
        for(i in 3 until shown[2] step 4)
            taken.add(NightBox(shown[i],shown[i+1],shown[i+2]-shown[i],shown[i+3]-shown[i+1]))
    }
}
