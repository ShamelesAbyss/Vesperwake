// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Walk from a bare landing to a visible sign, then restore the bank with
 * the proceeds of the first catch. Only the player-facing JNI is used. */
internal object LanternJourney {
    fun verify(runner:Instrumentation):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x2323232323232323L
            var sid=rt.worldDecode(checkNotNull(rt.forgeCreate(29,UUID(id,id),0,1,null,IntArray(24))))
            check(sid>0)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            fun stock():IntArray=IntArray(6).also { check(rt.worldReadSnapshot(pose,it,meta)==0) }
            fun step(axis:Double=0.0,jump:Boolean=false) {
                check(rt.worldStepTick(axis,jump,pose,meta)>=0)
            }
            fun ground()=meta[2] and 1L!=0L
            fun page(n:Int)=IntArray(28).also { check(rt.waterRoad(sid,n,0,RootsPanel.QUERY,it)==0) }
            fun use(report:IntArray,verb:Int) {
                check(rt.waterRoad(sid,report[1],verb,0,IntArray(28))==1)
                check(rt.waterRoad(sid,report[1],verb,0,IntArray(28))==0)
            }
            check(stock().all { it==0 })
            repeat(30){step()}
            var sign:IntArray?=null
            var first=0
            while(meta[0]<3750L) {
                val d=sign?.let { it[10]+.5-pose[0] } ?: -1000.0
                if(abs(d)<.01 && ground())break
                step((d/.11).coerceIn(-1.0,1.0),abs(d)>1.25 && ground())
                if(sign==null) {
                    val report=page(HorizonWindow.PAGE)
                    if(report[1] and 8!=0) {
                        sign=report
                        first=floor(pose[0]).toInt()
                    }
                }
            }
            val bank=checkNotNull(sign)
            val x=bank[10]
            val y=bank[11]
            val arrival=meta[0]
            check(first==-160 && x==-288 && y==6 && ground())
            check(abs(pose[0]-x-.5)<.01 && (pose[1]+.72).roundToInt()==y)
            val site=page(HorizonWindow.PAGE)
            check(site[23] and 8!=0 && site[24] and 8!=0 && site[2] and 8==0)
            val socket=x+if(site[22] and 8!=0)2 else -2
            for(i in 1..2) {
                step()
                check(rt.worldWorkMine(sid,meta[0],x-i,y)==3)
            }
            check(stock().contentEquals(intArrayOf(0,2,0,0,0,0)))
            fun reel(restored:Boolean):Int {
                val offer=page(3)
                check((offer[27] and (1 shl 25)!=0)==restored)
                use(offer,169)
                var ticks=0
                var line=page(3)
                while(line[27] and 1024==0) {
                    check(line[27] and 512!=0 && ticks<120)
                    check((line[27] and (1 shl 25)!=0)==restored)
                    step()
                    ticks++
                    line=page(3)
                }
                use(line,170)
                return ticks
            }
            val tide=TidehandJourney.verify(runner,checkNotNull(rt.worldEncode()))
            val dark=reel(false)
            check(dark==60 && stock().contentEquals(intArrayOf(0,1,0,0,1,0)))
            check(rt.worldPlace(sid,meta[0],socket,y-4,4)==0)
            check(stock()[4]==0)
            val saved=checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            check(rt.start())
            sid=rt.worldDecode(saved)
            check(sid>0 && saved.contentEquals(rt.worldEncode()))
            check(stock().contentEquals(intArrayOf(0,1,0,0,0,0)))
            check(page(HorizonWindow.PAGE)[2] and 8!=0)
            val lit=reel(true)
            check(lit==30 && stock().contentEquals(intArrayOf(0,0,0,0,1,0)))
            return "LANTERN_JNI_PASS seed=29 seen=$first x=$x arrival=$arrival dark=$dark lit=$lit lumen=1,0,1 cold=1\n$tide"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
