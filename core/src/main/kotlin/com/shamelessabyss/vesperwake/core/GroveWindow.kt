// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * WorldLane-only reader of aligned RRT1 strips. All decisions on species,
 * suitability, damage, felling and regrowth remain in Rust. Arrays already
 * published to a frame are never overwritten.
 */
class GroveWindow {
    // Six recent elevations cover a typical jump and its descent. Each
    // window is at most 64 RRT1 pages, so retained payload is <=42 KiB.
    private class Strip(val foot:Int,val start:Int,val words:IntArray) {
        val end=start+words.size/7
    }
    private val recent=arrayOfNulls<Strip>(6)
    private var session=0L
    private val stamp=IntArray(6)
    private var previousCenter=0

    private fun remember(strip:Strip,index:Int,center:Int):IntArray {
        // Promote only a complete immutable result. A miss evicts the oldest.
        for(i in (if(index<0)recent.lastIndex else index) downTo 1)recent[i]=recent[i-1]
        recent[0]=strip
        previousCenter=center
        return strip.words
    }

    fun read(sid:Long,left:Int,cols:Int,key:IntArray,page:(Int,IntArray,Int)->Boolean):IntArray? {
        require(cols in 1..128 && key.size>=6)
        val base=key[0]
        val foot=key[1]
        val center=left+cols/2
        val right=left+cols
        // The base only locates the first of 64 addressable pages. A
        // session, stem pose or terrain revision invalidates *every* height.
        val same=session==sid && (2..5).all { stamp[it]==key[it] }
        val index=if(same)recent.indexOfFirst { it?.foot==foot } else -1
        val prior=recent.getOrNull(index)
        if(prior!=null && prior.start<=left-16 && prior.end>=right+16)
            return remember(prior,index,center)
        val move=if(session==sid)center.compareTo(previousCenter) else 0
        // Keep the 16-tile falling trunk margin. Only trim speculative
        // lookahead at the edge of the native query range, never the tree.
        val lo=maxOf(base-128,Math.floorDiv(left-24-(if(move<0)12 else 0),4)*4)
        val hi=minOf(base+128,Math.floorDiv(right+27+(if(move>0)12 else 0),4)*4)
        if(lo>left-16 || hi<right+16)return null
        val next=IntArray((hi-lo)*7)
        val a=maxOf(lo,prior?.start ?: hi)
        val b=minOf(hi,prior?.end ?: lo)
        if(prior!=null && a<b)prior.words.copyInto(next,(a-lo)*7,(a-prior.start)*7,(b-prior.start)*7)
        for(x in lo until hi step 4) {
            if(x>=a && x<b)continue
            if(!page(160+(x-base)/4,next,(x-lo)*7))return null
        }
        if(!same) {
            recent.fill(null)
            key.copyInto(stamp,0,0,6)
            session=sid
        }
        return remember(Strip(foot,lo,next),index,center)
    }
}
