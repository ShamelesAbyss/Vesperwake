// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/**
 * Render-owner-thread admission for an opt-in live graphics provider.
 *
 * The Canvas implementation is authoritative until an actual private render/import/composite
 * witness succeeds for this surface generation. An advertised GPU feature, library load,
 * ABI match, or separate lab run is not that witness. The owner creates and retires all
 * provider resources; post worker results back to the owner before calling this class.
 */
class EidolithLiveBackendAdmission(debug: Boolean, providerPackaged: Boolean, optedIn: Boolean) {
    class Ticket internal constructor()

    enum class InitResult { EXACT_INTEROP_WITNESS, UNAVAILABLE }

    private val permitted = debug && providerPackaged && optedIn
    private var pending: Ticket? = null
    private var admitted: Ticket? = null
    private var attempted = false

    /** Starts only once per attached surface; null means keep drawing Canvas. */
    fun begin(hasHardwareCanvas: Boolean): Ticket? {
        if (!permitted || !hasHardwareCanvas || attempted) return null
        return Ticket().also {
            attempted = true
            pending = it
        }
    }

    /** False on failed initialization or a stale/duplicate completion. */
    fun complete(ticket: Ticket, result: InitResult): Boolean {
        if (ticket !== pending) return false
        pending = null
        if (result != InitResult.EXACT_INTEROP_WITNESS) return false
        admitted = ticket
        return true
    }

    /** Additional per-draw frame identity/availability checks belong to the compositor. */
    fun canUse(ticket: Ticket?, hasHardwareCanvas: Boolean): Boolean =
        hasHardwareCanvas && ticket != null && ticket === admitted

    /** Fail closed for the rest of this surface instance; no retry in onDraw. */
    fun revoke(ticket: Ticket) {
        if (ticket === pending) pending = null
        if (ticket === admitted) admitted = null
    }

    /** Unpublish immediately on detach/recreation before asynchronously retiring resources. */
    fun surfaceChanged() {
        pending = null
        admitted = null
        attempted = false
    }
}
