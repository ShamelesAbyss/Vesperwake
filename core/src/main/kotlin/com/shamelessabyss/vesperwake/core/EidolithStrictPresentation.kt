// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Strict GPU route ownership only. Renderer and real presentation witnesses are external. */
class EidolithStrictPresentation {
    enum class Backend { VULKAN, GLES_ANGLE }
    enum class State { IDLE, STARTING, QUEUED_UNOBSERVED, OBSERVED, RETIRING, ANGLE_ALLOWED, REBIND, BLOCKED, QUARANTINED }
    enum class Stop { RESIZE_OR_BACKGROUND, BACKEND_UNAVAILABLE, FAILED, CLOSED }
    data class Ticket(val generation:Long,val serial:Long,val backend:Backend)
    var state=State.IDLE; private set
    var backend:Backend?=null; private set
    var generation=0L; private set
    private var nextSerial=0L
    private var awaiting:Ticket?=null
    private var nativeQueued=false
    private var stop:Stop?=null
    private var rebind:Backend?=null

    fun open(generation:Long,backend:Backend):Boolean {
        if(generation<=this.generation||generation<=0||!(state==State.IDLE||state==State.REBIND||state==State.ANGLE_ALLOWED)) return false
        val expected=when(state) {
            State.ANGLE_ALLOWED -> Backend.GLES_ANGLE
            State.REBIND -> rebind
            else -> Backend.VULKAN
        }
        if(backend!=expected)return false
        this.generation=generation;this.backend=backend;state=State.STARTING
        awaiting=null;nativeQueued=false;nextSerial=0;stop=null
        return true
    }
    fun offer():Ticket? {
        val route=backend ?: return null
        if(awaiting!=null||nextSerial==Long.MAX_VALUE||
            !(state==State.STARTING||state==State.OBSERVED)) return null
        return Ticket(generation,++nextSerial,route).also { awaiting=it;nativeQueued=false }
    }
    fun queued(ticket:Ticket):Boolean {
        if(awaiting!=ticket||nativeQueued||state==State.RETIRING) return false
        nativeQueued=true
        if(state==State.STARTING)state=State.QUEUED_UNOBSERVED
        return true
    }
    // Retire a logical ticket without claiming its pixels were newly observed.
    fun discardUnobservedDuplicate(ticket:Ticket):Boolean {
        if(state!=State.OBSERVED||awaiting!=ticket||!nativeQueued)return false
        awaiting=null;nativeQueued=false
        return true
    }
    // Called only after trusted positive evidence and successful backend acknowledgment.
    fun observed(ticket:Ticket):Boolean {
        if(awaiting!=ticket||!nativeQueued||!(state==State.QUEUED_UNOBSERVED||state==State.OBSERVED)) return false
        awaiting=null;nativeQueued=false;state=State.OBSERVED
        return true
    }
    fun retire(generation:Long,reason:Stop):Boolean {
        if(generation!=this.generation||backend==null||
            !(state==State.STARTING||state==State.QUEUED_UNOBSERVED||state==State.OBSERVED)) return false
        stop=reason;awaiting=null;nativeQueued=false;state=State.RETIRING
        return true
    }
    fun finishRetirement(generation:Long,proven:Boolean):Boolean {
        if(generation!=this.generation||state!=State.RETIRING) return false
        if(!proven) { state=State.QUARANTINED;return true }
        state=when(stop) {
            Stop.RESIZE_OR_BACKGROUND -> State.REBIND
            Stop.BACKEND_UNAVAILABLE,Stop.FAILED -> if(backend==Backend.VULKAN)State.ANGLE_ALLOWED else State.BLOCKED
            Stop.CLOSED,null -> State.BLOCKED
        }
        rebind=if(state==State.REBIND)backend else null
        backend=null
        return true
    }
}
