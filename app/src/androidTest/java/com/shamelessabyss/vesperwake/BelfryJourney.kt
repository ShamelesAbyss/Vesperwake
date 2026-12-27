// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Tiny 52 climbs five bells. Tiny 466 needs a second gust in open air.
 * The expedition lives entirely in disposable runtimes, never in a player slot. */
internal object BelfryJourney {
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
            fun reopen(expected:IntArray,owner:UUID=world){
                check(stock().contentEquals(expected))
                val sites=read(SitePage.PAGE)
                val bytes=checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                sid=rt.worldDecode(bytes)
                check(sid>0L && bytes.contentEquals(rt.worldEncode()))
                check(HeroOath.read(read(HeroOath.PAGE))==HeroOath(hero,owner,1))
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
            fun approach(x:Int){
                var stuck=0
                var walked=0
                while(abs(x+.5-pose[0])>=.01 || !grounded){
                    check(++walked<=650) { "No footing at Wind Bells" }
                    val old=pose[0]
                    step(((x+.5-old)/.11).coerceIn(-1.0,1.0),stuck>1 && grounded)
                    stuck=if(old==pose[0])stuck+1 else 0
                }
            }
            fun waitForKite(){
                var waits=0
                while(trail()[0]==62){
                    check(++waits<=240) { "Kite did not pass" }
                    step()
                }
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
            approach(ridge)
            check(read(SitePage.PAGE)[2]==7)
            waitForKite()

            // Checkpoints for this seed only. Steering always follows the next live quote.
            val columns=intArrayOf(20,17,25,13,26,15)
            val rows=intArrayOf(-7,-26,-54,-83,-111,-140)
            val ticks=longArrayOf(584,742,930,1121,1309,1479)
            for(tier in 0..4){
                val p=trail()
                check(meta[0]==ticks[tier] && p[3]==columns[tier] && p[4]==rows[tier]) {
                    "Missed belfry $tier at tick "+meta[0]
                }
                check(p[2]==1 && p[7]==0 && p[13]==1 && p[11] in 1..3)
                check(p[24]==if(tier<2)0 else tier)
                val expected=stock()
                check(expected[p[11]]>0)
                expected[p[11]]--
                use(p,63)
                check(rt.worldTile(p[3]-1,p[5])==p[11])
                reopen(expected)
                val paid=trail()
                check(paid[7]==1 && paid[13]==1 && paid[24]==tier)
                check(paid[20]==if(tier==0)0x534b02 else 0x534b03)
                check(read(HorizonWindow.PAGE)[2] and 64!=0)
                val x=paid[21]
                val y=paid[22]
                check(x==columns[tier+1] && y==rows[tier+1])
                use(paid,64)
                val side=x.compareTo(paid[3])
                var clear=false
                var flown=0
                do {
                    check(++flown<=260) { "No landing from belfry $tier" }
                    val h=pose[1]+.72-y
                    if(tier>0 && h>3.0){
                        val air=trail()
                        check(air[24]==tier && air[21]==x && air[22]==y)
                    }
                    // Cross on the final rise, staying outside the lip until clear.
                    clear=clear || h<=-2.0
                    val goal=when {
                        clear -> x
                        h>14.0 -> paid[3]
                        else -> x-side*3
                    }
                    step(((goal+.5-pose[0])/.11).coerceIn(-1.0,1.0))
                } while(!grounded)
                check(floor(pose[0]).toInt()==x && (pose[1]+.72).roundToInt()==y)
                check(meta[0]==ticks[tier+1] && rt.worldTile(x,y)==3 && stock().contentEquals(expected))
            }
            reopen(IntArray(6))
            val high=trail()
            check(high[0]==60 && high[10]==20 && high[24]==5 && !WaterRoad(high,sid).actionable)
            // A sixth brace must remain impossible even with a spare stone.
            cut(high[3]+2,high[4])
            check(stock()[3]==1)
            val summit=trail()
            check(summit[0]==60 && summit[24]==5)
            val saved=checkNotNull(rt.worldEncode())
            for(verb in 63..64)check(rt.waterRoad(sid,summit[1],verb,0,receipt)==0)
            check(saved.contentEquals(rt.worldEncode()))

            // Tiny Unified shelves fit in a single gust. This C4 belfry has
            // an 87-row gap and a genuine airborne Catch on the same button.
            val other=UUID(0x0909090909090909L,0x0909090909090909L)
            val fresh=checkNotNull(rt.createWatershed(466,other,0,1,hero,overdrive=true))
            sid=rt.worldDecode(fresh)
            check(sid>0 && HeroOath.read(read(HeroOath.PAGE))==HeroOath(hero,other,1))
            repeat(30){step()}
            check(meta[0]==30L && stock().all { it==0 } && floor(pose[0]).toInt()==-138)
            cut(-137,-6)
            check(stock().contentEquals(intArrayOf(0,0,0,1,0,0)))
            approach(-179)
            waitForKite()
            val base=trail()
            check(base[3]==-179 && base[4]==-3 && base[7]==0 && base[11]==3)
            use(base,63)
            val vane=trail()
            check(vane[7]==1 && vane[13]==1 && stock().all { it==0 })
            check(vane[20]==0x534b02 && vane[21]==-185 && vane[22]==-90 && vane[23]==180)
            use(vane,64)
            repeat(vane[23]){step()}

            // Keep simulating during each press and submit the down packet
            // on release, as the touch listener does. The offer stays lit.
            val expired=trail()
            check(!grounded && expired[0]==64 && expired[9]<-2)
            repeat(16){step()}
            val still=trail()
            check(still[0]==64 && still[3]==vane[3] && still[9]!=expired[9])
            check(rt.waterRoad(sid,expired[1],64,0,receipt)==0 && receipt.contentEquals(still))
            repeat(8){step()}
            val down=trail()
            check(WaterRoad(down,sid).prompt()=="Catch updraft")
            repeat(6){step()}
            val up=trail()
            check(!grounded && up[0]==64 && up[3]==vane[3] && up[9]!=down[9] && up[1]!=down[1])
            check(up[23]!=down[23] && up[23] in 1..180)
            use(down,64)
            repeat(up[23]-1){step()}
            check(trail()[0]==69)
            step()
            check(trail()[0]!=69)
            var crossed=0
            while(!grounded){
                check(++crossed<=120) { "Missed C4 shelf after Catch" }
                step(((vane[21]+.5-pose[0])/.11).coerceIn(-1.0,1.0))
            }
            check(meta[0]==992L && floor(pose[0]).toInt()==vane[21] && (pose[1]+.72).roundToInt()==vane[22])
            reopen(IntArray(6),other)
            val ledge=trail()
            check(ledge[20]==0x534b03 && ledge[3]==vane[21] && ledge[4]==vane[22] && ledge[9]==0)
            check(rt.worldTile(ledge[3],ledge[4])==3 && rt.worldTile(base[3]-1,base[5])==3)
            check(rt.waterRoad(sid,down[1],64,0,receipt)==0 && receipt.contentEquals(ledge))
            return "BELFRY_JNI_PASS seed=52 braces=5 relays=3 cold=6 summit=15,-140 tick=1479\n"+
                "AIR_CATCH_JNI_PASS seed=466 stale=16 tap=6 cold=1 ledge=-185,-90 tick="+meta[0]
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
