package com.shamelessabyss.vesperwake

import java.util.concurrent.atomic.AtomicReference

/** Worker acknowledgements only, never a claim about physical posture. */
internal object ViewportClockProbe {
    data class Pulse(val number:Long,val tick:Long,val revision:Long,val playable:Boolean,val modal:Boolean,
        val firstVisibleBefore:Long,val firstVisibleAfter:Long)
    private val listener=AtomicReference<AtomicReference<Pulse>?>(null)
    fun attach(sink:AtomicReference<Pulse>) {
        check(BuildConfig.DEBUG && listener.compareAndSet(null,sink))
    }
    fun detach(sink:AtomicReference<Pulse>) { listener.compareAndSet(sink,null) }
    fun publish(tick:Long,revision:Long,playable:Boolean,modal:Boolean) {
        val sink=listener.get() ?: return
        val previous=sink.get()
        val first=playable && !modal && previous?.playable==false && previous.tick>=0L
        val before=if(first) previous!!.tick else previous?.takeIf { it.revision==revision }?.firstVisibleBefore ?: -1L
        val after=if(first) tick else previous?.takeIf { it.revision==revision }?.firstVisibleAfter ?: -1L
        sink.set(Pulse((previous?.number ?: 0L)+1L,tick,revision,playable,modal,before,after))
    }
}
