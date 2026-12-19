// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

fun main() {
    val vk=EidolithStrictPresentation.Backend.VULKAN
    val gles=EidolithStrictPresentation.Backend.GLES_ANGLE
    val unavailable=EidolithStrictPresentation.Stop.BACKEND_UNAVAILABLE
    fun angleAfterPreflight(gate:EidolithStrictPresentation):Long {
        val direct=checkNotNull(EidolithProcessSurfaceGeneration.take())
        check(gate.open(direct,vk))
        check(gate.retire(direct,unavailable))
        check(!gate.open(direct+1,gles)) // Do not advance until retirement is proved.
        check(gate.finishRetirement(direct,true))
        val next=checkNotNull(EidolithProcessSurfaceGeneration.take())
        check(next>direct && gate.open(next,gles))
        return next
    }
    val beforeRecreate=EidolithStrictPresentation()
    val first=angleAfterPreflight(beforeRecreate)
    val stale=checkNotNull(beforeRecreate.offer())
    // Native recorded the generation before rejecting the first ANGLE driver.
    check(beforeRecreate.retire(first,unavailable) && beforeRecreate.finishRetirement(first,true))
    val afterRecreate=EidolithStrictPresentation()
    check(afterRecreate.generation==0L)
    val second=angleAfterPreflight(afterRecreate)
    check(second>first && !afterRecreate.queued(stale) && !afterRecreate.observed(stale))
    val current=checkNotNull(afterRecreate.offer())
    check(afterRecreate.queued(current) && afterRecreate.observed(current))

    val nearEnd=AtomicLong(Long.MAX_VALUE-1)
    check(EidolithProcessSurfaceGeneration.takeFrom(nearEnd)==Long.MAX_VALUE)
    check(EidolithProcessSurfaceGeneration.takeFrom(nearEnd)==null && nearEnd.get()==Long.MAX_VALUE)

    val seen=ConcurrentHashMap.newKeySet<Long>()
    val workers=(1..4).map { thread { repeat(256) { check(seen.add(checkNotNull(EidolithProcessSurfaceGeneration.take()))) } } }
    workers.forEach { it.join() }
    check(seen.size==1024 && seen.all { it>second })
    println("EIDOLITH_PROCESS_SURFACE_GENERATION_PASS recreate stale-ticket exhaustion concurrent-distinct")
}
