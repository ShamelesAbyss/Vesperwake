// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.UUID
import kotlin.math.*

/** A detached JNI expedition. Follow only exposed clues and mine with the
 * starter tool. This exercises save bytes without touching any live slot. */
internal fun android.app.Instrumentation.verifyDrystoneJourney() {
    if(!BuildConfig.EIDOLITH_NATIVE)return
    val rt=EidolithNativeRuntime()
    try {
        check(rt.start())
        val id=0x4949494949494949L
        val start=checkNotNull(rt.createWatershed(101,UUID(id,id),0,1,null,unified=true))
        var sid=rt.worldDecode(start)
        val pose=DoubleArray(3)
        val meta=LongArray(3)
        val stock=IntArray(6)
        val minerals=IntArray(4)
        val page=IntArray(28)
        val scratch=IntArray(28)
        fun snapshot(){
            check(sid>0 && rt.worldReadSnapshot(pose,stock,LongArray(4))==0)
        }
        fun reopen(){
            val old=sid
            val save=checkNotNull(rt.worldEncode())
            sid=rt.worldDecode(save)
            check(sid!=old && save.contentEquals(rt.worldEncode()))
            snapshot()
        }
        fun read():VaultSign? {
            check(rt.waterRoad(sid,VaultSign.PAGE,0,RootsPanel.QUERY,page)==0)
            return VaultSign.read(page)
        }
        fun step(axis:Double=0.0,jump:Boolean=false):Int {
            val flags=rt.worldStepTick(axis,jump,pose,meta)
            check(flags>=0)
            return flags
        }
        fun land(){
            repeat(120){if((step() and 1)!=0)return}
            error("No footing after excavation")
        }
        fun sealed(sign:VaultSign){
            check(sign.verb==0 && rt.waterRoad(sid,sign.revision,VaultSign.TAKE,0,scratch)==0)
        }

        fun history()=IntArray(28).also {
            check(rt.waterRoad(sid,NightStores.ClaimedCairn.PAGE,0,RootsPanel.QUERY,it)==0)
        }
        check(history().all { it==0 })
        // Walk west from spawn. Only VLT1 may supply a target column.
        snapshot()
        check(read()==null && page.all { it==0 })
        var clue:VaultSign?=null
        var stuck=false
        for(i in 0 until 2400){
            val before=pose[0]
            if(clue==null){
                val seen=read()
                if(seen!=null && seen.art.stage==1 && seen.art.family==1){
                    sealed(seen)
                    clue=seen
                }
            }
            val dx=clue?.let { it.art.x+.5-before } ?: -1.0
            if(abs(dx)<.07)break
            step(sign(dx),stuck)
            stuck=!stuck && abs(pose[0]-before)<.01
        }
        val x=checkNotNull(clue).art.x
        check(abs(x+.5-pose[0])<.07)
        land()
        var event=0L
        var cuts=0
        fun cut(sign:VaultSign){
            val y=sign.art.y
            check(sign.art.x==x && sign.art.family==1 && sign.art.stage in 1..3)
            check(floor(pose[0]).toInt()==x && (pose[1]+.72).roundToInt()==y)
            sealed(sign)
            if(sign.art.stage>=2)check(rt.worldTile(x,y)==3)
            repeat(360){
                step()
                when(val result=rt.worldWorkMine(sid,++event,x,y)){
                    2->Unit
                    3->{
                        check(rt.worldTile(x,y)==0)
                        cuts++
                        land()
                        return
                    }
                    else->error("Vault cut at $x,$y returned $result")
                }
            }
            error("Vault cut stalled at $x,$y")
        }
        var first=checkNotNull(read())
        while(first.art.stage==1 && cuts<32){
            cut(first)
            first=checkNotNull(read())
        }
        check(cuts>0 && first.art.stage==2 && page[13]==2)
        cut(first)
        val old=sid
        reopen()
        val half=checkNotNull(read())
        check(half.art.stage==3 && page[13]==1 && half.art.y==first.art.y+1)
        check(rt.worldTile(x,first.art.y)==0)
        cut(half)

        val offer=checkNotNull(read())
        check(offer.art.stage==4 && offer.verb==VaultSign.TAKE && offer.reward=="+2 flint")
        check(offer.art.x==x && offer.art.y==half.art.y && page[13]==0)
        check(rt.worldMineralState(minerals) && minerals[0]==0 && minerals[1]==0)
        val before=checkNotNull(rt.worldEncode())
        check(rt.waterRoad(old,offer.revision,offer.verb,0,scratch)==-1)
        check(rt.waterRoad(sid,half.revision,offer.verb,0,scratch)==0)
        check(rt.waterRoad(sid,offer.revision,offer.verb,1,scratch)==0)
        check(history().all { it==0 })
        check(NightStores.read(rt,sid,true,true).claimed==null)
        check(before.contentEquals(rt.worldEncode()))
        check(rt.waterRoad(sid,offer.revision,offer.verb,0,scratch)==1)
        fun spent(tier:Int,flint:Int){
            val save=checkNotNull(rt.worldEncode())
            val empty=checkNotNull(read())
            check(empty.art.stage==6 && empty.art.x==x)
            val archive=history()
            check(archive[0]==0x564c5231 && archive[1]==1 && archive[2]==x &&
                archive[4]==empty.art.y && archive[4]-archive[3] in 10..27 &&
                archive[5]==1 && archive[6]==2 && (7..27).all { archive[it]==0 })
            val journal=NightStores.read(rt,sid,true,true)
            val record=checkNotNull(journal.claimed)
            check(journal.session==sid && record.total==1 && record.mouth.x==x &&
                record.mouth.y==archive[3] && record.depth==empty.art.y-record.mouth.y &&
                record.family==1 && record.amount==2)
            val work=checkNotNull(BuildWindow.read(emptyList(),record){id ->
                IntArray(28).takeIf { rt.waterRoad(sid,id,0,RootsPanel.QUERY,it)==0 }
            })
            val climb=checkNotNull(work.shaftSteps())
            check(climb.x==x && climb.heightLeft==record.depth+1 && climb.bottom==empty.art.y-1)
            val drawing=climb.drawing
            val preview=work.preview(work.plan(drawing,x,climb.bottom-drawing.height+1))
            check(preview.remaining[6]==3 && preview.words.size+preview.short==3)
            check(rt.waterRoad(sid,offer.revision,offer.verb,0,scratch)==0)
            sealed(empty)
            check(save.contentEquals(rt.worldEncode()))
            check(rt.worldMineralState(minerals) && minerals[0]==tier && minerals[1]==flint)
        }
        spent(0,2)
        reopen()
        spent(0,2)
        val stone=stock[3]
        check(rt.worldCraft(2,1))
        reopen()
        check(stock[3]==stone-1)
        spent(1,0)
        android.util.Log.i("Drystone","DRYSTONE_JNI_PASS seed=101 column=$x cuts=$cuts flint=+2 knife=1 reopen=3 receipts=1 journal=1 steps=3")
    } finally {
        runOnMainSync { rt.close() }
    }
}
