// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Exact live-snapshot terrain packet for the opt-in canonical WSI diagnostic only. */
class EidolithCanonicalWsiPacket {
    companion object {
        const val MAX_WIDTH=192
        const val MAX_HEIGHT=128
        const val MAX_CHUNKS=16
        const val HEADER=3
        const val WORDS_PER_CHUNK=68
        private const val N=PrismaAtlas.CHUNK_TILES
    }

    private val terrain=PrismaTerrainBuffer()
    private val descriptor=IntArray(N*N)
    private val words=IntArray(HEADER+WORDS_PER_CHUNK*MAX_CHUNKS)
    private val descriptorCache=PrismaChunkDescriptorCache()

    // One render/planning owner. Returned bytes are immutable by caller contract.
    // Integer pitch only: the diagnostic shader's equal subdivisions do not
    // reproduce Canvas's per-tile rounded edge lattice under fractional zoom.
    fun build(left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,ore:ByteArray,
              visible:PrismaVisibilityMask,width:Int,height:Int,originX:Int,originY:Int,pitch:Int,
              snapshotToken:Any?=null):ByteArray? {
        if(width !in 1..MAX_WIDTH||height !in 1..MAX_HEIGHT||pitch !in 1..4096||
            cols !in 1..128||rows !in 1..128||cells.size!=cols*rows||ore.size!=cells.size||visible.size!=cells.size||
            left.toLong()+cols-1>Int.MAX_VALUE||top.toLong()+rows-1>Int.MAX_VALUE) return null
        val masked=terrain.prepare(cells,ore)
        val x0=Math.floorDiv(left,N);val x1=Math.floorDiv((left.toLong()+cols-1).toInt(),N)
        val y0=Math.floorDiv(top,N);val y1=Math.floorDiv((top.toLong()+rows-1).toInt(),N)
        var count=0
        words[0]=width; words[1]=height
        for(y in y0..y1) for(x in x0..x1) {
            val l=originX.toLong()+(x.toLong()*N-left)*pitch
            val t=originY.toLong()+(y.toLong()*N-top)*pitch
            val r=l+N*pitch;val b=t+N*pitch
            if(l>=width||r<=0||t>=height||b<=0) continue
            if(l< -32768L||t< -32768L||r>32768L||b>32768L) return null
            descriptorCache.write(masked,cols,rows,left,top,x,y,descriptor,visible,snapshotToken)
            if(descriptor.all { it<0 }) continue
            if(count>=MAX_CHUNKS) return null
            val at=HEADER+count*WORDS_PER_CHUNK
            words[at]=l.toInt();words[at+1]=t.toInt();words[at+2]=r.toInt();words[at+3]=b.toInt()
            descriptor.copyInto(words,at+4)
            count++
        }
        words[2]=count
        return ByteBuffer.allocate((HEADER+count*WORDS_PER_CHUNK)*4).order(ByteOrder.LITTLE_ENDIAN).apply {
            for(i in 0 until HEADER+count*WORDS_PER_CHUNK) putInt(words[i])
        }.array()
    }
}
