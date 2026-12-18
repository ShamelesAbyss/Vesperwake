// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Just geometry and exact descriptor; invocation is after successful hardware draw, not a GPU present claim. */
internal object EidolithNativeTargetWitness {
    fun matches(x:Int,y:Int,chunkX:Int,chunkY:Int,side:Int,ids:IntArray,
                clipLeft:Int,clipTop:Int,clipRight:Int,clipBottom:Int,
                dstLeft:Int,dstTop:Int,dstRight:Int,dstBottom:Int):Boolean {
        if(side !in 1..16 || ids.size!=side*side || Math.floorDiv(x,side)!=chunkX ||
            Math.floorDiv(y,side)!=chunkY) return false
        val dw=dstRight.toLong()-dstLeft; val dh=dstBottom.toLong()-dstTop
        if(dw<side || dh<side) return false
        val target= Math.floorMod(y,side)*side+Math.floorMod(x,side)
        if(ids[target]!=-1) return false // Native image descriptor must encode the mined tile as AIR.
        fun visible(i:Int):Boolean {
            val dx=i%side; val dy=i/side
            // The actual drawBitmap maps the whole rounded destination affine to the source.
            // Conservative floor/ceil bounds include the full exact cell at fractional scaling.
            val left=dstLeft+dx*dw/side
            val top=dstTop+dy*dh/side
            val right=dstLeft+((dx+1)*dw+side-1)/side
            val bottom=dstTop+((dy+1)*dh+side-1)/side
            return left<right && top<bottom && left>=clipLeft && right<=clipRight &&
                top>=clipTop && bottom<=clipBottom
        }
        if(!visible(target)) return false
        // AIR fills no pixels. Need at least one visible material from this exact same native chunk.
        for(i in ids.indices) if(ids[i]>=0 && visible(i)) return true
        return false
    }
}
