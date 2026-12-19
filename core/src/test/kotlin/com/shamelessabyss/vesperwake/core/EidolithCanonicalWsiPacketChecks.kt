// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

fun main() {
    val builder=EidolithCanonicalWsiPacket()
    val cells=IntArray(24*8) { Tile.STONE.ordinal }.apply { this[8]=Tile.LUMEN.ordinal;this[9]=Tile.AIR.ordinal }
    val hidden=ByteArray(cells.size)
    val natural=hidden.copyOf().apply { this[8]=OreVisibility.NATURAL }
    val lit=PrismaVisibilityMask(BooleanArray(cells.size).apply { this[9]=true })
    fun pack(ore:ByteArray=hidden,x:Int=-8,shape:Int=48)=checkNotNull(
        builder.build(0,0,24,8,cells,ore,lit,shape,32,x,0,4))
    fun word(a:ByteArray,i:Int)=ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN).getInt(i*4)
    val a=pack(); val b=pack(natural)
    check(word(a,2)==2&&a.size==((3+2*68)*4)&&word(a,3)==-8)
    check(word(a,7+7)!=word(b,7+7)) // first chunk's stone lost seam connection.
    check(word(a,7+68)!=word(b,7+68)) // hidden Stone vs lit natural Lumen.
    check(word(a,7+68+1)==-1&&word(b,7+68+1)==-1)
    check(word(pack(x=-32),2)==2&&word(pack(x=-64),2)==1)
    val air=IntArray(cells.size)
    check(word(checkNotNull(builder.build(0,0,24,8,air,hidden,lit,48,32,0,0,4)),2)==0)
    val dense=IntArray(128*128){Tile.STONE.ordinal}
    check(builder.build(0,0,128,128,dense,ByteArray(dense.size),PrismaVisibilityMask(BooleanArray(dense.size)),
        128,128,0,0,1)==null) // reject partial native output rather than silently truncating.
    println("EIDOLITH_CANONICAL_WSI_PACKET_PASS")
}
