// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.UUID
import kotlin.math.*

/** Detached JNI journey using only the game's real world factory, commands
 * and save codec. No live slot, device input or render evidence is inferred. */
internal fun android.app.Instrumentation.verifyKilnJourney() {
    if(!BuildConfig.EIDOLITH_NATIVE)return
    val rt=EidolithNativeRuntime()
    try {
        check(rt.start())
        val id=0x0909090909090909L
        val start=checkNotNull(rt.createWatershed(42,UUID(id,id),1,1,null,unified=true))
        var sid=rt.worldDecode(start)
        val pose=DoubleArray(3)
        val meta=LongArray(3)
        val page=IntArray(28)
        val scratch=IntArray(28)
        val frame=IntArray(640)
        fun step(axis:Double=0.0,jump:Boolean=false) {
            check(rt.worldStepTick(axis,jump,pose,meta)>=0)
        }
        fun read(n:Int):IntArray {
            check(rt.waterRoad(sid,n,0,RootsPanel.QUERY,page)==0)
            return page
        }
        fun strike(x:Double,y:Double):Boolean {
            check(rt.waterRoad(sid,0,0,0x574c4431,page)==0)
            val d=hypot(x,y).coerceAtLeast(.001)
            val aim=((x*95/d).roundToInt() shl 16) or ((y*95/d).roundToInt() and 65535)
            return rt.waterRoad(sid,page[10],258,aim,scratch)==1
        }
        fun reopen() {
            val save=checkNotNull(rt.worldEncode())
            sid=rt.worldDecode(save)
            check(sid>0 && save.contentEquals(rt.worldEncode()))
        }
        val goal=-365
        val center=goal+.5
        check(sid>0 && rt.worldReadSnapshot(pose,IntArray(6),LongArray(16))>=0)
        var stuck=false
        for(i in 0 until 1200){
            val before=pose[0]
            if(abs(before-center)<.4)break
            step(-1.0,stuck)
            stuck=!stuck && abs(pose[0]-before)<.01
        }
        repeat(32){step()}
        fun phase()=checkNotNull(WayfirePage.decode(read(101))).sites.single { it.x==goal }.stage
        check(phase()==0 && strike(1.0,0.0) && phase()==1)
        for(i in 0 until 1200){
            val used=rt.readLeviathanFrame(frame)
            check(used in 8..640)
            val first=8+frame[1]*6+frame[2]*3
            check(first+frame[3]*4==used)
            var dx=0.0
            var dy=0.0
            var best=Double.MAX_VALUE
            for(n in first until used step 4) {
                val x=frame[n+1]/64.0-pose[0]
                val y=frame[n+2]/64.0-pose[1]
                val d=hypot(x,y)
                if(d<best){dx=x;dy=y;best=d}
            }
            if(best<3.1)strike(dx,dy)
            step(if(abs(dx)>1.6)sign(dx) else 0.0,dy < -1.55 && i%50==0)
            if(read(101)[1]==1)break
        }
        check(phase()==2 && read(101)[2]==35)
        reopen()
        check(phase()==2 && read(101)[2]==0)
        repeat(70){
            val dx=center-pose[0]
            step(if(abs(dx)>.12)sign(dx) else 0.0)
        }
        var event=0L
        for(depth in 0..4)for(dx in intArrayOf(-2,2,-3,3)){
            val x=goal+dx
            val y=checkNotNull(rt.worldElevation(x))+depth
            event++
            for(tick in 0 until 120) {
                step()
                if(rt.worldWorkMine(sid,event,x,y)!=2)break
            }
        }
        val before=read(102).copyOf()
        val quote=checkNotNull(WayfireKiln.read(before))
        val stone=quote.offers[1]
        check(quote.coins==35L && stone.verb==269)
        check(rt.waterRoad(sid,quote.revision,stone.verb,0,scratch)==1)
        check(rt.waterRoad(sid,quote.revision,stone.verb,0,scratch)==0)
        reopen()
        val final=read(102)
        check(final[10]==32 && final[13]==before[13]-6 && final[14]==before[14]+4)
        android.util.Log.i("Wayfire","KILN_JNI_PASS seed=42 column=-365 copper=32 stone=+4 earth=-6 reopen=2")
    } finally {
        runOnMainSync { rt.close() }
    }
}
