// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID

/** No grant. Reuse Seedkin's known moss seam to pay for a two-cell build,
 * capture it, reclaim it, mirror it and reopen from a second native handle. */
internal object ArchitectJourney {
    fun verify(runner:Instrumentation){
        if(!BuildConfig.EIDOLITH_NATIVE)return
        fun <T> detached(block:(EidolithNativeRuntime)->T):T {
            val rt=EidolithNativeRuntime()
            try{check(rt.start());return block(rt)}
            finally{runner.runOnMainSync{rt.close()}}
        }
        fun site(rt:EidolithNativeRuntime,sid:Long)=checkNotNull(BuildWindow.read{page->
            IntArray(28).takeIf{rt.waterRoad(sid,page,0,RootsPanel.QUERY,it)==0}
        })
        val (save,expected)=detached {rt->
            val id=0x0606060606060606L
            val start=checkNotNull(rt.forgeCreate(11,UUID(id,id),0,1,null,IntArray(24)))
            val sid=rt.worldDecode(start)
            check(sid>0)
            for(n in 1..24){
                if(n%12==0)check(rt.worldWorkMine(sid,n.toLong(),150+n/12,-14)==3)
                check(rt.worldStepTick(0.0,false,DoubleArray(3),LongArray(3))>=0)
            }
            var a=site(rt,sid)
            check(a.stock[1]==2)
            val free=(0 until 525).filter{a.status(it,1)==0}
            val pairs=free.filter{it%25<24 && it+1 in free}
            val first=pairs.first()
            val second=pairs.last{it>first+1}
            fun apply(op:Int,i:Int) {
                val old=a
                val rune=(op shl 10) or i
                fun trySet()=rt.waterRoad(sid,old.revision,278,rune,IntArray(28))
                check(trySet()==1)
                val bytes=checkNotNull(rt.worldEncode())
                check(trySet()!=1 && bytes.contentEquals(rt.worldEncode()))
                a=site(rt,sid)
            }
            apply(1,first);apply(1,first+1)
            check(a.stock[1]==0)
            val plan=checkNotNull(BuildPattern.capture("Bank walk",2,1){x,_->
                a.capture(a.left+first%25+x,a.top+first/25)
            })
            apply(8,first);apply(8,first+1)
            check(a.stock[1]==2)
            val export=checkNotNull(BuildPattern.parse(plan.share())).mirrored()
            val lines=a.preview(a.plan(export,a.left+second%25,a.top+second/25))
            check(lines.words.size==2)
            for(word in lines.words)apply(word ushr 10,word and 1023)
            check(a.stock[1]==0)
            checkNotNull(rt.worldEncode()) to a.terrain()
        }
        detached {rt->
            val sid=rt.worldDecode(save)
            check(sid>0 && checkNotNull(rt.worldEncode()).contentEquals(save))
            val a=site(rt,sid)
            check(a.stock[1]==0 && a.terrain().contentEquals(expected))
        }
        android.util.Log.i("Architect","ARCHITECT_JNI_PASS seed=11 moss=2->0->2->0 stale=6 reopen=1")
    }
}
