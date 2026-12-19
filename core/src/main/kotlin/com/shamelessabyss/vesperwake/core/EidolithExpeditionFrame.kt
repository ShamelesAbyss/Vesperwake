// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** An owned, exact-key EWS1 + EXP1 pair. The producer's arrays are never retained. */
class EidolithExpeditionFrame private constructor(
    val key:EidolithSceneTuple.Key, private val scene:ByteArray, private val visual:ByteArray,
) {
    fun sceneBytes()=scene.copyOf()
    fun visualBytes()=visual.copyOf()

    /** Only revision bytes 32..39 are ignored; any art/pose/depth/terrain change still submits. */
    fun sameRenderedInput(other:EidolithExpeditionFrame):Boolean =
        key.copy(frameRevision=other.key.frameRevision)==other.key &&
        sameWithoutFrameRevision(scene,other.scene) && sameWithoutFrameRevision(visual,other.visual)

    private fun sameWithoutFrameRevision(a:ByteArray,b:ByteArray):Boolean=
        a.size==b.size && a.indices.all { it in 32..39 || a[it]==b[it] }

    companion object {
        fun freeze(key:EidolithSceneTuple.Key,scene:ByteArray,visual:ByteArray):EidolithExpeditionFrame? {
            if(scene.size !in 68..4472 || visual.size!=ExpeditionVisual.WIRE_BYTES)return null
            val frozenScene=scene.copyOf()
            val frozenVisual=visual.copyOf()
            if(!EidolithSceneTuple.matches(frozenScene,key) ||
                (0 until ExpeditionVisual.TUPLE_BYTES).any { frozenScene[it]!=frozenVisual[it] })return null
            val b=ByteBuffer.wrap(frozenVisual).order(ByteOrder.LITTLE_ENDIAN)
            b.position(ExpeditionVisual.TUPLE_BYTES)
            val version=b.int
            if(version!=ExpeditionVisual.MAGIC && version!=ExpeditionVisual.LIVING)return null
            val pitch=b.int;val ox=b.int;val oy=b.int
            if(pitch !in 8..24 || ox !in (-pitch+1)..0 || oy !in (-pitch+1)..0)return null
            if(b.int !in -1000100..1000100 || b.int !in -1000100..1000100 ||
                b.int !in 0 until PrismaAtlas.SURVEYOR_COUNT || b.int !in 0..7 ||
                b.int !in 0..4 || b.int !in 0..100)return null
            repeat(4) { if(b.int !in 0..8192)return null }
            if(version==ExpeditionVisual.LIVING) {
                if(!ExpeditionVisual.validLivingBody(b)) return null
            } else repeat(25*17) {
                val cell=b.int
                if((cell and 0xffe000ff.toInt())!=0 || (cell ushr 17)>8)return null
            }
            return EidolithExpeditionFrame(key,frozenScene,frozenVisual)
        }
    }
}
