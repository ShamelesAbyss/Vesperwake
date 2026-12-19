// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.random.Random

object PrismaAdmissionFrameChecks {
    fun run() {
        val rng=Random(37)
        val cache=BoundedAtlasCache<Long,Long>(24,PrismaAtlas.CHUNK_BYTES*19)
        val frames=PrismaAdmissionFrames(cache,2)
        val keys=LongArray(80) { (it.toLong() shl 32) xor 0xffffffffL }
        repeat(3000) { i ->
            if(i%8==0) keys.shuffle(rng)
            if(i%21==0) cache.clear()
            if(i%9==0) cache.put(keys.last(),0L,PrismaAtlas.CHUNK_BYTES)
            if(i%5==0) cache.remove(keys[0])
            if(i%10==0) { frames.begin(); frames.include(Long.MIN_VALUE) }
            val n=if(i%13==0) 0 else if(i%7==0) 15 else 64
            val view=keys.take(n)
            val before=cache.keysSnapshot()
            val expected=PrismaFrameAdmission(view,before,24,cache.maxBytes,2)
            frames.begin()
            for(key in view) frames.include(key)
            val policy=frames.select()
            check(cache.keysSnapshot()==before.filter { expected.admits(it) }.toSet())
            for(key in keys) {
                check(policy.admits(key)==expected.admits(key))
                check(policy.tryBuild(key)==expected.tryBuild(key))
                if(i%3==0 && policy.admits(key)) cache.put(key,key,PrismaAtlas.CHUNK_BYTES)
            }
        }
        println("PASS 3000 admission frames including evictions, reorder and interrupted scans")
    }

    /** Optional desktop JVM allocation probe, separate from correctness checks. */
    @JvmStatic fun main(args:Array<String>) {
        val bean=java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        check(bean.isThreadAllocatedMemorySupported)
        bean.isThreadAllocatedMemoryEnabled=true
        val tid=Thread.currentThread().id
        val keys=LongArray(64) { (it.toLong()+1) shl 32 }
        val cache=BoundedAtlasCache<Long,Long>(24,PrismaAtlas.DEFAULT_CACHE_BYTES)
        for(i in 40..63) cache.put(keys[i],0L,PrismaAtlas.CHUNK_BYTES)
        val frames=PrismaAdmissionFrames(cache,2)
        fun sample(reuse:Boolean):Long {
            val start=bean.getThreadAllocatedBytes(tid)
            repeat(10000) {
                val policy=if(reuse) {
                    frames.begin()
                    for(key in keys) frames.include(key)
                    frames.select()
                } else {
                    val view=ArrayList<Long>()
                    for(key in keys) view.add(key)
                    val residents=cache.keysSnapshot()
                    val fresh=PrismaFrameAdmission(view,residents,24,cache.maxBytes)
                    for(key in residents) if(!fresh.admits(key)) cache.remove(key)
                    fresh
                }
                check(policy.tryBuild(keys[40]) && policy.tryBuild(keys[41]) && !policy.tryBuild(keys[42]))
            }
            return (bean.getThreadAllocatedBytes(tid)-start)/10000
        }
        repeat(3) { println("warm admission bytes/frame original="+sample(false)+" reused="+sample(true)) }
    }
}
