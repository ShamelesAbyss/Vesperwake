// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Sandbox
import java.util.concurrent.atomic.AtomicBoolean

/** UI-owned gate; only foreign WorldLane work is claiming/createWorld on the approved memory slot. */
internal class EidolithOwnerConsentGate {
    class Offer internal constructor()
    class Session private constructor():EidolithTransientOwnerField {
        private val live=AtomicBoolean(true)
        override fun isLive()=live.get()
        private val worldClaimed=AtomicBoolean()
        override fun claimWorld():Sandbox? {
            if(!live.get() || !worldClaimed.compareAndSet(false,true)) return null
            // Scope can be revoked before the field receives the new world. Don't publish it then.
            return Sandbox.begin(8L).takeIf { live.get() }
        }
        override fun revoke() { live.set(false) }
        companion object {
            internal fun create()=Session()
        }
    }
    private var currentOffer:Offer?=null
    private var session:Session?=null

    fun show(admitted:Boolean):Offer? {
        clear()
        return if(admitted) Offer().also { currentOffer=it } else null
    }

    /** Only the positive action listener calls this; dismissal never supplies a grant. */
    fun approve(offer:Offer,positiveAction:Boolean,foreground:Boolean):Session? {
        if(currentOffer!==offer) return null
        currentOffer=null
        if(!positiveAction || !foreground) return null
        return Session.create().also { session=it }
    }

    fun owns(candidate:EidolithTransientOwnerField):Boolean = session===candidate && candidate.isLive()

    fun dismiss(offer:Offer) {
        if(currentOffer===offer) clear() // dismissal after explicit accept does not undo the transferred session
    }

    fun background() { clear() }

    private fun clear() {
        currentOffer=null
        session?.revoke()
        session=null
    }
}
