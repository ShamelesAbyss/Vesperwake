// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Bounded owner-thread cache for the exact 8x8 descriptors emitted by PrismaAtlas.
 * Inputs are compared byte-for-byte over a two-cell halo (effective tile + light),
 * not by a probabilistic hash. A changed input can affect its own material and the
 * four-neighbour bevels; hidden-ore light checks add one more dependency cell, so
 * only output cells within radius two are recomputed.
 */
internal class PrismaChunkDescriptorCache(private val capacity:Int=32) {
    private companion object {
        const val HALO=2
        const val SIDE=PrismaAtlas.CHUNK_TILES+2*HALO
        const val SIGNATURE_BYTES=SIDE*SIDE*2
        const val DESCRIPTOR_CELLS=PrismaAtlas.CHUNK_TILES*PrismaAtlas.CHUNK_TILES
    }

    private class Entry {
        var valid=false
        var chunkX=0
        var chunkY=0
        var used=0L
        var snapshotToken:Any?=null
        var left=0;var top=0;var cols=0;var rows=0
        val signature=ByteArray(SIGNATURE_BYTES)
        val descriptor=IntArray(DESCRIPTOR_CELLS)
    }

    private val entries:Array<Entry>
    private val signature=ByteArray(SIGNATURE_BYTES)
    private val dirty=BooleanArray(DESCRIPTOR_CELLS)
    private var clock=0L

    // Internal counters support deterministic correctness and benchmark assertions.
    internal var unchangedHits=0L; private set
    internal var identityHits=0L; private set
    internal var partialHits=0L; private set
    internal var fullBuilds=0L; private set
    internal var recomputedCells=0L; private set

    init {
        require(capacity>0)
        entries=Array(capacity) { Entry() }
    }

    fun write(cells:IntArray,cols:Int,rows:Int,left:Int,top:Int,chunkX:Int,chunkY:Int,
              out:IntArray,visibility:PrismaVisibilityMask?,snapshotToken:Any?=null) {
        var match:Entry?=null
        var victim:Entry?=null
        var oldest=Long.MAX_VALUE
        for(entry in entries) {
            if(entry.valid && entry.chunkX==chunkX && entry.chunkY==chunkY) {
                match=entry
                break
            }
            if(!entry.valid) {
                victim=entry
                oldest=Long.MIN_VALUE
            } else if(victim==null && entry.used<oldest) {
                victim=entry
                oldest=entry.used
            }
        }

        val stamp=nextStamp()
        val cached=match
        if(cached!=null) {
            if(snapshotToken!=null && cached.snapshotToken===snapshotToken && cached.left==left &&
                cached.top==top && cached.cols==cols && cached.rows==rows) {
                cached.descriptor.copyInto(out)
                cached.used=stamp
                unchangedHits++
                identityHits++
                return
            }
            fillSignature(cells,cols,rows,left,top,chunkX,chunkY,visibility)
            if(equalSignature(cached.signature)) {
                cached.descriptor.copyInto(out)
                cached.used=stamp
                unchangedHits++
                cached.snapshotToken=snapshotToken
                cached.left=left;cached.top=top;cached.cols=cols;cached.rows=rows
                return
            }

            // The exact halo differs. Retain clean output cells and rebuild only those
            // whose material or bevel can depend on a changed input cell.
            cached.descriptor.copyInto(out)
            dirty.fill(false)
            var signatureAt=0
            for(sy in 0 until SIDE) for(sx in 0 until SIDE) {
                if(signature[signatureAt]!=cached.signature[signatureAt] ||
                    signature[signatureAt+1]!=cached.signature[signatureAt+1]) {
                    markAffected(sx-HALO,sy-HALO)
                }
                signatureAt+=2
            }
            var updated=0
            for(y in 0 until PrismaAtlas.CHUNK_TILES) for(x in 0 until PrismaAtlas.CHUNK_TILES) {
                val index=y*PrismaAtlas.CHUNK_TILES+x
                if(dirty[index]) {
                    out[index]=PrismaAtlas.chunkCellDescriptorUnchecked(
                        cells,cols,rows,left,top,chunkX,chunkY,x,y,visibility)
                    updated++
                }
            }
            // Every point in the two-cell signature halo is within radius two of at
            // least one output slot. Keep a safe full-build fallback if that ever changes.
            if(updated==0) {
                PrismaAtlas.chunkDescriptor(cells,cols,rows,left,top,chunkX,chunkY,out,visibility)
                fullBuilds++
            } else {
                partialHits++
                recomputedCells+=updated
            }
            signature.copyInto(cached.signature)
            out.copyInto(cached.descriptor)
            cached.used=stamp
            cached.snapshotToken=snapshotToken
            cached.left=left;cached.top=top;cached.cols=cols;cached.rows=rows
            return
        }

        val target=checkNotNull(victim)
        fillSignature(cells,cols,rows,left,top,chunkX,chunkY,visibility)
        PrismaAtlas.chunkDescriptor(cells,cols,rows,left,top,chunkX,chunkY,out,visibility)
        signature.copyInto(target.signature)
        out.copyInto(target.descriptor)
        target.chunkX=chunkX
        target.chunkY=chunkY
        target.used=stamp
        target.valid=true
        target.snapshotToken=snapshotToken
        target.left=left;target.top=top;target.cols=cols;target.rows=rows
        fullBuilds++
    }

    private fun markAffected(changedX:Int,changedY:Int) {
        val minX=maxOf(0,changedX-HALO)
        val maxX=minOf(PrismaAtlas.CHUNK_TILES-1,changedX+HALO)
        val minY=maxOf(0,changedY-HALO)
        val maxY=minOf(PrismaAtlas.CHUNK_TILES-1,changedY+HALO)
        for(y in minY..maxY) for(x in minX..maxX)
            dirty[y*PrismaAtlas.CHUNK_TILES+x]=true
    }

    private fun fillSignature(cells:IntArray,cols:Int,rows:Int,left:Int,top:Int,
                              chunkX:Int,chunkY:Int,visibility:PrismaVisibilityMask?) {
        var at=0
        val baseX=chunkX.toLong()*PrismaAtlas.CHUNK_TILES
        val baseY=chunkY.toLong()*PrismaAtlas.CHUNK_TILES
        for(y in -HALO until PrismaAtlas.CHUNK_TILES+HALO) {
            val row=baseY+y-top.toLong()
            for(x in -HALO until PrismaAtlas.CHUNK_TILES+HALO) {
                val col=baseX+x-left.toLong()
                if(col in 0 until cols.toLong() && row in 0 until rows.toLong()) {
                    val index=row.toInt()*cols+col.toInt()
                    signature[at++]=cells[index].toByte()
                    signature[at++]=when {
                        visibility==null -> 2
                        visibility.isLit(index) -> 1
                        else -> 0
                    }.toByte()
                } else {
                    signature[at++]=(-1).toByte()
                    signature[at++]=(-1).toByte()
                }
            }
        }
    }

    private fun equalSignature(other:ByteArray):Boolean {
        for(i in signature.indices) if(signature[i]!=other[i]) return false
        return true
    }

    private fun nextStamp():Long {
        if(clock==Long.MAX_VALUE) {
            for(entry in entries) entry.used=0
            clock=0
        }
        clock++
        return clock
    }
}
