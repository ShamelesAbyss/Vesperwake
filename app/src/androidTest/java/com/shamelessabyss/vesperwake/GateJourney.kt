// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.ToolRay
import com.shamelessabyss.vesperwake.core.WorldPoint
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sign

/** Tiny −150. Hunt, clear and construct at the stone watch.
 * Trade after restarting and check the same quiver on another reopen, without touching a user slot. */
internal object GateJourney {
    fun verify(runner:Instrumentation)=
        expedition(runner,false)+"\n"+expedition(runner,true)+"\n"+
            expedition(runner,false,hearthward=true)

    private fun expedition(runner:Instrumentation,rain:Boolean,hearthward:Boolean=false):String {
        val seed=if(rain)969L else -150L
        val watch=if(rain)-87 else 91
        val center=watch-3
        val floor=if(rain)7 else -2
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x2828282828282828L
            var sid=rt.worldDecode(checkNotNull(rt.forgeCreate(seed,UUID(id,id),0,1,null,IntArray(24))))
            check(sid>0L)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            fun step(axis:Double=0.0,jump:Boolean=false) { check(rt.worldStepTick(axis,jump,pose,meta)>=0) }
            fun read(page:Int)=IntArray(28).also {
                check(rt.waterRoad(sid,page,0,RootsPanel.QUERY,it)==0)
            }
            fun grove(verb:Int) {
                check(rt.waterRoad(sid,read(1)[1],verb,0,IntArray(28))==1)
            }
            val page=IntArray(28)
            val scratch=IntArray(28)
            val frame=IntArray(640)
            fun strike(x:Double,y:Double):Boolean {
                check(rt.waterRoad(sid,0,0,0x574c4431,page)==0)
                val d=hypot(x,y).coerceAtLeast(.001)
                val aim=((x*95/d).roundToInt() shl 16) or ((y*95/d).roundToInt() and 65535)
                return rt.waterRoad(sid,page[10],258,aim,scratch)==1
            }
            fun walk(x:Int) {
                var blocked=false
                repeat(1000){
                    val before=pose[0]
                    val d=x+.5-before
                    if(abs(d)<.05 && meta[2] and 1L!=0L)return
                    step((d/.11).coerceIn(-1.0,1.0),blocked)
                    blocked=!blocked && abs(before-pose[0])<.01
                }
                error("Cannot reach the watch at $x")
            }
            fun reopen(){
                val bytes=checkNotNull(rt.worldEncode())
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                sid=rt.worldDecode(bytes)
                check(sid>0L && bytes.contentEquals(rt.worldEncode()))
            }
            fun cut(x:Int,y:Int){
                repeat(60){
                    step()
                    when(rt.worldWorkMine(sid,meta[0],x,y)){
                        2 -> Unit
                        3 -> return
                        else -> error("Mining refused at $x,$y")
                    }
                }
                error("Seam did not open")
            }
            if(rain) {
                repeat(28){step()}
                cut(-25,6)
                cut(-26,6)
            } else repeat(30){step()}
            val lip=read(4)[21]
            val spawn=kotlin.math.floor(pose[0]).toInt()
            val dir=lip.compareTo(spawn)
            for(verb in 120..123)grove(verb)
            walk(spawn+4*dir)
            repeat(read(1)[19]){grove(124);repeat(15){step()}}
            repeat(30){step()}
            grove(125)
            walk(lip-dir)
            val seam=checkNotNull(rt.worldElevation(lip))
            for(x in intArrayOf(lip,lip+dir))for(y in seam..seam+3)cut(x,y)
            walk(watch)
            repeat(30){step()}
            check(strike(1.0,0.0))
            // Let this patrol wound the traveller before fighting back.
            // The ordinary trade and rain routes keep their original timing.
            if(hearthward)repeat(1950){step()}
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
            check(read(101)[1]==1)
            walk(center)
            repeat(30){step()}
            fun desk():BuildWindow {
                val fires=checkNotNull(WayfirePage.decode(read(101),read(Gatehouse.PAGE)))
                return checkNotNull(BuildWindow.read(fires.rooms,::read))
            }
            val before=desk()
            for(n in 9 downTo 1) {
                val a=desk()
                val room=a.gatehouses.single { it.watch==watch }
                check(room.service==1 && room.center==center && room.floor==floor)
                val pattern=checkNotNull(room.parts(a))
                val plan=a.preview(a.plan(pattern,room.center-1,room.floor-3))
                check(plan.words.size==n && plan.counts.contentEquals(pattern.cost()))
                val word=plan.words.first()
                check(rt.waterRoad(sid,a.revision,BuildWindow.EDIT,word,scratch)==1)
                check(rt.waterRoad(sid,a.revision,BuildWindow.EDIT,word,scratch)==0)
            }
            if(hearthward){
                fun room()=desk().gatehouses.single { it.watch==watch }
                fun camp(verb:Int){
                    val p=read(6)
                    check((3..6).any { p[it]==verb })
                    check(rt.waterRoad(sid,p[1],verb,0,scratch)==1)
                    check(rt.waterRoad(sid,p[1],verb,0,scratch)==0)
                }
                fun panel(op:Int){
                    val a=desk()
                    val word=(op shl 10) or a.index(center,floor-1)
                    check(a.preview(listOf(word)).words.single()==word)
                    check(rt.waterRoad(sid,a.revision,BuildWindow.EDIT,word,scratch)==1)
                    check(rt.waterRoad(sid,a.revision,BuildWindow.EDIT,word,scratch)==0)
                }
                val paid=desk().stock
                check(paid[3]==before.stock[3]-3 && paid[6]==before.stock[6]-6)
                val life=read(6)[7]
                check(life in 1..78 && room().service==3 && !room().hearthward)
                repeat(120){step()}
                check(read(6)[7]==life)
                camp(218)
                reopen()
                check(room().hearthward && read(120).take(3)==listOf(0x484f4d31,center,floor))
                repeat(120){step()}
                val rested=read(6)
                check(rested[7]==life+1 && rested[17]==1)
                panel(7)
                check(rt.waterRoad(sid,rested[1],219,0,scratch)==0)
                reopen()
                val broken=room()
                check(!broken.hearthward && broken.fitted==509 && broken.service==1)
                check(read(6)[17]==3 && read(120).all { it==0 } && desk().stock[6]==paid[6]+1)
                repeat(120){step()}
                check(read(6)[7]==life+1)
                panel(6)
                check(room().hearthward && desk().stock.contentEquals(paid))
                repeat(120){step()}
                check(read(6)[7]==life+2)
                camp(219)
                reopen()
                check(!room().hearthward && room().service==3 && read(6)[17]==0)
                check(read(101)[1]==1 && read(3)[11]==35)
                return "HEARTHWARD_JNI_PASS seed=-150 gate=91 home=88,-2 life=$life healing=2 broken=0 copper=35 cold=3"
            }
            if(rain){
                // No pause or reload in this leg. The sheltered adult must
                // actually arrive before the normal family offer appears.
                walk(-84)
                repeat(270){step()}
                walk(-98)
                repeat(75){step()}
                fun family()=checkNotNull(FieldFamily.read(read(FieldFamily.PAGE)))
                check(meta[0]==1661L && !family().ready)
                step()
                val offer=family()
                check(offer.ready && offer.kind==26)
                check(rt.waterRoad(sid,offer.revision,FieldFamily.OFFER,0,scratch)==1)
                check(rt.waterRoad(sid,offer.revision,FieldFamily.OFFER,0,scratch)==0)
                val nest=read(FieldFamily.PAGE)
                check(nest[2]==5 && nest[4]==0 && nest[10]== -99 && nest[11]==7)
                reopen()
                check(family().nest!=null && !family().ready)
                repeat(30){step()}
                val back=read(FieldFamily.PAGE)
                check(back[2]==5 && back[4]==0 && back[18]==30)
                check(nest.copyOfRange(6,16).contentEquals(back.copyOfRange(6,16)))
                return "SHELTER_JNI_PASS seed=969 gate=-87 arrival=1662 moss=2,0 nest=-99,7 age=30 cold=1"
            }
            reopen()
            val ready=desk()
            check(ready.stock[3]==before.stock[3]-3 && ready.stock[6]==before.stock[6]-6)
            check(ready.gatehouses.single { it.watch==watch }.service==3)
            val old=read(102)
            val letter=read(KeeperLetter.PAGE)
            val quote=checkNotNull(WayfireKiln.read(old,letter))
            val note=checkNotNull(quote.letter)
            check(note.bearing=="A short walk west" && note.guidance?.contains("west exit is blocked")==true)
            check(read(98)[1] and 128==0 && read(98)[17]==0)
            val quiver=quote.offers[2]
            check(quote.keeper && quote.coins==35L && quiver.fee==8 && quiver.verb==270)
            check(rt.waterRoad(sid,quote.revision,quiver.verb,0,scratch)==1)
            check(rt.waterRoad(sid,quote.revision,quiver.verb,0,scratch)==0)
            reopen()
            val paid=read(102)
            check(WayfireKiln.read(paid)?.keeper==true && paid[10]==27)
            check(WayfireKiln.read(paid,letter)?.letter==null)
            check(WayfireKiln.read(paid,read(KeeperLetter.PAGE))?.letter?.tale==note.tale)
            check(paid[14]==old[14]-2 && paid[17]==old[17]+6)
            // Walk back out with the paid quiver. The very same position
            // should yield an offscreen signal on a narrow screen and an
            // intact timber front on a wide one, beyond the 16-column survey.
            walk(center+18)
            val away=checkNotNull(WayfirePage.decode(read(101),read(Gatehouse.PAGE)))
            check(read(KeeperLetter.PAGE).all { it==0 })
            val room=away.rooms.single { it.watch==watch }
            check(room.service==2 && room.fitted==511 && !checkNotNull(WayfireKiln.read(read(102))).keeper)
            fun projection(half:Float):LumenQuadBatch {
                val b=LumenQuadBatch(300,64)
                GatehousePaint.draw(b,listOf(room),pose[0],pose[1],half,200f,20f,
                    meta[0],true,34,pose[0],.65f)
                check(b.dropped==0 && b.canFitScene(128))
                return b
            }
            val ridge=projection(200f)
            check(ridge.count==12 && ridge.floats[0]<200f && ridge.floats[11]>.65f)
            val front=projection(400f)
            check(front.count in 30..34 && abs(front.floats[2]-front.floats[0]-60f)<.01f)
            walk(center)
            val back=read(102)
            check(WayfireKiln.read(back)?.keeper==true && back[10]==27 && back[17]==paid[17])
            walk(center-1)
            fun pick(x:Int,y:Int) {
                val aimed=ToolRay.exact(pose[0],pose[1],WorldPoint(x+.5,y+.5),true) { a,b ->
                    Tile.entries[rt.worldTile(a,b)]
                }
                check(aimed==ToolRay.Cell(x,y))
                cut(x,y)
            }
            for(h in 2 downTo 1) {
                val tile=Tile.entries[rt.worldTile(center-2,floor-h)]
                if(tile!=Tile.AIR)pick(center-2,floor-h)
            }
            val free=checkNotNull(WayfireKiln.read(read(102),read(KeeperLetter.PAGE))?.letter)
            check(free.tale==note.tale && free.guidance?.contains("forked pennant")==true)
            // Walk to the physical pennant, using only the local scenery page.
            // Neither the letter nor the map contains an unvisited address.
            val flags=read(119)
            check(flags[0]==HorizonWindow.MAGIC && flags[24] and 128==0)
            check(flags[1] and 128!=0 && flags[18]==60 && flags[18]<center)
            val shaft=flags[18]
            walk(shaft)
            reopen()
            for(i in 0..39) {
                step()
                val foot=(pose[1]+.72).roundToInt()
                val current=read(98)
                if(current[1] and 128!=0 && current[18]==foot)break
                pick(shaft,foot)
                repeat(35){step()}
            }
            val record=read(98)
            check(record[1] and 128!=0 && record[17]==60 && record[18]==12)
            check(meta[2] and 1L!=0L && (pose[1]+.72).roundToInt()==record[18] &&
                kotlin.math.floor(pose[0]).toInt()==shaft)
            reopen()
            check(read(98).contentEquals(record))
            return "BILL_JNI_PASS seed=-150 guild=stone direction=west gate=91 shaft=60 floor=12 cold=1\n"+
                "GATE_JNI_PASS seed=-150 gate=91 room=88 panels=6 roof=3 copper=35,27 arrows=6 cold=2"+
                "\nRIDGE_JNI_PASS seed=-150 away=106 home=88 signal=12 front=${front.count} arrows=6"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
