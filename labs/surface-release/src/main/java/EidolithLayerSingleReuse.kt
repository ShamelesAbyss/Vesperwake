// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** A deliberately single-use mutation grant, before registering a fresh layer ticket. */
internal class EidolithLayerSingleReuse {
    private enum class State { Fresh, Writing, Sealed, Consumed }
    private var state=State.Fresh
    private var original:EidolithLayerBufferLedger.Ticket?=null

    fun begin(first:EidolithLayerBufferLedger.Ticket, exactConsumerReleaseProved:Boolean):Boolean {
        if(state!=State.Fresh || !exactConsumerReleaseProved) return false
        original=first
        state=State.Writing
        return true
    }
    /** Caller invokes only after the independently valid signaled producer fence. */
    fun seal(first:EidolithLayerBufferLedger.Ticket):Boolean {
        if(state!=State.Writing || original!==first) return false
        state=State.Sealed
        return true
    }
    fun consume(first:EidolithLayerBufferLedger.Ticket):Boolean {
        if(state!=State.Sealed || original!==first) return false
        state=State.Consumed
        return true
    }
}
