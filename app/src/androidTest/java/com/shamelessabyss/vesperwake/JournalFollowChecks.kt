// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Biome
import kotlin.math.roundToInt

/** Replay the same immutable WAY1 publication through Discoveries and the
 * map. Old addresses can be visible while the surrounding tiles are fog. */
internal object JournalFollowChecks {
    @JvmStatic fun main(args:Array<String>)=verify()
    fun verify() {
        val road=IntArray(28).apply { this[27]=0x54524c31; this[10]=3 }
        val wild=IntArray(28).apply { this[0]=0x574c4431; this[24]=3 }
        val panel=RootsPanel(0,IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=100 },
            IntArray(0),IntArray(0))
        val chart=NightChart()
        val source=SitePage()
        fun read(session:Long,mask:Int=17,tick:Long=1)=checkNotNull(source.sample(session,tick) {
            it.fill(0)
            it[0]=SitePage.MAGIC;it[1]=mask;it[21]=1 shl 29
            it[3]=-39;it[4]=-4
            if(mask and 16!=0) { it[11]=-49149;it[12]=-19 }
            true
        })
        fun observe(frame:WaterRoad,tick:Long=1) {
            chart.observe(frame.session,tick,-39.25,-4.5,1,-53,-13,27,17,IntArray(27*17),
                null,null,null,null,emptyList(),null,frame,Biome.LANTERNFEN,24f,16f)
        }
        val sites=read(7)
        val current=WaterRoad(road,7,wild,panel,sites)
        val stock=BackpackCatalog.fromStock(0,0,0,0,false)
        val book=checkNotNull(TrailJournal.read(current,stock,null,HuntGuide(current,stock)))
        val links=book.entries(TrailJournal.Page.RECORD).flatMap { it.links }
            .filterIsInstance<TrailJournal.Link.Follow>()
        val grove=links.first().place
        val sea=links.last().place
        check(links.size==2 && grove.title=="Amber Orchard" && sea.title=="Auroral Net")
        check(!chart.followJournal(7,current,sea))
        observe(current)
        val pins=List(NightWaypoint.COUNT) { checkNotNull(chart.pin(it,-40+it,-5)) }
        check(!chart.followJournal(8,current,sea) && !chart.followJournal(7,null,sea))
        check(!chart.followJournal(7,current,sea.copy()))
        check(!chart.followJournal(7,current,sites.places.first())) // Superseded Convergence name.
        val hidden=WaterRoad(road,7,wild,panel,sites,landmarks=listOf(HorizonMark(4,8,0,0,false,false,0)))
        check(!chart.followJournal(7,hidden,sea))
        check(chart.following===pins.last())
        for(link in links) {
            val point=link.place
            check(chart.followJournal(7,current,point) && chart.guidance===point)
            check(chart.following==null && pins.indices.all { chart.waypoint(it)===pins[it] })
            for((w,h) in listOf(0 to 0,20 to 216,94 to 20))
                check(chart.journalFrame(point,w,h).step.let { it.isFinite() && it>0 })
            for((w,h) in listOf(32 to 32,94 to 216,400 to 67,400 to 216)) {
                val view=chart.journalFrame(point,w,h)
                val hits=NightHits(w,h)
                val pixels=chart.pixels(w,h,view,hits,3)
                check(point.color in pixels && -1 in pixels)
                val x=w/2+((point.x-view.x)/view.step).roundToInt()
                val y=h/2+((point.y-view.y)/view.step).roundToInt()
                check(x in 8 until w-8 && y in 8 until h-8)
                if(point===sea)check(hits.cells[y*w+x]==Long.MIN_VALUE)
            }
        }
        check("west" in chart.spoken(sea) && chart.cell(sea.x,sea.y)==0)
        val redacted=WaterRoad(road,7,wild,panel,read(7,1,2))
        check(!chart.followJournal(7,redacted,sea) && chart.guidance===sea)
        observe(redacted,2)
        check(!chart.followJournal(7,current,sea) && chart.guidance==null)
        val reopened=WaterRoad(road,8,wild,panel,read(8))
        observe(reopened)
        check(!chart.followJournal(7,reopened,sea) && !chart.followJournal(8,reopened,sea))
        val fresh=chart.sites.last()
        check(fresh==sea && fresh!==sea && chart.followJournal(8,reopened,fresh))
        check((0 until NightWaypoint.COUNT).all { chart.waypoint(it)==null })
        chart.follow(null)
        check(chart.guidance==null)

