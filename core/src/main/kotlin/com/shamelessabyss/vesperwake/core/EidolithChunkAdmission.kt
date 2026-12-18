// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Render-owner-thread admission for native terrain chunks. A ticket owns its
 * descriptor; only that immutable ticket crosses threads. Images must be
 * complete, immutable and safe to retain beyond a Canvas display list.
 */
class EidolithChunkAdmission<Image:Any>(
    private val maxResident:Int=12,
    private val maxBytes:Long=2L*1024*1024,
    maxInflight:Int=2,
) {
    internal class Scope(val world:Any,val atlas:Any,val generation:Long)
    class Ticket internal constructor(internal val scope:Scope,val chunk:Long,private val ids:IntArray) {
        fun matches(descriptor:IntArray):Boolean=ids.contentEquals(descriptor)
        fun copyDescriptorInto(target:IntArray) {
            require(target.size==ids.size)
            ids.copyInto(target)
        }
    }

    private class Entry<T:Any>(val ticket:Ticket,val image:T,val bytes:Long)
    init { require(maxResident in 1..64 && maxBytes in 1..16L*1024*1024 && maxInflight in 1..2) }
    private val waiting=arrayOfNulls<Ticket>(maxInflight)
    private val resident=LinkedHashMap<Long,Entry<Image>>(16,.75f,true)
    private var scope:Scope?=null
    private var used=0L

    fun activate(world:Any,atlas:Any,generation:Long) {
        val s=scope
        if(s!=null && s.world===world && s.atlas===atlas && s.generation==generation) return
        invalidate()
        scope=Scope(world,atlas,generation)
    }

    /** Retired slots remain occupied until acknowledged, even through repeated folds. */
    fun invalidate() { scope=null; resident.clear(); used=0 }

    fun lookup(chunk:Long,descriptor:IntArray):Image? {
        val entry=resident[chunk]?:return null
        return entry.image.takeIf { entry.ticket.scope===scope && entry.ticket.matches(descriptor) }
    }

    fun request(chunk:Long,descriptor:IntArray):Ticket? {
        val s=scope?:return null
        require(descriptor.size==PrismaAtlas.CHUNK_TILES*PrismaAtlas.CHUNK_TILES)
        require(descriptor.all { it in -1 until PrismaAtlas.TERRAIN_COUNT })
        if(descriptor.all { it<0 } || lookup(chunk,descriptor)!=null ||
            waiting.any { it!=null && it.scope===s && it.chunk==chunk }) return null
        val lane=waiting.indexOfFirst { it==null }
        if(lane<0) return null
        return Ticket(s,chunk,descriptor.copyOf()).also { waiting[lane]=it }
    }

    /**
     * Acknowledge success/failure/cancellation exactly once. The owner must
     * provide the newest visible descriptor, not the original request.
     * No draw occurs here; Canvas uses lookup with the current descriptor too.
     */
    fun publish(ticket:Ticket,image:Image?,visibleDescriptor:IntArray?,bytes:Long=0):Boolean {
        val lane=waiting.indexOfFirst { it===ticket }
        if(lane<0) return false
        waiting[lane]=null
        if(ticket.scope!==scope || image==null || visibleDescriptor==null ||
            !ticket.matches(visibleDescriptor) || bytes !in 1..maxBytes) return false
        resident.remove(ticket.chunk)?.let { used-=it.bytes }
        while(resident.size>=maxResident || used>maxBytes-bytes) {
            val it=resident.entries.iterator()
            used-=it.next().value.bytes
            it.remove()
        }
        resident[ticket.chunk]=Entry(ticket,image,bytes)
        used+=bytes
        return true
    }
}
