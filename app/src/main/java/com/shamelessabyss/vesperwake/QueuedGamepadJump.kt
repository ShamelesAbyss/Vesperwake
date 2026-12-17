package com.shamelessabyss.vesperwake

import java.util.concurrent.atomic.AtomicLong

/** Main thread offers/revokes; worker consumes once. It never owns touch or keyboard input. */
internal class QueuedGamepadJump {
    private val pending = AtomicLong(NONE)

    fun offer(deviceId:Int) { pending.set(deviceId.toLong()) }

    fun revoke(deviceId:Int) { pending.compareAndSet(deviceId.toLong(), NONE) }

    fun clear() { pending.set(NONE) }

    fun take():Boolean = pending.getAndSet(NONE) != NONE

    private companion object { const val NONE = Long.MIN_VALUE }
}
