package com.shamelessabyss.vesperwake

import java.util.concurrent.atomic.AtomicReference

data class MenuClockObservation(val tick:Long,val modalRevision:Long,val paused:Boolean,
    val firstResumeBefore:Long,val firstResumeAfter:Long)

object MenuClockProbe {
    private val listener=AtomicReference<AtomicReference<MenuClockObservation>?>(null)
    fun attach(sink:AtomicReference<MenuClockObservation>) {
        check(BuildConfig.DEBUG)
        check(listener.compareAndSet(null,sink))
    }
    fun detach(sink:AtomicReference<MenuClockObservation>) { listener.compareAndSet(sink,null) }
    internal fun publish(tick:Long,revision:Long,paused:Boolean,before:Long=-1L,after:Long=-1L) {
        if(BuildConfig.DEBUG) listener.get()?.set(MenuClockObservation(tick,revision,paused,before,after))
    }
}
