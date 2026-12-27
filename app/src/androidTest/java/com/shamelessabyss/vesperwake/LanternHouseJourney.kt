// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.UUID
import kotlin.math.abs

/** A fresh production world through the Android bridge. All resources come
 * from two trees, three purchases and a moss cut. No edits to player slots. */
internal object LanternHouseJourney {
    fun verify(rt:EidolithNativeRuntime):String {
        val id=UUID(0x1c1c1c1c1c1c1c1cL,0x1c1c1c1c1c1c1c1cL)
        val start=checkNotNull(rt.forgeBirth(541L,id,0,1,null,IntArray(24),0))
        var sid=rt.worldDecode(start)
        check(sid>0)
        val pose=DoubleArray(3)
        val meta=LongArray(3)
        val result=IntArray(28)
        fun step(axis:Double=0.0) { check(rt.worldStepTick(axis,false,pose,meta)>=0) }
        fun waitTicks(count:Int)=repeat(count){ step() }
        fun page(key:Int,query:Int=RootsPanel.QUERY)=IntArray(28).apply {
            check(rt.waterRoad(sid,key,0,query,this)==0)
        }
        fun act(key:Int,verb:Int) {
            val p=page(key)
            check(p[0]==RootsPanel.QUERY && (3..6).any {p[it]==verb}) { "No $verb in ${p.contentToString()}" }
            check(rt.waterRoad(sid,p[1],verb,0,result)==1)
        }
        fun walk(x:Int) {
            repeat(100) {
                val dx=x+0.5-pose[0]
                if(abs(dx)<0.01 && meta[2] and 1L!=0L)return
                step((dx/0.11).coerceIn(-1.0,1.0))
            }
            error("Cannot reach $x from ${pose[0]}")
        }
        fun reload() {
            val saved=checkNotNull(rt.worldEncode())
            val prior=sid
            sid=rt.worldDecode(saved)
            check(sid>0 && prior!=sid && saved.contentEquals(rt.worldEncode()))
            waitTicks(10)
        }
        fun receipt()=checkNotNull(LanternOrders.read(page(LanternOrders.PAGE)))
        fun profile(boards:Int,lit:Boolean=false) {
            val expected=IntArray(28).apply {
                this[0]=HomesteadWindow.MAGIC
                this[1]=67; this[2]=-18; this[3]=2; this[4]=boards
                // Three lintels. The east one can carry a lamp four tiles up.
                this[10]=3; this[11]=3; this[12]=if(lit) 3 or (4 shl 4) else 3
            }
            val actual=page(HomesteadWindow.PAGE)
            check(actual.contentEquals(expected)) { "Unexpected HOM1 ${actual.contentToString()}" }
        }
        fun trade(trader:NightStores.Trader) {
            val receipt=receipt()
            val item=receipt.offers.single {it.person==trader}
            check(receipt.accepts(item))
            check(rt.waterRoad(sid,receipt.revision,item.verb,0,result)==1)
            val committed=rt.worldEncode()
            check(rt.waterRoad(sid,receipt.revision,item.verb,0,result)==0)
            check(checkNotNull(committed).contentEquals(rt.worldEncode()))
        }
        waitTicks(30)
        check(page(LanternOrders.PAGE).all {it==0})
        check(page(HomesteadWindow.PAGE).all {it==0})
        for(verb in 120..123)act(1,verb)
        for(x in listOf(66,72)) {
            walk(x)
            repeat(page(1)[19]) {
                act(1,124)
                waitTicks(15)
            }
            waitTicks(30)
            act(1,125)
        }
        walk(69)
        for(verb in listOf(163,165,165,165))act(3,verb)
        for(turn in 1..40) {
            step()
            when(val mined=rt.worldWorkMine(sid,meta[0],70,-18)) {
                2->Unit
                3->break
                else->error("Moss cut $mined")
            }
        }
        walk(67)
        // Same paused receipt, single-use order and Rust command as Pack → House plan.
        fun build(verb:Int) {
            val site=checkNotNull(HomePlan.read(sid,11,page(6),page(8),null))
            val quote=site.actions.single {it.verb==verb}
            val orders=HomeOrders()
            check(orders.queue(site,quote,sid,11) && !orders.queue(site,quote,sid,11))
            val job=checkNotNull(orders.take(sid,12))
            check(orders.take(sid,12)==null && rt.waterRoad(sid,job.revision,job.verb,0,result)==1)
            job.afterMask?.let { check(page(8)[10]==it) }
        }
        build(215)
        check(page(6)[27]==1)
        check(page(HomesteadWindow.PAGE).all {it==0})
        build(218)
        check(page(6)[17]==1 && receipt().offers.none {it.ready})
        profile(0)
        for(boards in 1..4) {
            build(132)
            profile(boards)
        }
        reload()
        profile(4)
        val initial=receipt()
        val wild=page(0,0x574c4431)
        check(rt.waterRoad(sid,wild[10],258,-100 and 65535,result)==1)
        for(turn in 1..160) {
            step()
            if(page(3)[7]<100)break
        }
        check(receipt().offers.all {it.ready})
        check(rt.waterRoad(sid,initial.revision,275,0,result)==0)
        trade(NightStores.Trader.WICK)
        check(receipt().copper==1L)
        trade(NightStores.Trader.BRAN)
        check(receipt().copper==261L)
        trade(NightStores.Trader.IVY)
        val final=page(LanternOrders.PAGE)
        check(final.slice(7..12)==listOf(100,9,1,0,3,29) && receipt().copper==249L)
        reload()
        check(page(LanternOrders.PAGE).slice(2..27)==final.slice(2..27))
        profile(4)
        // Wick's delivery is carried stock. Spend just one light on the roof
        // and reopen without drawing a second lamp from the settlement.
        check(rt.worldPlace(sid,meta[0],68,-22,4)==0)
        profile(4,lit=true)
        reload()
        check(rt.worldTile(68,-22)==4 && receipt().copper==249L)
        check(page(LanternOrders.PAGE).slice(11..12)==listOf(2,29))
        profile(4,lit=true)
        val window=HomesteadWindow()
        val batch=LumenQuadBatch(1024)
        fun draw():Int {
            val home=checkNotNull(window.sample(sid,meta[0],meta[1]) {
                rt.waterRoad(sid,HomesteadWindow.PAGE,0,RootsPanel.QUERY,it)==0
            })
            check(home.boards==4 && home.lamps[7]==4 && home.roof[7]==3)
            val sites=checkNotNull(SitePage().sample(sid,meta[0]) {
                rt.waterRoad(sid,SitePage.PAGE,0,RootsPanel.QUERY,it)==0
            })
            val marks=HorizonWindow().sample(sid,meta[0],pose[0].toInt(),meta[1],sites.mask) {
                rt.waterRoad(sid,HorizonWindow.PAGE,0,RootsPanel.QUERY,it)==0
            }
            val road=WaterRoad(page(0,0),sid,sites=sites,landmarks=marks,house=home)
            check(road.surfaceVisible(pose[1]))
            batch.clear()
            HomesteadPaint.draw(batch,road.house,270f,600f,pose[0],pose[1],24f,meta[0],
                1f,false,800,pose[0],road.landmarks.size)
            check(batch.attempted==batch.count && batch.dropped==0 && batch.criticalDrops==0)
            return batch.count
        }
        check(draw()==0) // The physical cabin is still on screen.
        repeat(180){step(-1.0)}
        check(pose[0] in 48.0..49.0 && page(LanternOrders.PAGE).all {it==0})
        profile(4,lit=true)
        val before=checkNotNull(rt.worldEncode())
        val quads=draw()
        check(quads in 1..72 && before.contentEquals(rt.worldEncode()))
        // Walking west leaves the distant cabin in the east half of the frame.
        for(i in 0 until quads) {
            val j=i*16
            check(batch.floats[j] in 270f..540f && batch.floats[j+2] in 270f..540f)
        }
        val roof="HOM1_JNI_PASS seed=541 boards=4 lumen=2 east_quads=$quads"
        val shop="HOUSE_JNI_PASS seed=541 copper=249 health=100 lamps=29"
        android.util.Log.i("WorldForge",roof)
        android.util.Log.i("WorldForge",shop)
        return roof+"\n"+shop
    }
}
