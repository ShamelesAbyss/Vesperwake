// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.roundToInt

/** Matches TerrainSpritePainter's shared rounded pixel lattice without per-frame objects. */
object EidolithChunkScreenCrop {
    /**
     * Writes [left,top,cols,rows] in caller-owned [out] only on success.
     * Coordinates describe on-screen priority, not permission to draw any texture.
     */
    fun write(left:Int,top:Int,cols:Int,rows:Int,originX:Float,originY:Float,unit:Float,
              width:Int,height:Int,out:IntArray):Boolean {
        require(out.size==4)
        if(cols !in 1..128 || rows !in 1..128 || width<=0 || height<=0 ||
            left.toLong()+cols-1>Int.MAX_VALUE || top.toLong()+rows-1>Int.MAX_VALUE ||
            !originX.isFinite() || !originY.isFinite() || !unit.isFinite() || unit<1f ||
            !(originX+cols*unit).isFinite() || !(originY+rows*unit).isFinite()) return false
        val x0=(edgeAtLeast(cols,originX,unit,1)-1).coerceAtLeast(0)
        val x1=edgeAtLeast(cols,originX,unit,width).coerceAtMost(cols)
        val y0=(edgeAtLeast(rows,originY,unit,1)-1).coerceAtLeast(0)
        val y1=edgeAtLeast(rows,originY,unit,height).coerceAtMost(rows)
        if(x0>=x1 || y0>=y1) return false
        out[0]=left+x0; out[1]=top+y0; out[2]=x1-x0; out[3]=y1-y0
        return true
    }

    // Returns count+1 when even the exclusive far edge is before target.
    private fun edgeAtLeast(count:Int,origin:Float,unit:Float,target:Int):Int {
        var lo=0
        var hi=count+1
        while(lo<hi) {
            val mid=(lo+hi) ushr 1
            if((origin+mid*unit).roundToInt()<target) lo=mid+1 else hi=mid
        }
        return lo
    }
}
