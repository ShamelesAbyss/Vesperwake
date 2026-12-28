// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** The Tiny 142 input tape uses three uphill jumps and a held pick.
 * No editor, supplied inventory or externally generated save. */
internal object TwinLampJourney {
    private const val WEIGHTS=1 shl 13
    private const val POWER=1 shl 11
    private const val RIDE=1 shl 12

    fun verify(runner:Instrumentation)=journey(runner,false)
    fun verifyReliquary(runner:Instrumentation,chapel:((ByteArray)->Unit)?=null)=journey(runner,true,chapel)

    private fun journey(runner:Instrumentation,reliquary:Boolean,chapel:((ByteArray)->Unit)?=null):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x2323232323232323L
            val start=checkNotNull(rt.forgeCreate(142,UUID(id,id),0,1,null,IntArray(24)))
            var sid=rt.worldDecode(start)
            check(sid>0L)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            val inv=IntArray(6)
            fun step(axis:Double=0.0,jump:Boolean=false){
                check(rt.worldStepTick(axis,jump,pose,meta)>=0)
            }
            fun read(page:Int)=IntArray(28).also{
                check(rt.waterRoad(sid,page,0,RootsPanel.QUERY,it)==0)
            }
            fun reopen(){
                val bytes=checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                sid=rt.worldDecode(bytes)
                check(sid>0L && bytes.contentEquals(rt.worldEncode()))
            }
            fun winding():Int{
                val page=read(HorizonWindow.PAGE)
                val flags=page[27]
                val mark=HorizonWindow().sample(sid,meta[0],pose[0].toInt(),meta[1],
                    read(SitePage.PAGE)[1],row=(pose[1]+.72).roundToInt()){
                    page.copyInto(it);true
                }.single { it.slot==1 }
                check(mark.counterweights==(flags and WEIGHTS!=0))
                check(mark.lift==(flags and POWER!=0) && mark.ascending==(flags and RIDE!=0))
                if(flags ushr 16!=0)check(mark.windingFloor==52)
                return flags and (WEIGHTS or POWER or RIDE)
            }
            fun mine(x:Int,y:Int){
                repeat(64){
                    step()
                    when(val result=rt.worldWorkMine(sid,meta[0],x,y)){
                        2 -> Unit
                        3 -> return
                        else -> error("Twin lamps cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Twin lamps cut did not finish")
            }
            fun survey(lamps:Int,lit:Boolean) {
                check(rt.worldReadSnapshot(pose,inv,meta)==0 && inv[4]==lamps)
                val sites=checkNotNull(SitePage().sample(sid,meta[0]){
                    read(SitePage.PAGE).copyInto(it);true
                })
                val here=checkNotNull(sites.current)
                check(here.code=='2' && here.x==301 && here.y==76)
                val mark=HorizonWindow().sample(sid,meta[0],301,meta[1],sites.mask) {
                    read(HorizonWindow.PAGE).copyInto(it);true
                }.single { it.slot==1 }
                check(mark.known && mark.restored==lit && mark.x==301 && mark.y==6)
                check(mark.account().contains(if(lit)"60 health" else "gold brackets"))
                val raw=ByteArray(50)
                check(rt.worldSampleViewport(299,73,5,5,raw,true)==25)
                check(raw[0].toInt()==4 && raw[4].toInt()==if(lit)4 else 0)
                for(i in 5 until 15)check(raw[i].toInt()==0)
            }
            repeat(30){step()}
            for(tick in 31..2318)step(1.0,tick==543 || tick==1353 || tick==1635)
            step(((301.5-pose[0])/.11).coerceIn(-1.0,1.0))
            check(abs(pose[0]-301.5)<.05 && meta[2] and 1L!=0L)
            val mouth=read(HorizonWindow.PAGE)
            check(mouth[6]==301 && mouth[7]==6 && mouth[24] and 2==0)
            check(read(SitePage.PAGE).slice(5..6)==listOf(0,0))
            for(y in 6..70) {
                if(y in 24..28 || y in 47..51)continue
                check((pose[1]+.72).roundToInt()==y)
                if(reliquary && y==52){
                    val room=read(HorizonWindow.PAGE)
                    check(room[27] ushr 16==16384+52 && room[24] and 2==0)
                    check(rt.worldReadSnapshot(pose,inv,meta)==0 && inv[3]>=2)
                    val stones=inv[3]
                    for(x in listOf(299,303)){
                        step()
                        check(rt.worldPlace(sid,meta[0],x,49,3)==0)
                    }
                    check(rt.worldReadSnapshot(pose,inv,meta)==0 && inv[3]==stones-2)
                    check(winding()==0) // No discovery or service until the third chamber.
                }
                mine(301,y)
                var waits=0
                while(meta[2] and 1L==0L || (pose[1]+.72).roundToInt()==y){
                    check(++waits<=120)
                    step()
                }
            }
            check(meta[0]==(if(reliquary)3772L else 3770L) && rt.worldReadSnapshot(pose,inv,meta)==0 && inv[4]==6)
            if(reliquary)check(winding()==WEIGHTS)
            for(x in listOf(299,303)){
                step()
                val sites=checkNotNull(SitePage().sample(sid,meta[0]){
                    read(SitePage.PAGE).copyInto(it);true
                })
                val flags=HorizonWindow().sample(sid,meta[0],301,meta[1],sites.mask){
                    read(HorizonWindow.PAGE).copyInto(it);true
                }
                val study=MasonFolio.recover(sites,flags).single { it.origin.code=='2' }
                val desk=checkNotNull(BuildWindow.read(::read))
                val missing=checkNotNull(study.lamps(desk))
                val quote=desk.preview(desk.plan(missing,299,73))
                check(quote.counts[4]==if(x==299)2 else 1)
                if(x==299)check(rt.worldPlace(sid,meta[0],x,73,4)==0)
                else {
                    val word=quote.words.single()
                    check(word==((4 shl 10) or desk.index(x,73)))
                    val out=IntArray(28)
                    check(rt.waterRoad(sid,desk.revision,BuildWindow.EDIT,word,out)==1)
                    check(rt.waterRoad(sid,desk.revision,BuildWindow.EDIT,word,out)==0)
                }
                survey(if(x==299)5 else 4,x==303)
                if(reliquary)check(winding()==(if(x==299)WEIGHTS else WEIGHTS or POWER))
            }
            val pendant=if(reliquary)read(Chandelier.PAGE) else null
            reopen() // includes the paid east socket
            survey(4,true)
            if(reliquary){
                val idle=WEIGHTS or POWER
                val driven=idle or RIDE
                val stock=inv.copyOf()
                val terrain=meta[1]
                check(winding()==idle && abs(pose[0]-301.5)<.05)
                val paid=checkNotNull(rt.worldEncode())
                // This restored ceiling is lit, with no exposed ore offer.
                // Reading it must leave the gesture replay's save untouched.
                val lit=read(Chandelier.PAGE)
                check(lit.contentEquals(pendant) && Chandelier.read(lit)!=null)
                check(lit.slice(1..6)==listOf(300,72,1,0,0,0) && lit[8]==1)
                check(paid.contentEquals(rt.worldEncode()))
                step(jump=true)
                repeat(12){step()}
                check(winding()==driven && abs(pose[2]+.30)<1e-6)
                // A second press brakes in air. Release, then press again to climb.
                step(jump=true)
                check(winding()==idle && pose[2]>=0.0 && meta[2] and 1L==0L)
                step()
                step(jump=true)
                check(winding()==driven)
                var ticks=0
                while(pose[1]+.72>mouth[7]){
                    check(++ticks<=260)
                    val before=pose[1]
                    step()
                    check(abs(before-pose[1]-.30)<1e-6)
                }
                repeat(10){step(1.0)}
                var waits=0
                while(meta[2] and 1L==0L){
                    check(++waits<=120)
                    step()
                }
                check(pose[0].toInt()==302 && (pose[1]+.72).roundToInt()==mouth[7] && winding()==idle)
                val x=pose[0]
                val y=pose[1]
                check(rt.worldReadSnapshot(pose,inv,meta)==0 && meta[1]==terrain && inv.contentEquals(stock))
                reopen()
                check(rt.worldReadSnapshot(pose,inv,meta)==0 && pose[0]==x && pose[1]==y)
                check(winding()==idle && inv.contentEquals(stock))
                val landed=checkNotNull(rt.worldEncode())
                // Repeat the very same tick sequence from the paid chapel.
                // Both axes and Jump edges must now come from actual contacts.
                for(wide in listOf(false,true)){
                    lateinit var tape:List<ReliquaryGestures.Input>
                    runner.runOnMainSync { tape=ReliquaryGestures.record(runner.targetContext,wide) }
                    val contacts=tape.iterator()
                    fun advance(n:Int=1){
                        val input=contacts.next()
                        repeat(n){step(input.axis,input.jump)}
                    }
                    sid=rt.worldDecode(paid)
                    check(sid>0L && paid.contentEquals(rt.worldEncode()))
                    survey(4,true)
                    advance()
                    advance(12)
                    check(winding()==driven && abs(pose[2]+.30)<1e-6)
                    advance()
                    check(winding()==idle && pose[2]>=0.0 && meta[2] and 1L==0L)
                    advance()
                    advance()
                    check(winding()==driven)
                    advance(ticks)
                    advance(10)
                    advance(waits)
                    check(!contacts.hasNext() && winding()==idle && meta[2] and 1L!=0L)
                    check(pose[0]==x && pose[1]==y && landed.contentEquals(rt.worldEncode())) {
                        "Touch replay diverged at ${meta[0]} wide=$wide"
                    }
                }
                chapel?.invoke(paid)
                return "CHN1_JNI_PASS seed=142 pendant=300,72 stage=1 variant=1 ore=0 reopen=1\n"+
                    "RELIQUARY_JNI_PASS seed=142 floors=52,76 stone=2 lamps=2 brake=1 resume=1 landing=302,6 cold=2\n"+
                    "RELIQUARY_CONTACT_PASS seed=142 compact=1 wide_mirrored=1 identical_saves=2"
            }
            mine(303,73)
            survey(5,false)
            return "TWIN_LAMPS_JNI_PASS seed=142 floor=76 lumen=6,5,4,4,5"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
