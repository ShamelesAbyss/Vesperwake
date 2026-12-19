// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Main-thread ownership with an atomic handoff to the one world worker. */
internal class PauseMenuSaveGate {
    internal class Ticket {
        private val queued=AtomicBoolean(true)
        internal fun claim():Boolean = queued.compareAndSet(true,false)
        internal fun retire() { queued.set(false) }
    }

    private var current:Ticket?=null

    fun begin():Ticket? {
        if(current!=null) return null
        return Ticket().also { current=it }
    }

    fun retire() {
        current?.retire()
        current=null
    }

    fun complete(ticket:Ticket):Boolean {
        if(current!==ticket) return false
        retire()
        return true
    }
}

/** Compare the committed file without allocating a second unbounded world buffer. */
internal fun exactPauseSaveReadback(expected:ByteArray,selected:InputStream):Boolean {
    val buffer=ByteArray(8*1024)
    var offset=0
    while(offset<expected.size) {
        val read=selected.read(buffer,0,minOf(buffer.size,expected.size-offset))
        if(read<=0) return false
        for(index in 0 until read) {
            if(buffer[index]!=expected[offset+index]) return false
        }
        offset+=read
    }
    return selected.read()==-1
}
