// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Local private layer only; never a HWUI Bitmap or a swapchain. */
internal class EidolithLayerBufferLedger(private val generation:Long,firstId:Long,secondId:Long) {
    internal class Ticket internal constructor(internal val generation:Long,internal val id:Long)
    enum class Result { Released, AwaitingFence, Quarantined, Stale }
    private enum class State { Free, Attached, AwaitingFence, Quarantined }
    private val ids = longArrayOf(firstId,secondId)
    private val states=Array(ids.size) { State.Free }
    private val tickets=arrayOfNulls<Ticket>(ids.size)
    private val released=arrayOfNulls<Ticket>(ids.size)
    private var active=true
    init { require(generation>0 && firstId!=0L && secondId!=0L && firstId!=secondId) }

    @Synchronized fun attach(id:Long):Ticket? {
        val i=ids.indexOf(id)
        if(!active || i<0 || states[i]!=State.Free) return null
        return Ticket(generation,id).also { released[i]=null; tickets[i]=it; states[i]=State.Attached }
    }
    @Synchronized fun callback(ticket:Ticket,fenceValid:Boolean):Result {
        val i=match(ticket)
        if(i<0 || states[i]!=State.Attached) return Result.Stale
        if(!fenceValid) return quarantine(i)
        states[i]=State.AwaitingFence
        return Result.AwaitingFence
    }
    @Synchronized fun fenceObserved(ticket:Ticket,valid:Boolean,signalTimeNs:Long):Result {
        val i=match(ticket)
        if(i<0 || states[i]!=State.AwaitingFence) return Result.Stale
        // Invalid or pending return values, including wait returning true for an
        // invalid SyncFence, cannot qualify this stricter diagnostic.
        if(!valid || signalTimeNs<=0 || signalTimeNs==Long.MAX_VALUE) return quarantine(i)
        states[i]=State.Free
        tickets[i]=null;released[i]=ticket
        return Result.Released
    }
    /** Local exact result remains visible only until this slot is attached again or stopped. */
    @Synchronized fun provedReleased(ticket:Ticket):Boolean {
        val i=ids.indexOf(ticket.id)
        return active && ticket.generation==generation && i>=0 &&
            states[i]==State.Free && ticket===released[i]
    }
    @Synchronized fun uncertain(ticket:Ticket):Result {
        val i=match(ticket)
        return if(i<0) Result.Stale else quarantine(i)
    }
    @Synchronized fun stop() {
        active=false
        for(i in states.indices) if(states[i]!=State.Free) quarantine(i)
    }
    private fun match(t:Ticket):Int {
        val i=ids.indexOf(t.id)
        return if(active && t.generation==generation && i>=0 && t===tickets[i]) i else -1
    }
    private fun quarantine(i:Int):Result {
        states[i]=State.Quarantined;tickets[i]=null
        return Result.Quarantined
    }
}
