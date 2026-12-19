// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** No unbounded queue: one wake reservation, suppressed while a ticket is in flight. */
class EidolithSourceWake(private val post:(Runnable)->Boolean,private val drain:()->Unit) {
    private val lock=Any()
    private var open=false
    private var queued=false
    private val callback=Runnable {
        val ready=synchronized(lock) { queued=false;open }
        if(ready)drain()
    }
    fun signal() {
        synchronized(lock) { if(!open||queued)return;queued=true }
        if(!post(callback))synchronized(lock) { queued=false }
    }
    fun block() { synchronized(lock) { open=false } }
    fun unblock() { synchronized(lock) { open=true };signal() }
}
