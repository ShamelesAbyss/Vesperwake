// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs

/** Start with empty hands. The first tree pays for light at a second tree. */
internal object HighboughJourney {
    fun verify(runner:Instrumentation):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x2323232323232323L
            var sid=rt.worldDecode(checkNotNull(rt.forgeCreate(21,UUID(id,id),0,1,null,IntArray(24))))
            check(sid>0L)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            val reply=IntArray(28)
            fun step(axis:Double=0.0,jump:Boolean=false) {
                check(rt.worldStepTick(axis,jump,pose,meta)>=0)
            }
            fun walk(x:Int) {
                var blocked=false
                repeat(1000) {
                    val before=pose[0]
                    val d=x+.5-before
                    if(abs(d)<.05 && meta[2] and 1L!=0L)return
                    step((d/.11).coerceIn(-1.0,1.0),blocked)
                    blocked=!blocked && abs(before-pose[0])<.01
                }
                error("No path to $x")
            }
            fun page(n:Int=1)=IntArray(28).also {
                check(rt.waterRoad(sid,n,0,RootsPanel.QUERY,it)==0)
            }
            fun accept(verb:Int,n:Int=1) {
                val p=page(n)
                check(rt.waterRoad(sid,p[1],verb,0,reply)==1) { "Grove $verb at tick ${meta[0]}" }
            }
            fun fell(x:Int) {
                val tree=page()
                check(tree[15]==x && tree[19] in 1..12)
                repeat(tree[19]) { accept(124); repeat(15){step()} }
                repeat(30){step()}
                check(page()[17]==5)
            }
            fun reopen(){
                val bytes=checkNotNull(rt.worldEncode())
                val horizon=page(HorizonWindow.PAGE)
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                sid=rt.worldDecode(bytes)
                check(sid>0 && bytes.contentEquals(rt.worldEncode()))
                check(page(HorizonWindow.PAGE).contentEquals(horizon))
            }
            repeat(30){step()}
            for(verb in 120..123)accept(verb)
            walk(41)
            fell(41)
            val landing=page()
            accept(125)
            check(RootsPanel.logReceipt(landing,page())?.endsWith("+1 seed")==true)
            walk(45)
            accept(163,3)
            accept(164,3)
            check(page()[25]==1 && page()[8]==13)
            walk(-22)
            val grove=page(HorizonWindow.PAGE)
            check(grove[4]==-22 && grove[5]==-9 && grove[24] and 1!=0 && grove[2] and 1==0)
            check(rt.worldPlace(sid,meta[0],-20,-13,4)==0)
            check(page(HorizonWindow.PAGE)[2] and 1!=0)
            walk(-20)
            fell(-19)
            reopen()
            val pile=page()
            check(pile[15]==-19 && pile[16]==-9 && pile[27]==11)
            accept(125)
            check(RootsPanel.logReceipt(pile,page())=="+11 timber   /   +2 seeds")
            check(rt.waterRoad(sid,pile[1],125,0,reply)==0)
            check(page()[25]==3 && page()[8]==24)
            accept(126)
            reopen()
            val planted=page()
            check(planted[25]==2 && planted[8]==24 && planted[15]==-19 && planted[17]==1)
            return "HIGHBOUGH_JNI_PASS seed=21 center=-22 fir=-19 seeds=1,3,2 timber=13,24 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
