// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

fun main() {
    val period=16_666_667L
    for (work in 0L..16_000_000L step 1000L)
        check(work+WorldPulse.afterWork(period,work)==period)
    check(WorldPulse.afterWork(period,Long.MIN_VALUE)==period)
    check(WorldPulse.afterWork(period,Long.MAX_VALUE)==500_000L)
    val lane=ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy=true }
    try {
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        val resumed=CountDownLatch(1)
        val runs=AtomicInteger()
        val loop=WorldPulse(lane,1_000_000_000L,{ 15L }) {
            if(runs.incrementAndGet()==1) {
                entered.countDown()
                check(release.await(5,TimeUnit.SECONDS))
            } else resumed.countDown()
            10L
        }
        loop.start()
        check(entered.await(5,TimeUnit.SECONDS))
        loop.start()
        loop.stop()
        val order=AtomicInteger()
        lane.execute { order.set(runs.get()) }
        loop.start()
        release.countDown()
        check(resumed.await(5,TimeUnit.SECONDS))
        lane.submit {}.get(5,TimeUnit.SECONDS)
        check(order.get()==1 && runs.get()==2 && loop.wakes==1L)
        check(lane.queue.size==1)
        loop.stop()
        loop.stop()
        check(lane.queue.isEmpty())
        println("World pulse passed 16001 cost samples, stall, pause during work and ordered restart")
    } finally {
        lane.shutdownNow()
    }
}
