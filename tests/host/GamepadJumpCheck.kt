package com.shamelessabyss.vesperwake
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

fun main() {
    val jump=QueuedGamepadJump()
    val commands=LinkedBlockingQueue<()->Unit>()
    val done=LinkedBlockingQueue<Unit>()
    val direct=AtomicInteger()
    val worker=Thread {
        while (true) {
            try { commands.take().invoke(); done.put(Unit) }
            catch (_: InterruptedException) { return@Thread }
        }
    }.also { it.start() }
    fun sample(expected:Boolean) {
        var observed:Boolean?=null
        commands.put {
            val directJump=direct.getAndSet(0)!=0
            observed=jump.take() || directJump
        }
        done.take()
        check(observed==expected)
    }
    try {
        for(id in listOf(1,400,-1,Int.MIN_VALUE,Int.MAX_VALUE)) {
            jump.offer(id); jump.revoke(id); sample(false)
            jump.offer(id); jump.revoke(id xor -1); sample(true); sample(false)
            direct.set(1); jump.offer(id); jump.revoke(id); sample(true); sample(false)
            direct.set(1); jump.offer(id); sample(true); sample(false)
            jump.offer(id); jump.clear(); sample(false)
            jump.offer(id); sample(true); jump.revoke(id); sample(false)
            jump.offer(id); jump.offer(id xor -1); jump.revoke(id); sample(true); sample(false)
        }
    } finally { worker.interrupt(); worker.join() }
    println("GAMEPAD_JUMP_HOST_PASS: 60 worker samples, matching/unrelated revocation, clear, coexistence, no duplicate")
}
