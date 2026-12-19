// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Frozen alongside EWS1. No raw tile, ore, or alternate targeting data crosses this boundary. */
class ExpeditionVisual(
    private val light:LightField, private val surface:StrataSlice?,
    private val pose:Int, private val leftFacing:Boolean, private val upgraded:Boolean,
    private val selection:Tile, private val ready:Boolean, private val progress:Float,
    private val moss:Int, private val earth:Int, private val stone:Int, private val lumen:Int,
) {
    companion object {
        const val TUPLE_BYTES=56
        const val WIRE_BYTES=1812
        const val MAGIC=0x31505845
    }
    internal fun freeze(packet:ByteArray,q:EidolithLiveSceneSource.Request,ox:Int,oy:Int,
                        left:Int,top:Int,cols:Int,rows:Int):ByteArray? {
        val strata=surface ?: return null
        val pitch=q.pitch
        if(pitch !in 8..24 || strata.first!=left || strata.columns!=cols ||
            light.left!=left || light.top!=top || light.width!=cols || light.height!=rows ||
            pose !in 0 until PrismaAtlas.SURVEYOR_COUNT || !progress.isFinite()) return null
        val dx=Math.floorDiv(-ox,pitch)
        val dy=Math.floorDiv(-oy,pitch)
        if(dx<1 || dy<1 || Math.floorDiv(q.width-1-ox,pitch)>=cols-1 ||
            Math.floorDiv(q.height-1-oy,pitch)>=rows-1) return null
        val wx=left+dx
        val wy=top+dy
        val b=ByteBuffer.allocate(WIRE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        b.put(packet,0,TUPLE_BYTES) // exact generation tuple and extent
        b.putInt(MAGIC).putInt(pitch).putInt(ox+dx*pitch).putInt(oy+dy*pitch)
        b.putInt(wx).putInt(wy).putInt(pose)
        b.putInt((if(leftFacing) 1 else 0) or (if(upgraded) 2 else 0) or (if(ready) 4 else 0))
        b.putInt(selection.ordinal).putInt((progress.coerceIn(0f,1f)*100).toInt())
        b.putInt(moss).putInt(earth).putInt(stone).putInt(lumen)
        for(y in 0..16) for(x in 0..24) {
            if(ox+(dx+x)*pitch>=q.width || oy+(dy+y)*pitch>=q.height) {
                b.putInt(0)
                continue
            }
            val depth=(wy+y-strata.elevation(dx+x)).coerceIn(-128,127)
            val steppe=RegionClimate.at(wx+x)==Biome.VITRIAL_STEPPE
            b.putInt(((depth and 255) shl 8) or (if(steppe) 65536 else 0) or
                (light.at(wx+x,wy+y).coerceIn(0,8) shl 17))
        }
        return b.array()
    }
}
