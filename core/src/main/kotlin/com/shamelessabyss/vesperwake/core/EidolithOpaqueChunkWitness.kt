// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.ceil
import kotlin.math.floor

/** Render evidence only: reject a visible chunk whose clipped pixels could all be AIR. */
object EidolithOpaqueChunkWitness {
    /** Assumes a qualified bank whose non-AIR interiors are opaque. Does not attest display presentation. */
    fun visibleOpaqueInterior(ids:IntArray,left:Int,top:Int,right:Int,bottom:Int,
                              clipLeft:Int,clipTop:Int,clipRight:Int,clipBottom:Int):Boolean {
        val side=PrismaAtlas.CHUNK_TILES
        if(ids.size!=side*side || left>=right || top>=bottom || clipLeft>=clipRight || clipTop>=clipBottom) return false
        val pitchX=(right.toDouble()-left)/side
        val pitchY=(bottom.toDouble()-top)/side
        if(pitchX<2.0 || pitchY<2.0) return false
        // Pixel centers at n+.5, at least .75 pixels inside source tile.
        // Deliberately skip ambiguous sampling/filter edges.
        for(i in ids.indices) {
            if(ids[i] !in 0 until PrismaAtlas.TERRAIN_COUNT) continue
            val x=left+(i%side)*pitchX
            val y=top+(i/side)*pitchY
            if(maxOf(clipLeft.toDouble(),ceil(x+.25))<=minOf(clipRight.toDouble()-1,floor(x+pitchX-1.25)) &&
               maxOf(clipTop.toDouble(),ceil(y+.25))<=minOf(clipBottom.toDouble()-1,floor(y+pitchY-1.25))) return true
        }
        return false
    }
}
