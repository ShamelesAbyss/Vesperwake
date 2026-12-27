// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** The Tiny 142 input tape uses three uphill jumps and a held pick.
 * No editor, supplied inventory or externally generated save. */
internal object TwinLampJourney {
    fun verify(runner:Instrumentation):String {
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
                mine(301,y)
                var waits=0
                while(meta[2] and 1L==0L || (pose[1]+.72).roundToInt()==y){
                    check(++waits<=120)
                    step()
                }
            }
            check(meta[0]==3770L && rt.worldReadSnapshot(pose,inv,meta)==0 && inv[4]==6)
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
            }
            val bytes=checkNotNull(rt.worldEncode()) // includes the paid east socket
            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            check(rt.start())
            sid=rt.worldDecode(bytes)
            check(sid>0L && bytes.contentEquals(rt.worldEncode()))
            survey(4,true)
            mine(303,73)
            survey(5,false)
            return "TWIN_LAMPS_JNI_PASS seed=142 floor=76 lumen=6,5,4,4,5"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
