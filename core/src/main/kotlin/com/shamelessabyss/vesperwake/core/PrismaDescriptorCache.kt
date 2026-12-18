// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Single painter owner. Cache only sprite IDs, never world arrays or light snapshots.
 * Resolve ore exposure first: a light two cells away can change a border bevel.
 * The resolved interior and four edge strips then fully determine the atlas masks.
 */
class PrismaDescriptorCache {
    private companion object {
        const val N=PrismaAtlas.CHUNK_TILES
        const val STRIDE=128/N+1 // maximum number of chunks touched on either axis
    }
    private class Entry {
        var x=Int.MIN_VALUE
        var y=Int.MIN_VALUE
        val signature=ByteArray(N*N+4*N)
        val ids=IntArray(N*N)
        var terrain=false
    }
    private val slots=arrayOfNulls<Entry>(STRIDE*STRIDE)
    private val material=ByteArray(128*128)
    var rebuilt=0
        private set

    private fun slot(x:Int,y:Int)=Math.floorMod(y,STRIDE)*STRIDE+Math.floorMod(x,STRIDE)

    fun prepare(cells:IntArray,cols:Int,rows:Int,left:Int,top:Int,visibility:PrismaVisibilityMask?) {
        require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
        require(visibility==null || visibility.size==cells.size)
        require(left.toLong()+cols-1<=Int.MAX_VALUE && top.toLong()+rows-1<=Int.MAX_VALUE)
        rebuilt=0
        for(i in cells.indices) {
            val tile=cells[i]
            require(tile in 0..5)
            material[i]=if(tile==Tile.LUMEN.ordinal)
                PrismaAtlas.renderMaterial(cells,cols,rows,i%cols,i/cols,visibility).toByte()
            else tile.toByte()
        }
        val lastX=Math.floorDiv(left+(cols-1),N)
        val lastY=Math.floorDiv(top+(rows-1),N)
        for(y in Math.floorDiv(top,N)..lastY) for(x in Math.floorDiv(left,N)..lastX) {
            val index=slot(x,y)
            val entry=slots[index] ?: Entry().also { slots[index]=it }
            var changed=entry.x!=x || entry.y!=y
            val x0=x*N-left
            val y0=y*N-top
            var k=0
            for(dy in -1..N) {
                val row=y0+dy
                val border=if(dy==-1 || dy==N) 0 else 1
                for(dx in -border until N+border) {
                    val col=x0+dx
                    // Outside the viewport is unknown, never exposed AIR.
                    val value:Byte=if(row in 0 until rows && col in 0 until cols)
                        material[row*cols+col] else -1
                    if(entry.signature[k]!=value) {
                        entry.signature[k]=value
                        changed=true
                    }
                    k++
                }
            }
            if(changed) {
                PrismaAtlas.chunkDescriptor(cells,cols,rows,left,top,x,y,entry.ids,visibility)
                entry.x=x
                entry.y=y
                entry.terrain=entry.ids.any { it>=0 }
                rebuilt++
            }
        }
    }

    private fun entry(x:Int,y:Int):Entry {
        val e=checkNotNull(slots[slot(x,y)])
        check(e.x==x && e.y==y)
        return e
    }

    /** Only query chunks inside the most recently prepared raster. */
    fun hasTerrain(x:Int,y:Int)=entry(x,y).terrain
    fun copyInto(x:Int,y:Int,out:IntArray) {
        require(out.size==N*N)
        entry(x,y).ids.copyInto(out)
    }
    fun clear() { slots.fill(null) }
}
