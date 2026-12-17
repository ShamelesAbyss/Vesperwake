package com.shamelessabyss.vesperwake

import java.util.concurrent.atomic.AtomicReference

/** Debug-only readback used by attached Android smoke. No game inputs or storage access. */
internal data class DrawnWispFrame(val tick:Long,val carried:Int,val armed:Boolean,val live:Int,
                                  val drawn:Int,val settledLit:Int)
internal object WispFrameProbe {
    private val sink=AtomicReference<AtomicReference<DrawnWispFrame>?>()
    fun attach(next:AtomicReference<DrawnWispFrame>) { check(sink.compareAndSet(null,next)) }
    fun detach(old:AtomicReference<DrawnWispFrame>) { sink.compareAndSet(old,null) }
    fun current():AtomicReference<DrawnWispFrame>?=sink.get()
}
