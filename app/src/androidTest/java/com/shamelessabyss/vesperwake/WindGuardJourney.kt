// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Tiny 52. Pay only when the hero is clear of the west socket.
 * The expedition lives entirely in disposable runtimes, never in a player slot. */
internal object WindGuardJourney {
    fun verify(runner:Instrumentation):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x4949494949494949L
            val key=0x2d2d2d2d2d2d2d2dL
            val world=UUID(id,id)
            val hero=UUID(key,key)
            val start=checkNotNull(rt.forgeCreate(52,world,0,1,hero,IntArray(24)))
            var sid=rt.worldDecode(start)
            check(sid>0L)
            val pose=DoubleArray(3)
            val meta=LongArray(3)
            val snapshot=LongArray(4)
            val receipt=IntArray(28)
            var grounded=false
            fun step(axis:Double=0.0,jump:Boolean=false){
                val flags=rt.worldStepTick(axis,jump,pose,meta)
                check(flags>=0)
                grounded=flags and 1!=0
            }
            fun read(page:Int)=IntArray(28).also {
                check(rt.waterRoad(sid,page,0,RootsPanel.QUERY,it)==0)
            }
            fun trail()=IntArray(28).also {
                check(rt.waterRoad(sid,0,0,0,it)==0 && it[27]==0x54524c31)
            }
            fun stock()=IntArray(6).also {
                check(rt.worldReadSnapshot(pose,it,snapshot)==0 && snapshot[0]==meta[0])
            }
            fun reopen(expected:IntArray){
                check(stock().contentEquals(expected))
                val sites=read(SitePage.PAGE)
                val bytes=checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                sid=rt.worldDecode(bytes)
                check(sid>0L && bytes.contentEquals(rt.worldEncode()))
                check(HeroOath.read(read(HeroOath.PAGE))==HeroOath(hero,world,1))
                check(sites.contentEquals(read(SitePage.PAGE)) && stock().contentEquals(expected))
            }
            fun cut(x:Int,y:Int){
                repeat(64){
                    step()
                    when(val result=rt.worldWorkMine(sid,meta[0],x,y)){
                        2 -> Unit
                        3 -> {
                            check(rt.worldTile(x,y)==0)
                            return
                        }
                        else -> error("Belfry cut $x,$y returned $result")
                    }
                }
                error("Belfry cut stalled at $x,$y")
            }
            fun use(p:IntArray,verb:Int){
                val road=WaterRoad(p,sid)
                check(road.actionable && road.verb==verb)
                check(rt.waterRoad(sid+1,road.revision,verb,0,receipt)==-1)
                check(rt.waterRoad(sid,road.revision xor 1,verb,0,receipt)==0)
                check(rt.waterRoad(sid,road.revision,verb,0,receipt)==1)
                check(rt.waterRoad(sid,road.revision,verb,0,receipt)==0)
            }

            check(HeroOath.read(read(HeroOath.PAGE))==HeroOath(hero,world,1))
            check(stock().all { it==0 })
            repeat(30){step()}
            check(floor(pose[0]).toInt()==-25 && (pose[1]+.72).roundToInt()==-3)
            val sight=read(HorizonWindow.PAGE)
            val ridge=sight[16]
            check(sight[1] and 64!=0 && sight[24] and 64==0 && ridge==20)
            // Leave the standing tile and the eastern approach intact.
            for(i in 0..4)cut(-26-i%3,-3+i/3)
            check(stock().contentEquals(intArrayOf(0,3,2,0,0,0)))
            var stuck=0
            var walked=0
            while(abs(ridge+.5-pose[0])>=.01 || !grounded){
                check(++walked<=650) { "No footing at Wind Bells" }
                val old=pose[0]
                step(((ridge+.5-old)/.11).coerceIn(-1.0,1.0),stuck>1 && grounded)
                stuck=if(old==pose[0])stuck+1 else 0
            }
            check(read(HorizonWindow.PAGE)[24] and 64!=0)
            var waits=0
            while(trail()[0]==62){
                check(++waits<=240) { "Kite did not pass" }
                step()
            }

            val center=trail()
            check(center[0]==63 && center[3]==20 && center[4]==-7)
            val before=stock()
            // A partial left nudge leaves the hero inside the old interaction
            // radius. A solid west brace would make the next save unreadable.
            for(axis in doubleArrayOf(-1.0,-1.0,-.4))step(axis)
            check(pose[0]-ridge in 0.20..0.27 && grounded)
            val edge=trail()
            check(edge[0]==60 && !WaterRoad(edge,sid).actionable)
            val bytes=checkNotNull(rt.worldEncode())
            for(token in intArrayOf(center[1],edge[1])) {
                check(rt.waterRoad(sid,token,63,0,receipt)==0)
            }
            check(bytes.contentEquals(rt.worldEncode()) && rt.worldTile(ridge-1,edge[5])==0)
            reopen(before)
            step(1.0)
            val paid=trail()
            check(paid[0]==63 && paid[11] in 1..3)
            use(paid,63)
            before[paid[11]]--
            reopen(before)
            check(trail()[7]==1 && rt.worldTile(ridge-1,paid[5])==paid[11])
            return "WIND_GUARD_JNI_PASS seed=52 denied=2 paid=1 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
