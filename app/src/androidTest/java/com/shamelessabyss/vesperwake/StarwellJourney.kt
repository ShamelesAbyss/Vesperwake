// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs

/** The same paid route as the west-coast Rust journey. Use the field
 * command for an isolated recharge probe, without granting a relic. */
internal object StarwellJourney {
    fun verify(runner:Instrumentation):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x2323232323232323L
            var sid=rt.worldDecode(checkNotNull(rt.forgeCreate(-33L,UUID(id,id),0,1,null,IntArray(24))))
            check(sid>0)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            val reply=IntArray(28)
            fun step(axis:Double=0.0,jump:Boolean=false) {
                check(rt.worldStepTick(axis,jump,pose,meta)>=0)
            }
            fun page(n:Int)=IntArray(28).also {
                val q=if(n==0)0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid,n,0,q,it)==0)
            }
            fun market(verb:Int) {
                val p=page(3)
                check((p[27] ushr 17 and 3)==1)
                check(rt.waterRoad(sid,p[1],verb,0,reply)==1)
                check(rt.waterRoad(sid,p[1],verb,0,reply)==0)
            }
            fun probe(light:Boolean) {
                val before=page(HorizonWindow.PAGE)
                check(before[12]== -384 && before[13]==8 && before[24] and 16!=0)
                check((before[2] and 16!=0)==light)
                val way=page(SitePage.PAGE)
                val save=checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                sid=rt.worldDecode(save)
                check(sid>0 && save.contentEquals(rt.worldEncode()))
                check(page(HorizonWindow.PAGE).contentEquals(before))
                val survey=checkNotNull(SitePage().sample(sid,meta[0]) {
                    page(SitePage.PAGE).copyInto(it)
                    check(it.contentEquals(way))
                    true
                })
                val bank=survey.places.single { it.code=='5' }
                val sketch=checkNotNull(survey.sketch(bank))
                check(sketch.known && sketch.archived && !sketch.restored && sketch.socket==0)
                check(sketch.variant==(before[3] ushr 12 and 7))
                check(sketch.x== -384 && sketch.y==8)
                val fourth=if(light)20 else 40
                fun cast()=rt.waterRoad(sid,page(0)[10],263,(-100 and 65535),reply)
                for(tick in 0..fourth) {
                    check(cast()==if(tick<3 || tick==fourth)1 else 0) { "Net focus $light at $tick" }
                    check(cast()==0)
                    step()
                }
            }
            repeat(30){step()}
            val unseen=page(SitePage.PAGE)
            check(unseen[1] and 16==0 && unseen[21] ushr 12 and 7==0)
            var cut=2
            while(cut==2 && meta[0]<100L) {
                step()
                cut=rt.worldWorkMine(sid,meta[0],-328,4)
            }
            check(cut==3)
            while(meta[0]<547L) {
                val dx= -383.5-pose[0]
                step((dx/.11).coerceIn(-1.0,1.0),abs(dx)>1.25 && meta[2] and 1L!=0L)
            }
            check(abs(pose[0]+383.5)<.01 && meta[2] and 1L!=0L)
            market(169)
            repeat(120){step()}
            market(174)
            probe(false)
            check(rt.worldPlace(sid,meta[0],-382,4,4)==0)
            probe(true)
            return "STARWELL_JNI_PASS seed=-33 bank=-384 tick=547 dark=40 lit=20 cold=2 sketch=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
