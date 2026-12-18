// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

internal data class DiagnosticSiblingGeometry(
    val rootW:Int,val rootH:Int,val x:Int,val y:Int,val w:Int,val h:Int,
    val clipL:Int,val clipT:Int,val clipR:Int,val clipB:Int,
) {
    companion object {
        const val TOTAL_BUFFERS=4 // bag: immutable background + 2 terrain + immutable late overlay
        const val MAX_LOGICAL_RGBA_BYTES=10L*1024*1024
    }
    val logicalBytes:Long get()=w.toLong()*h*4*TOTAL_BUFFERS
    fun valid():Boolean=rootW in 1..4096 && rootH in 1..4096 &&
        w in 1..1024 && h in 1..1024 && x>=0 && y>=0 && x<=rootW-w && y<=rootH-h &&
        clipL>=0 && clipT>=0 && clipR<=w && clipB<=h && clipL<clipR && clipT<clipB &&
        logicalBytes<=MAX_LOGICAL_RGBA_BYTES
}
internal data class DiagnosticSiblingPose(
    val geometry:DiagnosticSiblingGeometry,val rootGeneration:Long,
    val world:Long,val terrainEpoch:Long,val viewport:Long,val projection:Long,
    val frameGeneration:Long,val drawNonce:Long,val art:Long,val overlay:Long,
) {
    fun valid():Boolean=geometry.valid() && terrainEpoch>=0 &&
        listOf(rootGeneration,world,viewport,projection,frameGeneration,drawNonce,art,overlay).all { it>0 }
}
internal class DiagnosticSiblingUse {
    private val used=BooleanArray(2)
    private var active:Int?=null
    private var noMoreShows=false
    private var concealed=false
    fun propose(slot:Int, immutableValidated:Boolean, previousObserved:Boolean=false):Boolean {
        if(noMoreShows || concealed || !immutableValidated ||
            (active!=null && !previousObserved) || slot !in used.indices || used[slot]) return false
        // reserve even if the later system transaction outcome is ambiguous
        used[slot]=true
        active=slot
        return true
    }
    fun controlsAllowed():Boolean=!noMoreShows && !concealed && active!=null
    fun mayConceal(preparedUnderlay:Boolean):Boolean {
        if(concealed || active==null || !preparedUnderlay) return false
        concealed=true
        noMoreShows=true
        return true
    }
    fun poison() { noMoreShows=true }
}
