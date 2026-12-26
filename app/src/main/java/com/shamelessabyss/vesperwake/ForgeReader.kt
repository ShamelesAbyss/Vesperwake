// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Only the winning request owns a callback. A native call already underway
 * can finish, but there is at most one queued successor and no active Field. */
internal class ForgeReader {
    private val main=Handler(Looper.getMainLooper())
    private var token=0L
    private var closed=false
    private var busy=false
    private var next:Runnable?=null

    fun request(seed:Long,size:Int,settings:IntArray,done:(ForgePreview?)->Unit) {
        if(closed)return
        val id=++token
        next=null
        main.removeCallbacksAndMessages(null)
        if(size !in 0..6 || !ForgeSpec.valid(settings)) { done(null); return }
        val values=settings.copyOf()
        val key=key(seed,size,values)
        cached(key)?.let { done(it); return }
        main.postDelayed({
            next=Runnable {
                busy=true
                worker.execute {
                    val page=cached(key) ?: runCatching {
                        EidolithNativeRuntime().forgePreview(seed,size,values)?.let { decode(seed,it) }
                    }.getOrNull()?.also { remember(key,it) }
                    // Use a separate handler so a debounce can never discard the
                    // completion that opens the worker for the latest request.
                    replies.post {
                        busy=false
                        if(!closed && id==token)done(page)
                        drain()
                    }
                }
            }
            drain()
        },135)
    }
    private fun drain(){
        if(!closed && !busy)next?.also { next=null }?.run()
    }
    fun close(){
        closed=true
        next=null
        main.removeCallbacksAndMessages(null)
    }
    companion object {
        private val worker=Executors.newSingleThreadExecutor { r ->
            Thread(r,"Forge survey").apply { priority=Thread.NORM_PRIORITY-1 }
        }
        private val replies by lazy { Handler(Looper.getMainLooper()) }
        private val recent=LinkedHashMap<String,ForgePreview>(4,.75f,true)
        private fun key(seed:Long,size:Int,values:IntArray)=ForgeSpec.share(seed,size,1,values)
        @Synchronized private fun cached(key:String)=recent[key]
        @Synchronized private fun remember(key:String,page:ForgePreview) {
            recent[key]=page
            if(recent.size>3)recent.remove(recent.keys.first())
        }
        fun current(plan:ExpeditionPlan):ForgePreview? {
            if(!plan.unified || !ForgeSpec.valid(plan.forge))return null
            val size=plan.continentalSize?.takeIf { it in 0..6 } ?: return null
            return cached(key(plan.seed.toLongOrNull() ?: return null,size,plan.forge))
        }
        fun decode(seed:Long,p:IntArray):ForgePreview? {
            if(p.size!=1284 || p[0]!=0x56574631 || p[1] !in 1024..131072 ||
                p[2] !in 512..4096 || p[3] !in 0 until p[2])return null
            val cells=List(160){ i ->
                val o=4+8*i
                if(p[o] !in 0 until p[2] || p[o+1] !in 0..p[o] || p[o+2] !in 0..19 ||
                    p[o+3] !in 0..5 || p[o+4] !in -1 until p[2] || p[o+5] !in 0..65535 ||
                    p[o+6] !in 0..65535 || p[o+7] !in 0..65535)return null
                ForgeColumn(p[o],p[o+1],p[o+2],p[o+3],p[o+4],p[o+5],p[o+6],p[o+7])
            }
            return ForgePreview(seed,p[1],p[2],p[3],cells)
        }
    }
}

/** Exactly one of cancellation and the first persistent operation wins. */
internal class CreationPermit {
    private val state=AtomicInteger(0)
    fun cancel()=state.compareAndSet(0,-1)
    fun claim()=state.compareAndSet(0,1)
    val cancelled get()=state.get()<0
    val available get()=state.get()==0
}
