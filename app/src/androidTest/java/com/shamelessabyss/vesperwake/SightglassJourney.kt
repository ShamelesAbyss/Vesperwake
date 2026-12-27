// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tiny 51 earns its earth and bait, binds the submerged pearl and returns
 * to the surveyed bank. Both cold loads use disposable in-memory worlds. */
internal object SightglassJourney {
    private const val SALVAGE=1 shl 5
    private const val LATE=1 shl 19
    private const val DARK=1 shl 20

    fun verify(runner:Instrumentation):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x2323232323232323L
            val start=checkNotNull(rt.forgeCreate(51,UUID(id,id),0,1,null,IntArray(24)))
            var sid=rt.worldDecode(start)
            check(sid>0)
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
            fun page(n:Int)=IntArray(28).also {
                check(rt.waterRoad(sid,n,0,RootsPanel.QUERY,it)==0)
            }
            fun trail()=IntArray(28).also {
                check(rt.waterRoad(sid,0,0,0,it)==0 && it[27]==0x54524c31 && it[2]==3)
            }
            fun stock(moss:Int,earth:Int,lumen:Int,copper:Int){
                val held=IntArray(6)
                check(rt.worldReadSnapshot(pose,held,snapshot)==0 && snapshot[0]==meta[0])
                check(held.contentEquals(intArrayOf(0,moss,earth,0,lumen,0)))
                // The copper is ore on the matching Market detail, not purse money.
                val market=page(3)
                val detail=page(113)
                checkNotNull(MarketBook.read(market,detail))
                check(detail[5]==lumen && detail[6]==earth && detail[7]==moss && detail[8]==copper)
            }
            fun reopen(){
                val sites=page(SitePage.PAGE)
                val landmarks=page(HorizonWindow.PAGE)
                val bytes=checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                sid=rt.worldDecode(bytes)
                check(sid>0 && bytes.contentEquals(rt.worldEncode()))
                check(sites.contentEquals(page(SitePage.PAGE)))
                check(landmarks.contentEquals(page(HorizonWindow.PAGE)))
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
                        else -> error("Sightglass cut $x,$y returned $result")
                    }
                }
                error("Sightglass cut stalled at $x,$y")
            }
            fun walk(x:Int,jump:Boolean,limit:Int){
                repeat(limit){
                    val dx=x+.5-pose[0]
                    if(abs(dx)<.01 && grounded)return
                    step((dx/.11).coerceIn(-1.0,1.0),jump && abs(dx)>1.25 && grounded)
                }
                error("No footing at Sightglass column $x")
            }
            fun use(p:IntArray,verb:Int){
                if(verb<80){
                    val road=WaterRoad(p,sid)
                    check(road.actionable && road.verb==verb)
                } else {
                    check(checkNotNull(MarketBook.read(p,page(113))).offered(verb))
                }
                check(rt.waterRoad(sid+1,p[1],verb,0,receipt)==-1)
                check(rt.waterRoad(sid,p[1] xor 1,verb,0,receipt)==0)
                check(rt.waterRoad(sid,p[1],verb,0,receipt)==1)
                check(rt.waterRoad(sid,p[1],verb,0,receipt)==0)
            }

            stock(0,0,0,0)
            repeat(30){ step() }
            val coast=page(HorizonWindow.PAGE)
            val bank=coast[14]
            check(coast[1] and SALVAGE!=0 && coast[24] and SALVAGE==0 && bank==384 && coast[15]==8)
            check(page(SitePage.PAGE)[1] and SALVAGE==0)
            cut(300,6)
            cut(300,7)
            check(meta[0]==36L)
            stock(1,1,0,0)
            walk(bank,true,1000)
            val found=page(HorizonWindow.PAGE)
            val survey=page(SitePage.PAGE)
            check(meta[0]==807L && survey[13]==bank && survey[14]==8)
            check(found[24] and found[26] and SALVAGE!=0 && found[2] and SALVAGE==0)
            val dark=page(3)[27]
            check(OceanLine.present(dark) && dark and DARK!=0 && !OceanLine.beacon(dark))

            val wreck=trail()
            check(wreck[3]==bank+3 && wreck[4]==13)
            walk(wreck[3],true,120)
            val bind=trail()
            check(meta[0]==853L && bind[5]==12 && bind[7]==0 && bind[13]==1)
            check(rt.waterRoad(sid,bind[1],68,0,receipt)==0)
            use(bind,72)
            stock(1,0,2,0)
            check(rt.worldTile(wreck[3]-1,bind[5])==4)
            reopen()
            stock(1,0,2,0)
            check(page(HorizonWindow.PAGE)[2] and SALVAGE!=0)
            use(trail(),68)
            walk(bank,false,120)
            check(meta[0]==919L && (pose[1]+.72).roundToInt()==8)
            val cast=page(3)
            check(OceanLine.beacon(cast[27]))
            use(cast,169)
            repeat(59){ step() }
            check(page(3)[27] and (512 or 1024)==512)
            step()
            val early=page(3)
            check(early[27] and (1024 or LATE)==1024 && (3..6).none { early[it]==175 })
            repeat(149){ step() }
            check(meta[0]==1128L && rt.waterRoad(sid,early[1],175,0,receipt)==0)
            step()
            val haul=page(3)
            check(meta[0]==1129L && OceanLine.beacon(haul[27]) && haul[27] and LATE!=0)
            check(rt.waterRoad(sid,early[1],175,0,receipt)==0)
            stock(1,0,2,0)
            use(haul,175)
            stock(0,0,2,1)
            reopen()
            stock(0,0,2,1)
            val settled=page(3)
            check(OceanLine.beacon(settled[27]) && (3..6).none { settled[it]==169 || settled[it]==175 })
            return "SIGHTGLASS_JNI_PASS seed=51 bank=384,8 dive=853 winch=919 haul=1129 lumen=2 copper=1 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
