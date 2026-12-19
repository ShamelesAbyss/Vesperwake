// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core
import java.nio.ByteBuffer
import java.nio.ByteOrder

fun main() {
    val k=EidolithSceneTuple.Key(4,2,7,11,1,96,64)
    val terrain=ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(96).putInt(64).putInt(0).array()
    val tf=EidolithSceneTuple.Fragment.freeze(k,EidolithSceneTuple.Part.TERRAIN,terrain)
    val af=EidolithSceneTuple.captureActor(k,EidolithSceneTuple.Actor(3,4,12,24,4,8,true))
    val aim=EidolithSceneTuple.captureAim(k,EidolithSceneTuple.Aim(0,0,false))
    terrain[0]=0
    val bytes=checkNotNull(EidolithSceneTuple.join(tf,af,aim))
    check(bytes.size==120&&bytes[80]==3.toByte()&&EidolithSceneTuple.matches(bytes,k))
    check(!EidolithSceneTuple.matches(bytes,k.copy(surfaceGeneration=5)))
    check(!EidolithSceneTuple.matches(bytes,k.copy(viewportRevision=8)))
    check(!EidolithSceneTuple.matches(bytes,k.copy(artEpoch=2)))
    check(!EidolithSceneTuple.matches(bytes.copyOf(119),k))
    check(EidolithSceneTuple.join(tf,af,null)==null)
    val stale=EidolithSceneTuple.captureAim(k.copy(frameRevision=10),EidolithSceneTuple.Aim(3,5,true))
    check(EidolithSceneTuple.join(tf,af,stale)==null)
    check(EidolithSceneTuple.join(tf,aim,af)==null)
    check(EidolithSceneTuple.captureActor(k,EidolithSceneTuple.Actor(3,4,12,24,9,8,true))==null)
    val malformed=bytes.copyOf().apply { this[116]=2 }
    check(!EidolithSceneTuple.matches(malformed,k))
    println("EIDOLITH_SCENE_TUPLE_PASS")
}
