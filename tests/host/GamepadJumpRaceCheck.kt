package com.shamelessabyss.vesperwake

import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Real concurrent JVM operations on the game's queue; not Android or Bluetooth input. */
fun main() {
    val iterations=12_000
    val queue=QueuedGamepadJump()
    val sync=CyclicBarrier(3)
    val direct=AtomicInteger()
    val padObserved=AtomicBoolean()
    val combinedObserved=AtomicBoolean()
    fun syncThreads() { sync.await(5,TimeUnit.SECONDS) }

    val consumer=Thread({
        repeat(iterations) {
            syncThreads()
            val directJump=direct.getAndSet(0)!=0
            val pad=queue.take()
            padObserved.set(pad)
            combinedObserved.set(pad || directJump)
            syncThreads()
        }
    },"gamepad-queue-consumer")
    val revoker=Thread({
        repeat(iterations) { i ->
            syncThreads()
            val device=17+i
            queue.revoke(if(i%4==1 || i%4==2) -(device+1) else device)
            syncThreads()
        }
    },"gamepad-queue-revoker")
    consumer.isDaemon=true;revoker.isDaemon=true
    consumer.start();revoker.start()
    var ownedWins=0;var ownedCancelled=0
    repeat(iterations){i ->
        val device=17+i
        queue.clear()
        if(i%4!=2) queue.offer(device)
        direct.set(if(i%4==3) 1 else 0)
        syncThreads()
        syncThreads()
        val pad=padObserved.get()
        when(i%4) {
            0 -> {
                if(pad) ownedWins++ else ownedCancelled++
                check(combinedObserved.get()==pad)
            }
            1 -> check(pad && combinedObserved.get())
            2 -> check(!pad && !combinedObserved.get())
            3 -> check(combinedObserved.get())
        }
        check(direct.get()==0 && !queue.take())
    }
    consumer.join(5_000);revoker.join(5_000)
    check(!consumer.isAlive && !revoker.isAlive)
    check(ownedWins+ownedCancelled==iterations/4)
    println("GAMEPAD_JUMP_RACE_PASS: $iterations concurrent rounds; matching race consumed=$ownedWins canceled=$ownedCancelled; no duplicates, unrelated cancellation, or direct-input loss")
}
