// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.atomic.AtomicLong

/** Native surface owners retain their high-water marks for this app process. */
object EidolithProcessSurfaceGeneration {
    private val current=AtomicLong(0)

    /** Reserve once across direct Vulkan, ANGLE and Activity recreation. Failed opens consume the ID. */
    fun take():Long? = takeFrom(current)

    internal fun takeFrom(clock:AtomicLong):Long? {
        while(true) {
            val prior=clock.get()
            if(prior<0||prior==Long.MAX_VALUE)return null
            val next=prior+1
            if(clock.compareAndSet(prior,next))return next
        }
    }
}
