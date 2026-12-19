// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val queue=ArrayDeque<Runnable>()
    var samples=0
    var acceptPost=true
    val wake=EidolithSourceWake({ if(acceptPost) queue.add(it);acceptPost },{ samples++ })
    repeat(20){wake.signal()}
    check(queue.isEmpty())
    wake.unblock()
    repeat(20){wake.signal()}
    check(queue.size==1)
    wake.block()
    queue.removeFirst().run()
    check(samples==0)
    wake.unblock()
    queue.removeFirst().run()
    check(samples==1)
    wake.block()
    repeat(50){wake.signal()}
    check(queue.isEmpty())
    wake.unblock()
    queue.removeFirst().run()
    check(samples==2)
    wake.signal()
    wake.block()
    wake.unblock()
    check(queue.size==1)
    queue.removeFirst().run()
    check(samples==3)
    acceptPost=false
    wake.signal()
    check(queue.isEmpty())
    acceptPost=true
    wake.signal()
    queue.removeFirst().run()
    check(samples==4)
    println("EIDOLITH_SOURCE_WAKE_HOST_PASS")
}
