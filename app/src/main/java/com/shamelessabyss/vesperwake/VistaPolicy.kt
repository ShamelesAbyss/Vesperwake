// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** UI and world thread exchange one immutable packed cost word.
 * Duration zero means no timer. Never infer a GPU time from VSYNC. */
internal object VistaPolicy {
    private val limits=intArrayOf(800,1600,2048,4096,8192)
    fun records(tier:Int)=limits[tier.coerceIn(0,4)]
    fun tier(sky:Int,profile:Int,engine:Int,adaptive:Int):Int{
        val ceiling=if(engine==3 && profile==3)4 else engine
        return minOf(sky,ceiling,adaptive).coerceIn(0,4)
    }
    fun costs(cpu:Long,gpu:Long,charge:Int,charging:Int):Int {
        fun encode(us:Long)=if(us<=0)0 else ((us.coerceAtMost(65472)+63)/64).toInt()
        val level=if(charge in 0..100)charge else 127
        return (1 shl 29) or encode(cpu) or (encode(gpu) shl 10) or (level shl 20) or
            ((if(charging in 0..2)charging else 0) shl 27)
    }
    /** One producer and one consumer, with no replay and no per-frame objects.
     * A newer observation replaces an unread older one. */
    class Costs {
        private val latest=java.util.concurrent.atomic.AtomicLong()
        fun put(word:Int,now:Long){
            latest.set((now shl 32) or (word.toLong() and 0xffffffffL))
        }
        fun clear(){latest.set(0)}
        fun take(now:Long):Int {
            val pair=latest.getAndSet(0)
            val age=(now-(pair ushr 32)) and 0xffffffffL
            return if(age<=500)pair.toInt() else 0
        }
    }
    /** Bounded host veto on optional art. A callback interval is never
     * presented as GPU duration. Two consecutive bad windows are required. */
    class LoadWindow(private val width:Int,private val misses:Int) {
        private var used=0
        private var late=0
        private var previous=false
        private var rate=0
        @Volatile var constrained=false
            private set
        fun clear(){
            used=0;late=0;previous=false;rate=0;constrained=false
        }
        fun observe(us:Long,hz:Int) {
            if(us<=0 || us>500000 || hz !in 24..240){clear();return}
            if(rate!=hz){clear();rate=hz}
            if(us*hz>1500000)late++
            if(++used==width){
                val bad=late>=misses
                constrained=previous && bad
                previous=bad
                used=0;late=0
            }
        }
    }
    /** Rate limiter on discretionary increases only. The engine can take
     * capacity back immediately. No frames or decisions enter a save. */
    class Recovery {
        private var since=0L
        private var cap=0
        private var last=0L
        fun update(request:Int,now:Long,resize:Boolean):Int {
            when {
                resize || last==0L || now<last || now-last>2200L->{cap=0;since=now}
                request<cap->{cap=request;since=now}
                request==cap->since=now
                now-since>=3000L->{cap++;since=now}
            }
            last=now
            return minOf(cap,request)
        }
    }
}
