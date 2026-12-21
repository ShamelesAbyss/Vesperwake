// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * WorldLane-only reader of aligned RRT1 strips. All decisions on species,
 * suitability, damage, felling and regrowth remain in Rust. Arrays already
 * published to a frame are never overwritten.
 */
class GroveWindow {
    private var session=0L
    private val stamp=IntArray(6)
    private var start=0
    private var previousCenter=0
    private var data=IntArray(0)

    fun read(sid:Long,left:Int,cols:Int,key:IntArray,page:(Int,IntArray,Int)->Boolean):IntArray? {
        require(cols in 1..128 && key.size>=6)
        val base=key[0]
        val center=left+cols/2
        val right=left+cols
        val end=start+data.size/7
        val same=session==sid && (1..5).all { stamp[it]==key[it] }
        // The longest falling trunk reaches sixteen tiles. Keep a further
        // eight on both sides, plus twelve in the direction of travel.
        val inside=start<=left-16 && end>=right+16
        if(same && inside) {
            previousCenter=center
            return data
        }
        val move=if(session==sid)center.compareTo(previousCenter) else 0
        val lo=if(inside)start else Math.floorDiv(left-24-(if(move<0)12 else 0),4)*4
        val hi=if(inside)end else Math.floorDiv(right+27+(if(move>0)12 else 0),4)*4
        if(lo<base-128 || hi>base+128)return null
        val next=IntArray((hi-lo)*7)
        val a=maxOf(lo,start)
        val b=minOf(hi,end)
        if(same && a<b)data.copyInto(next,(a-lo)*7,(a-start)*7,(b-start)*7)
        for(x in lo until hi step 4) {
            if(same && x>=a && x<b)continue
            if(!page(160+(x-base)/4,next,(x-lo)*7))return null
        }
        key.copyInto(stamp,0,0,6)
        start=lo
        data=next
        session=sid
        previousCenter=center
        return next
    }
}
