// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs

/** Start with empty hands. The first tree pays for light at a second tree. */
internal object HighboughJourney {
    fun verify(runner:Instrumentation):String =
        walkFromLanding(runner,21)+"\n"+walkFromLanding(runner,-55)

    fun nightjar(runner:Instrumentation,afterStrike:((ByteArray)->Unit)?=null,roost:(ByteArray)->Unit):String =
        walkFromLanding(runner,21,roost,afterStrike)

    fun nightjarAndKiln(runner:Instrumentation,afterStrike:(ByteArray)->Unit,
                        hearth:(ByteArray)->Unit,roost:(ByteArray)->Unit):String =
        walkFromLanding(runner,21,roost,afterStrike,hearth)

    // Also replayed by a separate instrumentation process. This native
    // snapshot lives outside the active world library on the River guest.
    fun restoreSwoop(runner:Instrumentation,bytes:ByteArray):String {
        val rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val sid=rt.worldDecode(bytes)
            check(sid>0 && bytes.contentEquals(rt.worldEncode()))
            val pose=DoubleArray(3)
            val stock=IntArray(6)
            val meta=LongArray(4)
            fun page(n:Int)=IntArray(28).also { check(rt.waterRoad(sid,n,0,RootsPanel.QUERY,it)==0) }
            check(rt.worldReadSnapshot(pose,stock,meta)==0 && stock.all { it==0 })
            check(meta[2] and 1L==0L && pose[0] in -48.0..-44.0)
            check(page(1)[8]==23 && page(5)[21]==1)
            val bird=page(Nightjar.PAGE)
            check(Nightjar.read(bird)?.action==1 && bird[11]==0 && bird[16]==0)
            check(rt.worldStepTick(0.0,true,pose,meta)>=0)
            check(Nightjar.read(page(Nightjar.PAGE))?.action==2)
            check(rt.waterRoad(sid,meta[0].toInt(),264,1,IntArray(28))==1)
            check(rt.worldStepTick(0.0,false,pose,meta)>=0)
            val folded=page(Nightjar.PAGE)
            check(folded[11]==0 && Nightjar.read(folded)?.action!=2)
            return "SWOOP_REOPEN_PASS seed=21 spear=1 timber=23 glide=1 free_dive=0"
        } finally { runner.runOnMainSync { rt.close() } }
    }

    private fun walkFromLanding(runner:Instrumentation,seed:Long,roost:((ByteArray)->Unit)?=null,
                                afterStrike:((ByteArray)->Unit)?=null,
                                onHearth:((ByteArray)->Unit)?=null):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=if(roost!=null)0x2121212121212121L else 0x2323232323232323L
            var sid=rt.worldDecode(checkNotNull(rt.forgeCreate(seed,UUID(id,id),0,1,null,IntArray(24))))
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
                error("No path to $x from ${pose.contentToString()}, flags ${meta.contentToString()}")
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
            val first=if(seed==21L)41 else -37
            walk(first)
            fell(first)
            val landing=page()
            accept(125)
            check(RootsPanel.logReceipt(landing,page())?.endsWith("+1 seed")==true)
            walk(if(seed==21L)45 else -41)
            accept(163,3)
            accept(164,3)
            if(seed== -55L) {
                fun link(expected:Boolean) {
                    val sites=page(HorizonWindow.PAGE)
                    check(sites[24] and 264==264 && (sites[27] and 512!=0)==expected)
                    check((sites[27] and 1024!=0)==expected)
                }
                fun mine(x:Int,hits:Int) {
                    repeat(hits){ index ->
                        step()
                        val result=rt.worldWorkMine(sid,meta[0],x,2)
                        check(result==(if(index==hits-1)3 else 2)) { "Road mine $x $index $result" }
                    }
                }
                accept(164,3)
                accept(165,3)
                check(page(3)[11]==10)
                walk(15)
                check(rt.worldPlace(sid,meta[0],13,2,4)==0)
                fun board(x:Int) {
                    val quote=checkNotNull(BuildWindow.read(::page))
                    val op=(BuildWindow.PLATFORM shl 10) or quote.index(x,6)
                    check(quote.preview(listOf(op)).words.single()==op)
                    check(rt.waterRoad(sid,quote.revision,BuildWindow.EDIT,op,reply)==1)
                    check(rt.waterRoad(sid,quote.revision,BuildWindow.EDIT,op,reply)==0)
                }
                check(page()[8]==9)
                for(x in 16..18)board(x)
                walk(18)
                for(x in 19..21)board(x)
                check(page()[8]==3)
                walk(25)
                link(false)
                check(rt.worldPlace(sid,meta[0],27,2,4)==0)
                link(true)
                walk(19)
                link(true)
                reopen()
                link(true)
                walk(15)
                link(true)
                walk(25)
                link(true)
                step()
                check(rt.worldPlace(sid,meta[0],24,2,2)==0)
                link(false)
                reopen()
                check(page(HorizonWindow.PAGE)[2] and 264==264)
                mine(24,5)
                link(true)
                reopen()
                mine(27,22)
                link(false)
                val tiles=IntArray(6)
                check(rt.worldReadSnapshot(pose,tiles,meta)==0 && tiles[2]==2 && tiles[4]==1)
                return "PRISMWAY_JNI_PASS seed=-55 banks=15,25 shade=24 occluded=1 relit=1 refund=1 cold=3 boards=6 guard=1"
            }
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
            check(page(Nightjar.PAGE).all { it==0 })
            accept(126)
            reopen()
            val planted=page()
            check(planted[25]==2 && planted[8]==24 && planted[15]==-19 && planted[17]==1)
            val perched=page(Nightjar.PAGE)
            check(checkNotNull(Nightjar.read(perched)).action==0)
            check(perched[1] in 2..3 && perched[2]==-1248 && perched[3]==-832)
            walk(-22)
            val orchard=checkNotNull(rt.worldEncode())
            roost?.invoke(orchard)
            repeat(15) { step(0.0,true) }
            step()
            check(checkNotNull(Nightjar.read(page(Nightjar.PAGE))).action==1)
            repeat(19) { step(0.0,it==0) }
            check(checkNotNull(Nightjar.read(page(Nightjar.PAGE))).action==2)
            check(meta[2] and 1L==0L && pose[1] < -11.12)
            reopen()
            check(checkNotNull(Nightjar.read(page(Nightjar.PAGE))).action==1)
            step(0.0,true)
            val x=pose[0]
            step(-1.0)
            check(pose[0]<x && page(Nightjar.PAGE)[4]==-1)
            step(1.0,true)
            check(checkNotNull(Nightjar.read(page(Nightjar.PAGE))).action==1)
            repeat(35){ step() }
            check(meta[2] and 1L!=0L && page()[25]==2 && page()[8]==24)
            // Like hike::walk in Rust, cut a foothold only on a face a jump cannot clear.
            fun hikeWest(target:Int) {
                val stock=IntArray(6)
                fun solid(col:Int,row:Int):Boolean {
                    val cell=ByteArray(2)
                    check(rt.worldSampleViewport(col,row,1,1,cell,true)==1)
                    return (cell[0].toInt() and 7) in 1..3
                }
                fun cut(col:Int,row:Int):Boolean {
                    repeat(64) {
                        step()
                        when(val result=rt.worldWorkMine(sid,meta[0],col,row)) {
                            2 -> Unit
                            3 -> return true
                            0 -> if(it==0)return false else error("Pick interrupted")
                            else -> error("Foothold pick $col,$row returned $result")
                        }
                    }
                    error("Foothold pick did not finish")
                }
                fun settle() {
                    repeat(120){ if(meta[2] and 1L!=0L)return;step() }
                    error("No footing")
                }
                var stuck=0
                repeat(3000) {
                    val before=pose[0]
                    val d=target+.5-before
                    if(abs(d)<.05){ settle();return }
                    step((d/.11).coerceIn(-1.0,1.0),stuck==1 && meta[2] and 1L!=0L)
                    if(meta[2] and 1L==0L)return@repeat
                    stuck=if(before==pose[0])stuck+1 else 0
                    if(stuck==4) {
                        val col=kotlin.math.floor(pose[0]).toInt()
                        val floor=kotlin.math.round(pose[1]+.72).toInt()
                        for(row in intArrayOf(floor-3,floor-4))if(solid(col,row))check(cut(col,row))
                        check(rt.worldReadSnapshot(pose,stock,meta)==0)
                        if((1..3).all{ stock[it]==0 }) {
                            // An exposed vein can still be too hard for this pick.
                            check(intArrayOf(3,2,1,4).any { solid(col-1,floor-it) && cut(col-1,floor-it) })
                            check(rt.worldReadSnapshot(pose,stock,meta)==0)
                        }
                        val block=(3 downTo 1).first { stock[it]>0 }
                        step()
                        step(0.0,true)
                        var ticks=0
                        while(pose[1]+.72>=floor-2 && ticks++<15)step()
                        check(rt.worldPlace(sid,meta[0],col,floor-2,block)==0)
                        settle()
                        check(abs(pose[1]+.72-floor+2)<.085)
                        stuck=0
                    }
                }
                error("West cliff at ${pose.contentToString()}")
            }
            hikeWest(-64)
            val wind=page(Nightjar.PAGE)
            check(checkNotNull(Nightjar.read(wind)).action==0)
            check(wind[1]==5 && wind[7]==-64 && wind[8]==-16 && wind[9]==-1 && wind[10]==0)
            step(0.0,true)
            repeat(10){ step() }
            step(0.0,true)
            check(page(Nightjar.PAGE)[10]==1)
            val cloudbreak=checkNotNull(rt.worldEncode())
            var lift=0
            while(pose[1]+.72>=-20.12 && lift<80){ step();lift++ }
            check(pose[1]+.72 < -20.12)
            check(checkNotNull(Nightjar.read(page(Nightjar.PAGE))).ledge == -1)
            repeat(10){ step(-1.0) }
            repeat(90){ step() }
            check(meta[2] and 1L!=0L && pose[0] in -65.0..-64.0 && abs(pose[1]+.72+20)<.085)
            reopen()
            check(page()[25]==2 && page()[8]==24)
            // Fork the earned Moonfir save. The spear must be paid for on
            // this road. Neither the player nor the hunter is repositioned.
            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            check(rt.start())
            sid=rt.worldDecode(orchard)
            val stock=IntArray(6)
            check(sid>0 && rt.worldReadSnapshot(pose,stock,meta)==0 && stock.all { it==0 })
            walk(-51)
            var mined=false
            for(hit in 1..64) {
                step()
                val outcome=rt.worldWorkMine(sid,meta[0],-51,-14)
                if(outcome==3){mined=true;break}
                check(outcome==2)
            }
            check(mined && rt.worldReadSnapshot(pose,stock,meta)==0 && stock[3]==1)
            check(page(5)[21]==0)
            accept(212,5)
            check(rt.worldReadSnapshot(pose,stock,meta)==0 && stock[3]==0)
            accept(213,5)
            check(page()[8]==23 && page(5)[21]==1)
            for(col in -50..-48)walk(col)
            reopen()
            fun strike(aim:Int):Boolean {
                val wild=IntArray(28)
                check(rt.waterRoad(sid,0,0,0x574c4431,wild)==0)
                check(wild[0]==0x574c4431)
                val code=rt.waterRoad(sid,wild[10],258,aim,reply)
                check(code in 0..1)
                return code==1
            }
            var species=0
            var hp=0
            fun leadState():Int {
                val frame=IntArray(640)
                val used=rt.readLeviathanFrame(frame)
                val lead=8+frame[1]*6+frame[2]*3
                check(used in 12..640 && frame[3]>0 && used==lead+frame[3]*4)
                check(frame[0]==0x4c455631)
                val current=frame[lead] and 65535
                if(species==0) {
                    species=current
                    hp=frame[lead+3]
                    check(hp>0 && species>0)
                } else check(current==species && frame[lead+3] in 1 until hp)
                return frame[lead] ushr 16
            }
            check(strike(65536-95))
            repeat(19){ step(if(it<12)1.0 else 0.0,it==0 || it==17) }
            check(rt.waterRoad(sid,meta[0].toInt(),264,1,reply)==1)
            step()
            val opening=page(Nightjar.PAGE)
            check(opening[11]==1 && leadState()==7 && opening[16] and 1==1 && opening[17] in 1..18)
            val aim=(94 shl 16) or 12
            check(strike(aim))
            check(leadState()==9 && page(Nightjar.PAGE)[11]==2 && !strike(aim))
            check(rt.worldReadSnapshot(pose,stock,meta)==0 && stock.all { it==0 })
            afterStrike?.invoke(checkNotNull(rt.worldEncode()))
            reopen()
            check(page(5)[21]==1 && page(Nightjar.PAGE)[11]==0)
            // Make a second road from the same earned roost. The lift is
            // entirely ordinary edited terrain, including after reopening.
            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            check(rt.start())
            sid=rt.worldDecode(orchard)
            check(sid>0 && rt.worldReadSnapshot(pose,stock,meta)==0 && stock.all { it==0 })
            walk(45)
            for(verb in intArrayOf(163,164,165,165,165,165))accept(verb,3)
            check(rt.worldCraft(0,4))
            check(rt.worldReadSnapshot(pose,stock,meta)==0 && stock[3]==4 && stock[4]==1)
            walk(36)
            step()
            check(rt.worldPlace(sid,meta[0],37,-3,4)==0)
            walk(37)
            for(row in -3 downTo -6) {
                check(page(Nightjar.PAGE)[20]==0)
                step()
                check(rt.worldPlace(sid,meta[0],38,row,3)==0)
            }
            check(rt.worldReadSnapshot(pose,stock,meta)==0 && stock.all { it==0 })
            reopen()
            val hearth=page(Nightjar.PAGE)
            check(hearth[20]==1 && hearth[7]==37 && hearth[8]==-3 && hearth[9]==1 && Nightjar.read(hearth)!=null)
            onHearth?.invoke(checkNotNull(rt.worldEncode()))
            step(0.0,true)
            repeat(10){ step() }
            step(0.0,true)
            check(page(Nightjar.PAGE)[10]==1)
            val kilnwing=checkNotNull(rt.worldEncode())
            for(tick in 1..80) { if(page(Nightjar.PAGE)[19]==1)break;step() }
            check(Nightjar.read(page(Nightjar.PAGE))?.ledge==1)
            repeat(10){ step(1.0) }
            repeat(90){ step() }
            check(meta[2] and 1L!=0L && pose[0] in 38.0..39.0 && abs(pose[1]+.72+6)<.085)
            reopen()
            check(rt.worldReadSnapshot(pose,stock,meta)==0 && stock.all { it==0 } && page()[8]==23)
            // Return to each paid updraft only after the original landings
            // and all saved checkpoints have been independently confirmed.
            fun ride(bytes:ByteArray,side:Int) {
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                KestrelJourney.ride(rt,bytes,side)
            }
            ride(cloudbreak,-1)
            ride(kilnwing,1)
            return "KESTREL_JNI_PASS seed=21 natural=west built=east cold=2 fold=2 redeploy=2\n"+
                "KILNWING_JNI_PASS seed=21 lumen=1 stone=4 foot=37,-3 ledge=38,-6 cold=2\n"+
                "SWOOP_JNI_PASS seed=21 stone=1 timber=1 warning=7 recovery=9 replay=0 cold=2\n"+
                "CLOUDBREAK_JNI_PASS seed=21 foot=-64,-16 ledge=-65,-20 cold=1\n"+
                "HIGHBOUGH_JNI_PASS seed=21 center=-22 fir=-19 seeds=1,3,2 timber=13,24 cold=2\n"+
                "NIGHTJAR_JNI_PASS seed=21 held=1 glide=1 reopen=1 steer=west fold=1 landing=1"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
