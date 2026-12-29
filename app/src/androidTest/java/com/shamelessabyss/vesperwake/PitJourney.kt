// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.io.DataInputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tiny 142 from an empty landing. Read the same quote as the Build desk.
 * Recreate the runtime before cutting copper, without touching a user slot. */
internal object PitJourney {
    fun verify(runner:Instrumentation):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x2323232323232323L
            var sid=rt.worldDecode(checkNotNull(rt.forgeCreate(142,UUID(id,id),0,1,null,IntArray(24))))
            check(sid>0L)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            fun step(axis:Double=0.0) { check(rt.worldStepTick(axis,false,pose,meta)>=0) }
            fun read(page:Int)=IntArray(28).also {
                check(rt.waterRoad(sid,page,0,RootsPanel.QUERY,it)==0)
            }
            fun grove(verb:Int) {
                check(rt.waterRoad(sid,read(1)[1],verb,0,IntArray(28))==1)
            }
            fun walk(x:Int) {
                repeat(160) {
                    val d=x+.5-pose[0]
                    if(abs(d)<.01 && meta[2] and 1L!=0L)return
                    step((d/.11).coerceIn(-1.0,1.0))
                }
                error("Could not walk to $x")
            }
            // Drive the production presentation from the restored Tiny 142
            // room. No manufactured wall, vein, light, or survey flags.
            val listener=HorizonSound()
            val stroke=HoistStroke()
            var loads=0
            var sounds=0
            fun capstan(n:Int,proof:IntArray) {
                val tick=meta[0]
                val panel=read(96)
                val back=IntArray(112)
                for(i in 0..3)read(70+i).copyInto(back,i*28)
                val survey=checkNotNull(SitePage().sample(sid,tick){read(98).copyInto(it);true})
                val lip=HorizonWindow().sample(sid,tick,42,meta[1],survey.mask){read(119).copyInto(it);true}
                val roots=RootsPanel(0,read(1),IntArray(0),back,horizon=panel[6],guarding=panel[17])
                val trail=IntArray(28)
                val wildlife=IntArray(28)
                check(rt.waterRoad(sid,0,0,0,trail)==0)
                check(rt.waterRoad(sid,0,0,0x574c4431,wildlife)==0)
                val road=WaterRoad(trail,sid,wildlife,roots,sites=survey,landmarks=lip)
                stroke.record(sid,tick,proof)
                val work=stroke.current(road,tick,38,16)
                val field=ByteArray(442)
                check(rt.worldSampleViewport(34,10,17,13,field,geological=true)==221)
                val terrain=IntArray(221){field[it].toInt() and 7}
                val light=pitLight(34,10,terrain,pose[0],pose[1])
                val b=LumenQuadBatch(LumenQuadBatch.ENCOUNTER_RESERVE+1024,64)
                b.holdForLater(LumenQuadBatch.ENCOUNTER_RESERVE)
                b.artReady=true
                val drum=PitHoist.draw(b,road,terrain,field,light,34,10,17,pose[0],pose[1],0f,0f,32f,tick,8192,work)
                if(n==1)check(listener.approach(road,tick-1,pose[0],pose[1],null)==null)
                val sound=listener.approach(road,tick,pose[0],pose[1],null,drum=drum)
                check(work==(if(n==8)0 else -2*n) && drum==work.compareTo(0))
                check(b.count==32 && b.dropped==0 && (sound!=null)==(n==1))
                if(drum!=0)loads++
                if(sound!=null){check(sound.dx<0f);sounds++}
            }
            fun cut(x:Int,y:Int,ticks:Int) {
                for(n in 1..ticks) {
                    step()
                    check(rt.worldWorkMine(sid,meta[0],x,y)==if(n==ticks)3 else 2)
                    val proof=read(121)
                    if(ticks==8)capstan(n,proof)
                    if(n==ticks)check(proof.all { it==0 })
                    else check(proof[0]==0x4d494e31 && proof[1]==x && proof[2]==y &&
                        proof[3]==3 && proof[4]==(if(ticks==8)2*n else n) &&
                        proof[5]==(if(ticks==8)1 else 0))
                }
            }
            repeat(30){step()}
            for(verb in 120..123)grove(verb)
            walk(48)
            repeat(5){grove(124);repeat(15){step()}}
            repeat(30){step()}
            grove(125)
            walk(42)
            for(y in 2..13) {
                check((pose[1]+.72).roundToInt()==y)
                cut(42,y,15)
                // meta belongs to the tick *before* workMine removed the footing.
                // Step until we stand on a different block, including the last
                // fall through the hollow. Only Rust can reveal the chamber.
                var waits=0
                while(meta[2] and 1L==0L || (pose[1]+.72).roundToInt()==y) {
                    check(++waits<=120) { "No landing after mining row $y at tick ${meta[0]}" }
                    step()
                }
            }
            check((pose[1]+.72).roundToInt()==17 && meta[2] and 1L!=0L)
            val sites=checkNotNull(SitePage().sample(sid,meta[0]){read(SitePage.PAGE).copyInto(it);true})
            val here=checkNotNull(sites.current)
            check(here.code=='8' && here.x==42 && here.y==17)
            fun marks()=HorizonWindow().sample(sid,meta[0],42,meta[1],sites.mask) {
                read(HorizonWindow.PAGE).copyInto(it);true
            }
            fun desk()=checkNotNull(BuildWindow.read(::read))
            val plan=MasonFolio.recover(sites,marks()).single { it.origin.code=='8' }
            val first=desk()
            check(first.stock[3]==12 && first.stock[6]==12)
            val quarry=checkNotNull(rt.worldEncode())
            for(n in 6 downTo 1) {
                val page=desk()
                val parts=checkNotNull(plan.hoist(page))
                val quote=page.preview(page.plan(parts,40,14))
                check(quote.words.size==n && quote.counts.contentEquals(parts.cost()))
                val word=quote.words.first()
                val out=IntArray(28)
                check(rt.waterRoad(sid,page.revision,BuildWindow.EDIT,word,out)==1)
                check(rt.waterRoad(sid,page.revision,BuildWindow.EDIT,word,out)==0)
                check(marks().single { it.slot==7 }.restored==(n==1))
            }
            val bytes=checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            check(rt.start())
            sid=rt.worldDecode(bytes)
            check(sid>0L && bytes.contentEquals(rt.worldEncode()))
            val back=desk()
            check(back.stock[3]==10 && back.stock[6]==8 && plan.hoist(back)==null)
            check(marks().single { it.slot==7 }.restored)
            check(rt.worldCraft(2,1))
            cut(38,16,8)
            val ore=IntArray(4)
            check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(1,0,1,0)))
            // A stone placed over the paid deposit must leave the ore
            // exhausted when Rust removes the now-redundant terrain edit.
            val binding=checkNotNull(HeroIdentity.binding(DataInputStream(bytes.inputStream())))
            walk(39)
            fun stone():Int {
                val stock=IntArray(6)
                check(rt.worldReadSnapshot(pose,stock,meta)==0)
                return stock[3]
            }
            val stock=stone()
            val mined=checkNotNull(rt.worldEncode())
            var latest=byteArrayOf()
            repeat(2){
                step()
                check(rt.worldPlace(sid,meta[0],38,16,3)==0)
                check(stone()==stock-1)
                val restored=checkNotNull(rt.worldEncode())
                latest=restored
                check(restored.sliceArray(42..45).contentEquals(byteArrayOf(0,0,0,6)))
                check(HeroIdentity.binding(DataInputStream(restored.inputStream()))==binding)
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                sid=rt.worldDecode(restored)
                check(sid>0L && restored.contentEquals(rt.worldEncode()) && stone()==stock-1)
                // Ordinary stone has neither ore nor an eight-strike hoist bonus.
                cut(38,16,15)
                check(stone()==stock)
                check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(1,0,1,0)))
            }
            VeinRecoveryJourney.verify(runner,rt,mined,latest)
            check(loads==7 && sounds==1)
            val anvil=AnvilJourney.verify(rt,quarry,runner)
            val snare=SnareJourney.verify(rt,quarry,runner)
            return "CAPSTAN_JNI_PASS seed=142 west=$loads sound_cues=$sounds pair=32\n"+
                "PIT_JNI_PASS seed=142 floor=17 timber=12,8 stone=12,10 ticks=8 copper=1 cold=1\n"+
                "VEIN_JNI_PASS two_refills=2 copper=1 stone_return=2 hero=bound cold=2\n"+
                "VEIN_RECOVERY_JNI_PASS seed=142 read_only=1 consent=1 files_unchanged=2\n"+anvil+"\n"+snare
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
