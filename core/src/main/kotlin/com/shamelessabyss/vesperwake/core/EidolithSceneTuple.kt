// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Common transport only; consumers still validate their exact actor/aim primitive codecs. */
object EidolithSceneTuple {
    data class Key(
        val surfaceGeneration:Long,val worldGeneration:Long,val viewportRevision:Long,
        val frameRevision:Long,val artEpoch:Long,val width:Int,val height:Int,
    )
    enum class Part { TERRAIN,ACTORS,AIM }
    class Fragment private constructor(val key:Key,val part:Part,private val bytes:ByteArray) {
        internal val size get()=bytes.size
        internal fun appendTo(target:ByteBuffer) { target.put(bytes) }
        internal fun validTerrainFor(key:Key):Boolean=terrainMatches(key,bytes)
        companion object {
            fun freeze(key:Key,part:Part,bytes:ByteArray):Fragment? {
                val limit=when(part) { Part.TERRAIN->TERRAIN_MAX;Part.ACTORS->ACTOR_MAX;Part.AIM->AIM_MAX }
                if(!good(key)||bytes.size>limit)return null
                val frozen=bytes.copyOf()
                val b=ByteBuffer.wrap(frozen).order(ByteOrder.LITTLE_ENDIAN)
                val valid=when(part) {
                    Part.TERRAIN -> terrainMatches(key,frozen)
                    Part.ACTORS -> frozen.size==ACTOR_MAX&&actorValid(b)
                    Part.AIM -> frozen.size==AIM_MAX&&aimValid(b)
                }
                return if(valid)Fragment(key,part,frozen)else null
            }
        }
    }
    private const val MAGIC=0x31535745 // EWS1 little endian.
    private const val VER=1
    private const val HEADER=68
    private const val TERRAIN_MAX=4364
    private const val ACTOR_MAX=28
    private const val AIM_MAX=12
    data class Actor(val x:Int,val y:Int,val w:Int,val h:Int,val hp:Int,val maxHp:Int,val visible:Boolean)
    data class Aim(val x:Int,val y:Int,val visible:Boolean)
    fun captureActor(key:Key,actor:Actor):Fragment?=Fragment.freeze(key,Part.ACTORS,
        ByteBuffer.allocate(ACTOR_MAX).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(actor.x);putInt(actor.y);putInt(actor.w);putInt(actor.h)
            putInt(actor.hp);putInt(actor.maxHp);putInt(if(actor.visible)1 else 0)
        }.array())
    fun captureAim(key:Key,aim:Aim):Fragment?=Fragment.freeze(key,Part.AIM,
        ByteBuffer.allocate(AIM_MAX).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(aim.x);putInt(aim.y);putInt(if(aim.visible)1 else 0)
        }.array())
    private fun actorValid(b:ByteBuffer):Boolean {
        val x=b.int;val y=b.int;val w=b.int;val h=b.int;val hp=b.int;val maxHp=b.int;val visible=b.int
        return x in -32768..32768&&y in -32768..32768&&w in 1..32768&&h in 1..32768&&
            x+w<=32768&&y+h<=32768&&maxHp in 1..1_000_000&&hp in 0..maxHp&&visible in 0..1
    }
    private fun aimValid(b:ByteBuffer):Boolean {
        val x=b.int;val y=b.int;val visible=b.int
        return x in -32768..32768&&y in -32768..32768&&visible in 0..1
    }
    private fun good(key:Key)=key.surfaceGeneration>0&&key.worldGeneration>0&&key.viewportRevision>0&&
        key.frameRevision>=0&&key.artEpoch>0&&key.width in 1..192&&key.height in 1..128
    private fun terrainMatches(key:Key,v:ByteArray):Boolean {
        if(v.size !in 12..TERRAIN_MAX)return false
        val b=ByteBuffer.wrap(v).order(ByteOrder.LITTLE_ENDIAN)
        val w=b.int;val h=b.int;val n=b.int
        return w==key.width&&h==key.height&&n in 0..16&&v.size==4*(3+68*n)
    }
    // Missing fragments are rejected; no target is an explicit Aim with visible=false.
    fun join(terrain:Fragment?,actors:Fragment?,aim:Fragment?):ByteArray? {
        val k=terrain?.key ?: return null
        if(actors==null||aim==null||actors.key!=k||aim.key!=k||!good(k)||
            terrain.part!=Part.TERRAIN||actors.part!=Part.ACTORS||aim.part!=Part.AIM||
            !terrain.validTerrainFor(k))return null
        return ByteBuffer.allocate(HEADER+terrain.size+actors.size+aim.size)
            .order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(MAGIC);putInt(VER);putLong(k.surfaceGeneration);putLong(k.worldGeneration)
                putLong(k.viewportRevision);putLong(k.frameRevision);putLong(k.artEpoch)
                putInt(k.width);putInt(k.height);putInt(terrain.size)
                putInt(actors.size);putInt(aim.size)
                terrain.appendTo(this);actors.appendTo(this);aim.appendTo(this)
            }.array()
    }
    // Worker opens only the exact admitted generation/extent/frame; individual native consumers
    // can independently validate every primitive before drawing. Never infer pixels from this.
    fun matches(packet:ByteArray,expected:Key):Boolean {
        if(packet.size !in HEADER..HEADER+TERRAIN_MAX+ACTOR_MAX+AIM_MAX||!good(expected))return false
        val b=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        if(b.int!=MAGIC||b.int!=VER)return false
        val actual=Key(b.long,b.long,b.long,b.long,b.long,b.int,b.int)
        val terrain=b.int;val actors=b.int;val aim=b.int
        if(actual!=expected||terrain !in 12..TERRAIN_MAX||actors!=ACTOR_MAX||aim!=AIM_MAX||
            HEADER+terrain+actors+aim!=packet.size)return false
        val w=b.int;val h=b.int;val n=b.int
        if(w!=expected.width||h!=expected.height||n !in 0..16||terrain!=4*(3+68*n))return false
        b.position(HEADER+terrain)
        return actorValid(b)&&aimValid(b)
    }
}