        // Use real Camp publications, including the floor-to-marker offset.
        fun camp(status:Int=2,x:Int=48,floor:Int=-3,sid:Long=8)=NightStores.from(
            panel.p.copyOf().apply { this[13]=1 },
            panel.p.copyOf().apply { this[17]=status;this[18]=x;this[19]=floor },
            null,null,session=sid)
        fun homeLinks(stores:NightStores)=checkNotNull(
            TrailJournal.read(reopened,stock,stores,HuntGuide(reopened,stock))
        ).entries(TrailJournal.Page.RECORD).flatMap { it.links }.filterIsInstance<TrailJournal.Link.Home>()
        fun reject(point:NightStores.Location,live:WaterRoad?=reopened,sid:Long=8) {
            val heading=chart.guidance
            val selected=chart.following
            check(chart.followHome(sid,live,point)==null)
            check(chart.guidance===heading && chart.following===selected)
        }
        check(chart.followJournal(8,reopened,fresh))
        val first=camp()
        val home=homeLinks(first).single().point
        check(home===first.home)
        reject(home) // Not yet published to the chart.
        chart.stores(first)
        reject(checkNotNull(first.dropped))
        reject(home.copy())
        reject(home,null)
        reject(home,current)
        reject(home,current,7)
        reject(home,reopened,7)
        reject(home,WaterRoad(IntArray(28),8,wild,panel))
        reject(home,WaterRoad(road,8,wild))
        val dead=RootsPanel(0,panel.p.copyOf().apply { this[7]=0 },IntArray(0),IntArray(0))
        reject(home,WaterRoad(road,8,wild,dead))
        reject(home,WaterRoad(road,8,wild.copyOf().apply { this[14]=1 },panel))
        reject(home,WaterRoad(road,8,wild.copyOf().apply { this[26]=90 },panel))
        check(chart.guidance===fresh)
        val flag=checkNotNull(chart.pin(0,-40,-5))
        val again=camp().also(chart::stores)
        val latest=homeLinks(again).single().point
        check(latest==home && latest!==home)
        reject(home)
        check(chart.following===flag)
        val heading=checkNotNull(chart.followHome(8,reopened,latest))
        check(chart.guidance===heading && heading.code=='H' && heading.x==48 && heading.y==-4)
        check(chart.following==null && chart.waypoint(0)===flag && chart.cell(48,-4)==0)
        check(homeLinks(camp(sid=7).also(chart::stores)).isEmpty())
        check(homeLinks(camp(sid=0)).isEmpty())
        reject(latest.copy())
        check(chart.guidance===heading)
        val repair=homeLinks(camp(3).also(chart::stores)).single().point
        check(chart.guidance==null)
        reject(latest)
        val broken=checkNotNull(chart.followHome(8,reopened,repair))
        check(chart.guidance===broken && broken.code=='R' && broken.title=="Repair home")
        chart.follow(0)
        for(stores in listOf(camp(0),camp(x=1_000_097),camp(floor=NightHeading.VERTICAL+1))) {
            chart.stores(stores)
            check(homeLinks(stores).isEmpty())
            reject(checkNotNull(stores.home))
            check(chart.following===flag)
        }
        val zero=WaterRoad(road,0,wild,panel)
        observe(zero)
        reject(checkNotNull(camp(sid=0).also(chart::stores).home),zero,0)
        observe(current)
        val previous=checkNotNull(camp(sid=7).also(chart::stores).home)
        check(chart.followHome(7,current,previous)!=null)
        observe(reopened)
        check(chart.guidance==null)
        reject(previous,current,7)
        reject(previous)
        println("JOURNAL_HOME_PASS home, repair, identity, pins, bounds, combat and stale sessions")
        println("JOURNAL_FOLLOW_PASS signed endpoints, four map shapes, Convergence, stale sessions, fog and all pins")
    }
}
