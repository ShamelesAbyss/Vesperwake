package com.shamelessabyss.vesperwake

import java.util.concurrent.atomic.AtomicReference

/** Debug readback of exact live draw inputs. No graphics mutation, app controls, or save access. */
internal data class CavePixelFrame(val centerX:Double,val centerY:Double,val unit:Float,
                                   val midX:Float,val midY:Float,val originX:Int,val originY:Int,
                                   val upper:Int,val lower:Int,val playerLit:Int)
internal object CaveFrameProbe {
    private val sink=AtomicReference<AtomicReference<CavePixelFrame>?>()
    const val UPPER_X=16
    const val UPPER_Y=25
    const val LOWER_X=16
    const val LOWER_Y=26
    const val LIT_X=15
    const val LIT_Y=28
    fun attach(next:AtomicReference<CavePixelFrame>) { check(sink.compareAndSet(null,next)) }
    fun detach(old:AtomicReference<CavePixelFrame>) { sink.compareAndSet(old,null) }
    fun current()=sink.get()
}
