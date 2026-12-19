// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** One fixed logical locus for the bounded, opt-in strict renderer. */
object EidolithQaViewport {
    const val WIDTH=192
    const val HEIGHT=128
    const val TILE_PITCH=8
    // Full visible span plus partial edge tiles and a guard tile on each side.
    const val RASTER_COLS=28
    const val RASTER_ROWS=20
    data class Fit(val width:Int,val height:Int,val pixelsPerTile:Float)
    fun fit(width:Int,height:Int):Fit? {
        val k=minOf(width/3,height/2)
        if(k<=0)return null
        return Fit(3*k,2*k,k/8f)
    }
}
