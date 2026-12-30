// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*

/** Exercise the actual map renderer and hit plane. Synthetic observations only. */
internal object NightWaypointChecks {
    private fun discoveries() {
        val page=SitePage()
        var reads=0
        check(page.sample(1,1) { false }==null)
        check(page.sample(1,2) { it[0]=RootsPanel.QUERY; true }==null)
        check(page.sample(1,3) { error("Unsupported profile sampled again") }==null)
        fun read(t:Long,mask:Int,current:Int,sid:Long=2):SiteSurvey?=page.sample(sid,t) { words ->
            reads++
            words.fill(Int.MAX_VALUE) // Poison redacted positions and reserved words.
            words[0]=0x57415931; words[1]=mask; words[2]=current
            for(i in 0..8) if(mask and (1 shl i)!=0) {
                words[3+i*2]=i*100-225
                words[4+i*2]=i*20-30
            }
            true
        }
        check(read(1,1,2)==null && read(2,512,0)==null)
        val saved=checkNotNull(read(3,1,0))
        check(saved.places.single().title=="Moonfir Grove" && saved.current==null)
        check(read(3,1,0)===saved && reads==3)
        repeat(600) { check(read(4L+it,1,0)===saved) }
        check(page.sample(2,604) { it[0]=SitePage.MAGIC; it[1]=3; true }===saved)
        val alerts=mutableListOf<String>()
        val chart=NightChart { alerts.add(it) }
        val cells=IntArray(27*17)
        val road=IntArray(28).apply { this[27]=0x54524c31; this[10]=3 }
        fun see(t:Long,sites:SiteSurvey?,sid:Long=2) {
            chart.observe(sid,t,.1,20.1,1,-13,12,27,17,cells,null,null,null,null,emptyList(),
                null,WaterRoad(road,sid,sites=sites),Biome.LANTERNFEN,24f,16f)
        }
        see(605,saved)
        val grove=chart.sites.single()
        check(alerts.isEmpty() && chart.discovery(2,605)==null && chart.guideToSite(grove))
        check(chart.guidance?.compass(0,20)=="1 W 230")
        check(!chart.guideToSite(grove.copy()))
        // A new discovery must bypass the idle map throttle, even if the
        // player and the terrain raster did not move.
        val roadFound=checkNotNull(read(606,257,9))
        see(606,roadFound)
        check(chart.currentSite?.title=="Vitrial Road" && chart.guidance===grove)
        check(alerts.single().contains("Vitrial Road") && chart.discovery(2,606)?.title=="Vitrial Road")
        check(chart.discovery(2,855)!=null && chart.discovery(2,856)==null && chart.discovery(3,606)==null)
        val distant=chart.sites.last()
        check(chart.guideToSite(distant))
        val hits=NightHits(94,216)
        val pixels=chart.pixels(94,216,NightChart.Viewport(distant.x,distant.y,.25f),hits)
        check(pixels.contains(distant.color) && hits.cells.all { it==Long.MIN_VALUE })
        check(chart.cell(distant.x,distant.y)==0 && chart.pin(2,distant.x,distant.y)==null)
        see(607,read(607,257,0))
        check(chart.currentSite==null && chart.guidance===distant)
        see(608,read(608,257,9))
        check(alerts.size==1 && chart.currentSite===distant)
        see(609,read(609,511,8))
        check(alerts.size==2 && chart.currentSite?.title=="First Light Below")
        check(chart.sites.map { it.glyph }.toSet().size==9 && chart.sites.all { it.glyph!=0 })
        see(1,read(1,511,8,3),3)
        check(chart.guidance==null && !chart.guideToSite(distant) && chart.sites.size==9)
        check(alerts.size==2 && chart.discovery(3,1)==null)
        see(1,null,4)
        check(!chart.tracksSites && chart.sites.isEmpty() && chart.currentSite==null)
        see(2,read(2,0,0,4),4)
        check(chart.tracksSites && chart.sites.isEmpty() && chart.guidance==null)
        see(3,read(3,2,2,4),4)
        check(alerts.last().contains("Honey Saint") && chart.currentSite?.title=="Honey Saint")
        println("NIGHT_SITES_PASS nine guides, idle reuse, old profiles, redaction, no fog hits or replay")
    }

    private fun destinations() {
        val chart=NightChart()
        val trail=Trailmark(7,20,23)
        fun see(t:Long,x:Int=0,sid:Long=2) {
            chart.observe(sid,t,x+.1,20.1,t,x-13,12,27,17,IntArray(27*17),null,
                null,null,null,listOf(trail),7,null,Biome.LANTERNFEN,24f,16f)
        }
        fun report(camp:Int=2,house:Int=3,bag:Int?= -100):NightStores {
            val hearth=IntArray(28).apply {
                this[0]=RootsPanel.QUERY;this[7]=90
                if(bag!=null) {
                    this[13]=1;this[21]=bag;this[22]=70
                }
            }
            val base=IntArray(28).apply {
                this[0]=RootsPanel.QUERY;this[7]=90
                this[17]=camp;this[18]=house;this[19]=17
            }
            return NightStores.from(hearth,base,null,null)
        }
        val first=report()
        val home=checkNotNull(first.home)
        val pack=checkNotNull(first.dropped)
        chart.stores(first)
        check(!chart.guideTo(home))
        see(20)
        check(!chart.guideTo(home))
        chart.stores(first)
        val pin=checkNotNull(chart.pin(0,0,20))
        check(!chart.guideTo(home.copy()) && chart.following==pin)
        check(chart.guideTo(home) && chart.following==null && chart.waypoint(0)==pin)
        val heading=checkNotNull(chart.guidance)
        check(heading.compass(0,20)=="H NE 5" && heading.directions(0,20)=="Home NE 5 tiles · east 3 · up 4 · at 3, 16")
        check(heading.directions(3,16)=="Home · here · at 3, 16")
        check(heading.spoken(3,16)=="Home, here. At 3, 16.")
        check(heading.spoken(0,20)=="Home, 5 tiles northeast. 3 east, 4 up. At 3, 16.")
        check(heading.spoken(4,16)=="Home, 1 tile west. At 3, 16.")
        check(heading.spoken(1,15)=="Home, 2 tiles southeast. 2 east, 1 down. At 3, 16.")
        check(heading.spoken(0,15)=="Home, 3 tiles east. 3 east, 1 down. At 3, 16.")
        for((x,y,word) in listOf(Triple(0,1,"north"),Triple(-1,1,"northeast"),
            Triple(-1,0,"east"),Triple(-1,-1,"southeast"),Triple(0,-1,"south"),
            Triple(1,-1,"southwest"),Triple(1,0,"west"),Triple(1,1,"northwest"))) {
            check("1 tile $word." in heading.spoken(3+x,16+y))
        }
        check(chart.bearing==trail)
        see(50,6)
        check(chart.guidance?.compass(chart.x,chart.y)=="H NW 5")
        chart.stores(report())
        check(chart.guidance==heading && !chart.guideTo(pack))
        chart.stores(report(house=17))
        check(chart.guidance==null && chart.bearing==trail)
        val location=chart.destinations.single { it.label=="Pack" }
        check(chart.guideTo(location) && chart.guidance?.code=='P')
        // A Market marker in fog is a published address only. No terrain
        // pixel, permitted tap or survey sheet is created by following it.
        val before=chart.sheetCount
        val viewport=NightChart.Viewport(-100,70,.125f)
        val hits=NightHits(94,216)
        val letter=chart.pixels(94,216,viewport,hits,1)
        val large=chart.pixels(94,216,viewport,hits,3)
        val color=checkNotNull(chart.guidance).color
        check(large.count { it==color }>letter.count { it==color })
        check(hits.cells.all { it==Long.MIN_VALUE })
        check(chart.pin(1,hits,108*94+47)==null && chart.sheetCount==before)
        check(chart.cell(location.x,location.y)==0)
        val batch=LumenQuadBatch(1536,320)
        chart.mini(batch,LumenUiAtlas.bake(),600f,52f,1f,245f,410f)
        check(batch.count in 8..80 && batch.dropped==0)
        chart.stores(report(house=17,bag= -99))
        check(chart.guidance==null)
        check(chart.guideTo(chart.destinations.last()))
        chart.stores(report(bag=null))
        check(chart.guidance==null && chart.waypoint(0)==pin)
        for((state,code) in listOf(0 to 'S',1 to 'H',2 to 'H',3 to 'R')) {
            chart.stores(report(camp=state))
            check(chart.guideTo(chart.destinations.first()) && chart.guidance?.code==code)
            chart.follow(0)
            check(chart.guidance==pin.heading)
        }
        check(!chart.guideTo(NightStores.Location("Home",0,21)))
        check(NightHeading.location(NightStores.Location("Pack",Int.MAX_VALUE,0))==null)
        check(NightHeading.location(NightStores.Location("Ore",1,21))==null)
        check(chart.guideTo(chart.destinations.first()))
        see(1)
        check(chart.guidance==null && chart.destinations.isEmpty())
        chart.stores(first)
        check(chart.guideTo(pack))
        see(90,sid=5)
        check(chart.guidance==null && chart.destinations.isEmpty() && !chart.guideTo(pack))
        chart.stores(report(house=Int.MAX_VALUE,bag=Int.MIN_VALUE))
        check(chart.destinations.isEmpty() && chart.guidance==null)
        println("NIGHT_GUIDE_PASS Camp and Market reports, spoken bearings, pin and trail isolation, stale targets, scaled flags, no revealed tiles")
    }

    /** The two extremes are from the independent Titanic holdout. The map
     * can follow a real report beyond the old cutoff without filling fog. */
    private fun leadsAndDeepTravel() {
        val chart=NightChart()
        val page=SitePage()
        val cells=IntArray(27*17)
        val river=IntArray(28).apply {
            this[0]=RootsPanel.QUERY; this[9]=2; this[21]= -14297; this[15]=32818
        }
        val report=RootsPanel(1,IntArray(28),IntArray(0),IntArray(0),river)
        val packet=IntArray(28).apply {this[27]=0x54524c31;this[10]=5}
        val empty=SiteSurvey(0,null,emptyList())
        fun see(t:Long,x:Int,y:Int,sites:SiteSurvey=empty,sid:Long=3,source:Long=sid,marks:List<HorizonMark> = emptyList()) {
            chart.observe(sid,t,x+.25,y+.25,1,x-13,y-8,27,17,cells,null,null,null,null,emptyList(),
                null,WaterRoad(packet,source,scenery=report,sites=sites,landmarks=marks),Biome.LANTERNFEN,24f,16f)
        }
        see(1,-14288,0)
        check(chart.notes===empty && chart.sites.isEmpty())
        check(SiteClue.entries.map { it.code }.toSet()==('1'..'9').toSet())
        val initial=chart.fit(96,64)
        val terrain=chart.pixels(96,64,initial)
        for(clue in SiteClue.entries) {
            check(chart.followClue(empty,clue) && chart.clue==clue && chart.guidance==null)
            check(chart.clueText(clue).none { it.isDigit() })
            check(chart.fit(96,64)==initial && terrain.contentEquals(chart.pixels(96,64,initial)))
        }
        check("west" in chart.clueText(SiteClue.SEAM) && "east" in chart.clueText(SiteClue.WHEEL))
        check(chart.followClue(empty,SiteClue.SEAM))
        see(2,-14297,0)
        check("this column" in chart.clueText(SiteClue.SEAM))
        see(3,-14298,0)
        check("points east" in chart.clueText(SiteClue.SEAM))
        val discovered=checkNotNull(page.sample(3,4) {
            it[0]=SitePage.MAGIC; it[1]=128; it[2]=8
            it[17]= -14297; it[18]=2; true
        })
        see(4,-14297,1,discovered)
        val site=discovered.places.single()
        check(chart.clue==null && !chart.followClue(empty,SiteClue.WHEEL))
        check(!chart.followClue(discovered,SiteClue.SEAM) && chart.guideToSite(site))
        check(chart.compass(site)=="8 HERE" && chart.spoken(site)=="First Light Below, here.")
        check(chart.followClue(discovered,SiteClue.WHEEL) && chart.guidance==null)
        val outside=SiteSurvey(128,null,discovered.places)
        see(5,-14297,-1260,outside)
        check(chart.y== -1260 && chart.pin(0,-14297,-1260)!=null && chart.clue==null)
        see(6,-14297,2457,outside)
        check(chart.y==2457 && chart.pin(1,-14297,2457)!=null)
        check(chart.cell(-14297,-1260)==NightChart.TRACK && chart.cell(-14297,2457)==NightChart.TRACK)
        check(chart.compass(checkNotNull(chart.waypoint(0)).heading)=="A N 3717")
        check(NightHeading.location(NightStores.Location("Pack",-14297,2457))!=null)
        check(NightHeading.location(NightStores.Location("Pack",0,4096))==null)
        check(NightHeading.location(NightStores.Location("Home",0,-4097))==null)
        see(7,-14297,4096,outside)
        check(chart.y==2457)
        see(1,2,1,sid=4,source=3)
        check(chart.clue==null && chart.notes==null && chart.guidance==null)
        check("River guide" !in chart.clueText(SiteClue.WHEEL))
        val flag=HorizonMark(1,103,11,4,false,false,0)
        see(2,15,0,sid=4,marks=listOf(flag))
        val sig=checkNotNull(chart.notes)
        check(chart.followClue(sig,SiteClue.VAULT))
        check(chart.clueBearing=="Flag E" && chart.guidance==null && chart.sites.isEmpty())
        check("visible to the east" in chart.clueText(SiteClue.VAULT))
        check("103" !in chart.clueText(SiteClue.VAULT))
        see(3,103,0,sid=4,marks=listOf(flag))
        check(chart.clueBearing=="Shaft below")
        see(4,109,0,sid=4,marks=listOf(flag))
        check(chart.clueBearing=="Flag W" && "close to the west" in chart.clueText(SiteClue.VAULT))
        see(5,109,0,sid=5,source=4,marks=listOf(flag))
        check(chart.pennant(SiteClue.VAULT)==null && chart.guidance==null)
        check(!chart.followClue(outside,SiteClue.SEAM))
        println("FIELD_LEADS_PASS nine terrain clues, redacted map, River directions, arrival, stale reports, upper shelves and furnace")
    }

    /** Observe only the classified face at walking distance. A sign
     * doesn't mint a site, a hit target or an underground tile. */
    private fun publicSigns() {
        val chart=NightChart()
        val empty=SiteSurvey(0,null,emptyList())
        val cells=IntArray(17*13)
        val geology=ByteArray(cells.size)
        val c=2218 // observed on the Titanic holdout
        val y=-26
        var time=0L
        fun see(x:Int,sid:Long,sites:SiteSurvey=empty,edit:Boolean=false,
                buried:Boolean=false,dx:Int?=null,upper:Boolean=false,source:Long=sid) {
            cells.fill(0)
            geology.fill(0)
            for(i in 0..16) {
                val wx=x-8+i
                val idx=7*17+i
                val tag=when {
                    edit && wx==c -> 3 // player-placed rock
                    wx in c-3..c+3 -> 35
                    else -> 58
                }
                geology[idx]=tag.toByte()
                cells[idx]=tag and 7
                if(buried) cells[idx-17]=3
            }
            val packet=IntArray(28).apply {
                this[27]=0x54524c31; this[10]=5; this[16]=y
                if(dx!=null) {
                    this[0]=60; this[2]=1; this[8]=dx
                    this[9]=if(buried)40 else 0
                    this[20]=if(upper)0x534b03 else 0x534b01
                }
            }
            time+=30
            chart.observe(sid,time,x+.25,y-(if(buried) 1.75 else .75),1,x-8,y-7,17,13,
                cells,geology,null,null,null,emptyList(),null,WaterRoad(packet,source,sites=sites),
                Biome.VITRIAL_STEPPE,14f,10f)
        }
        see(c+7,1)
        check(chart.followClue(empty,SiteClue.VAULT))
        for(x in c+6 downTo c-6) see(x,1,edit=true)
        check(chart.clueBearing=="Scout E")
        for(x in c-6..c+6) see(x,1,buried=true)
        check(chart.clueBearing=="Scout E")
        for(x in c-6..c+6) see(x,1,source=2)
        check(chart.clueBearing=="Scout E")
        for(x in c+6 downTo c-6) see(x,1)
        check(chart.clueBearing=="Flint E" && "east" in chart.clueText(SiteClue.VAULT))
        see(49149,1)
        check(chart.clueBearing=="Flint W" && "west" in chart.clueText(SiteClue.VAULT))
        see(c,1)
        check(chart.clueBearing=="Dig down" && chart.sites.isEmpty() && chart.guidance==null)
        val hits=NightHits(96,64)
        chart.pixels(96,64,NightChart.Viewport(c,517,.25f),hits)
        check(chart.cell(c,517)==0 && hits.cells.all { it==Long.MIN_VALUE })
        see(c-7,2)
        check(chart.clueBearing==null && chart.followClue(empty,SiteClue.VAULT))
        check(chart.clueBearing=="Scout E")
        for(x in c-6..c+6) see(x,2)
        check(chart.clueBearing=="Flint W")
        time=0
        see(-20,2)
        check(chart.followClue(empty,SiteClue.VAULT) && chart.clueBearing=="Scout W")
        val shore=NightHeading("Auroral Net",'5',-49149,8,0)
        val west=SiteSurvey(16,shore,listOf(shore))
        see(-49149,2,west)
        check(chart.clueBearing=="Scout E")
        val glass=NightHeading("Vitrial Road",'9',-27230,-11,0)
        val road=SiteSurvey(256,null,listOf(glass))
        see(-27500,3,road)
        check(chart.followClue(road,SiteClue.MARSH) && chart.clueBearing=="Verge E")
        see(glass.x,3,road)
        check(chart.clueBearing=="Pool W")
        check(chart.followClue(road,SiteClue.WIND))
        see(-8,3,road,dx=2,upper=true)
        check(chart.clueBearing=="Scout W")
        see(-8,3,road,dx=2,buried=true)
        check(chart.clueBearing=="Scout W")
        see(-8,3,road,dx=2)
        check(chart.clueBearing=="Vane E")
        see(-6,3,road)
        check(chart.clueBearing=="Vane HERE")
        see(100,3,road)
        check(chart.clueBearing=="Vane W")
        println("NIGHT_SIGNS_PASS observed natural cap both ways, no edit, occlusion or fog leak, coasts, pool, ground vane, rewind")
    }

    private fun cairnPins() {
        val chart=NightChart()
        val cells=IntArray(27*17)
        val packet=IntArray(28).apply {this[27]=0x54524c31;this[10]=5}
        val near=Drystone(1,1,1,1)
        fun see(t:Long,mark:Drystone?,source:Long=3,session:Long=3) {
            chart.observe(session,t,.25,.25,1,-13,-8,27,17,cells,null,null,null,null,emptyList(),
                null,WaterRoad(packet,source),Biome.LANTERNFEN,24f,16f,stone=mark)
        }
        see(1,near,source=4)
        check(chart.cairn==null)
        see(2,near)
        check(chart.cairn===near && chart.cairnSlot(near)==0)
        val first=checkNotNull(chart.pinCairn(near))
        check(chart.pinCairn(near)===first && chart.following===first)
        for(i in 1 until NightWaypoint.COUNT) checkNotNull(chart.pin(i,-i,0))
        val next=Drystone(2,0,2,1)
        see(3,next)
        check(chart.pinCairn(near)==null && chart.pinCairn(next)==null)
        check(chart.waypoint(0)===first)
        chart.erase(1)
        check(chart.pinCairn(next)?.slot==1)
        see(4,Drystone(2,0,2,6))
        check(chart.cairn==null && chart.pinCairn(next)==null)
        see(5,Drystone(2,0,2,9))
        check(chart.cairn==null && chart.waypoint(0)===first)
        see(6,Drystone(99,0,2,1))
        check(chart.cairn==null && chart.waypoint(0)===first)
        see(7,null,4,4)
        check(chart.waypoint(0)==null && chart.cairnSlot(next)==null)
    }
    private fun supperTrail() {
        val chart=NightChart()
        val cells=IntArray(27*17){ Tile.AIR.ordinal }
        val road=IntArray(28).apply { this[27]=0x54524c31 }
        fun see(x:Int,room:Int?,time:Long,sid:Long=2,source:Long=sid) {
            val bed=room?.let { checkNotNull(Understory.read(IntArray(28).apply {
                intArrayOf(0x554e4431,it,17,-1,4,3,0,0).copyInto(this,15)
            })) }
            chart.observe(sid,time,x+.5,16.28,1,x-13,8,27,17,cells,null,null,null,null,
                emptyList(),null,WaterRoad(road,source,understory=bed),Biome.LANTERNFEN,24f,16f)
        }
        see(20,42,10)
        check(chart.fieldNotes.isEmpty() && chart.cell(42,16)==0)
        see(42,42,40,source=9)
        check(chart.fieldNotes.isEmpty())
        see(42,42,70)
        val visit=chart.fieldNotes.single()
        check(visit.code=='T' && visit.glyph!=0 && visit.x==42 && visit.y==16)
        check(chart.cell(42,16)==NightChart.TRACK)
        val pins=List(NightWaypoint.COUNT) { checkNotNull(chart.pin(it,42+it,16)) }
        see(32,null,100)
        check(!chart.guideToSite(visit.copy()) && chart.guideToSite(visit))
        check(visit.compass(32,16)=="T E 10")
        see(12,12,130)
        check(chart.guidance===visit && chart.fieldNotes.single()===visit)
        chart.follow(null)
        see(12,12,160)
        val next=chart.fieldNotes.single()
        check(next.x==12 && !chart.guideToSite(visit) && chart.guideToSite(next))
        check(pins.all { chart.waypoint(it.slot)===it })
        chart.follow(null)
        see(20,null,190)
        check(next.color in chart.pixels(160,90,NightChart.Viewport(16,16,.25f)))
        see(20,null,4)
        check(chart.fieldNotes.isEmpty() && !chart.guideToSite(next))
        see(42,42,40)
        val again=chart.fieldNotes.single()
        see(42,null,70,sid=9)
        check(chart.fieldNotes.isEmpty() && !chart.guideToSite(again))
    }

    private fun seamSightings() {
        val chart=NightChart()
        val cells=IntArray(27*17){ Tile.AIR.ordinal }
        val road=IntArray(28).apply { this[27]=0x54524c31 }
        val words=IntArray(28).apply { this[0]=0x574c4431; this[24]=3; this[19]=0x42571f01 }
        fun see(x:Int,sid:Long=2,source:Long=sid) {
            chart.observe(sid,600L+x,x+.25,20.1,1,x-13,12,27,17,cells,null,null,null,null,
                emptyList(),null,WaterRoad(road,source,words),Biome.LANTERNFEN,24f,16f)
        }
        see(0,source=3)
        words[14]=1
        see(1)
        check(chart.fieldNotes.isEmpty())
        words[14]=0
        see(3)
        val violet=chart.fieldNotes.single()
        check(violet.x==3 && violet.code=='V' && !chart.guideToSite(violet.copy()))
        check(chart.guideToSite(violet))
        see(13)
        check(chart.guidance===violet && chart.fieldNotes.single()===violet)
        chart.follow(null)
        words[19]=words[19] or 0x8000
        see(14)
        words[15]=3
        see(22)
        words[25]=61
        see(32)
        check(chart.fieldNotes.map { it.code }==listOf('V','G','X'))
        check(chart.fieldNotes.all { it.glyph!=0 && chart.cell(it.x,it.y)==NightChart.TRACK })
        check(chart.sites.isEmpty() && chart.fieldNotes.last().x==22)
        val ink=chart.pixels(160,90,NightChart.Viewport(17,20,.25f))
        check(chart.fieldNotes.all { it.color in ink })
        see(33,sid=4)
        check(chart.fieldNotes.isEmpty() && !chart.guideToSite(violet))
    }

    private fun watchNotes() {
        // GAT1 and FIR1 from the same terrace as KilnChecks. No map entry
        // before the patrol clears or once we have left its six columns.
        fun field(kind:Int=0,hand:Int=-1,stage:Int=2,bits:Int=0,faults:Int=0,
                  status:Int=if(stage==2)1 else 0,lit:Int=1):WayfirePage {
            val fire=IntArray(28)
            val gates=IntArray(28)
            intArrayOf(0x46495231,lit,0,if(faults and 8==0)1 else 0,91,-2,kind,stage,35,1).copyInto(fire)
            intArrayOf(0x47415431,1,91,-2,hand,kind,stage,bits,faults,status).copyInto(gates)
            return checkNotNull(WayfirePage.decode(fire,gates))
        }
        fun read(page:WayfirePage?,x:Int=91,y:Int=-3,id:Int=1)=WatchNote.read(page,x,y,trailRegionName(id))
        val here=field()
        check(read(null)==null && read(field(stage=0))==null && read(field(stage=1))==null)
        check(read(field(faults=8,lit=0))==null)
        check(read(field(bits=511,status=1))==null && read(field(bits=0,status=3))==null)
        check(read(here,87)!=null && read(here,92)!=null && read(here,86)==null && read(here,93)==null)
        check(read(here,y=-4)==null && read(here,y=-2)==null && read(here,id=9)==null)
        val history=mutableSetOf<String>()
        for(kind in 0..2)for(id in 1..8) {
            val post=field(kind=kind)
            val note=checkNotNull(read(post,id=id))
            check(note.title.contains(post.rooms.single().title) && note.title.endsWith(trailRegionName(id)))
            check(history.add(note.history))
        }
        for(hand in listOf(-1,1))for(bits in 0 until 511) {
            val page=field(hand=hand,bits=bits)
            val bearing=page.bearings.single()
            val advice=checkNotNull(read(page)).advice
            val absent=(0..8).filter { bits and (1 shl it)==0 }
            val first=absent.first()
            val panels=absent.count { it<6 }
            val stone=absent.size-panels
            check(advice.contains("${bearing.x-1+first%3}, ${bearing.y-first/3}."))
            check(advice.contains("$panels timber")== (panels>0) && advice.contains("$stone stone")== (stone>0))
            check("0 timber" !in advice && "0 stone" !in advice)
            check(advice.contains("Pack → Kiln")== (stone>0) && advice.contains("Build → Plans"))
        }
        for((mask,word) in listOf(15 to "arch",7 to "footings",6 to "panels",4 to "roof")) {
            val fault=checkNotNull(read(field(faults=mask))).advice
            check(fault.contains(word) && !fault.contains("Build → Plans"))
        }
        val outside=checkNotNull(read(field(bits=511,status=2)))
        check(outside.advice.contains("west") && outside.advice.contains("88, -3"))
        val safe=checkNotNull(read(field(bits=511,status=3),88))
        check(safe.history==outside.history && safe.advice.contains("second Wayfire"))
        check(read(field(bits=511,status=3,lit=2),88)!!.advice.contains("lamp"))
        val waiting=checkNotNull(read(field(bits=511,status=4),88))
        check(waiting.advice.contains("Dismount") && !waiting.advice.contains("Pack → Kiln"))
        // Re-reading the map after a repair must advance the advice even
        // when the hero and their nine-site survey have not moved.
        val chart=NightChart()
        val survey=SiteSurvey(0,null,emptyList())
        val road=WaterRoad(IntArray(28).apply { this[27]=0x54524c31; this[10]=1 },4,sites=survey)
        fun observe(t:Long,page:WayfirePage,sid:Long=4):WatchNote? {
            chart.observe(sid,t,88.5,-2.72,t,75,-11,27,17,IntArray(27*17),null,null,null,null,
                emptyList(),null,road,Biome.LANTERNFEN,24f,16f,watch=page)
            return WatchNote.read(chart.fires,chart.x,chart.y,chart.region)
        }
        check(observe(1,here)!!.advice.contains("6 timber and 3 stone"))
        check(chart.notes===survey && chart.sites.isEmpty())
        check(observe(2,field(bits=511,status=3))!!.advice==safe.advice)
        check(observe(3,field(bits=447))!!.advice.contains("1 stone"))
        check(chart.guidance==null && chart.sites.isEmpty() && observe(1,here,sid=5)==null)
        println("WATCH_NOTE_PASS local reach, 24 accounts, 1022 partial repairs, damaged arches and keeper access")
    }

    private fun returnToCairn() {
        val chart=NightChart()
        fun see(t:Long,sid:Long=5) {
            chart.observe(sid,t,.5,1.2,t,-13,-7,27,17,IntArray(27*17),null,
                null,null,null,emptyList(),null,null,Biome.LANTERNFEN,24f,16f)
        }
        fun ledger(x:Int=111,sid:Long=5,total:Int=1)=NightStores.from(null,null,null,null,
            session=sid,claim=IntArray(28).apply { intArrayOf(0x564c5231,total,x,5,25,1,2).copyInto(this) })
        val first=ledger()
        val mouth=checkNotNull(first.claimed).mouth
        chart.stores(first)
        check(chart.destinations.isEmpty() && !chart.guideTo(mouth))
        see(100)
        val pins=(0..2).map { checkNotNull(chart.pin(it,it,1)) }
        val sheets=chart.sheetCount
        chart.stores(first)
        check(chart.destinations.single()===mouth && !chart.guideTo(mouth.copy()))
        check(chart.guideTo(mouth) && chart.cairn==null && chart.sites.isEmpty())
        val guide=checkNotNull(chart.guidance)
        check(guide.code=='D' && guide.glyph!=0 && guide.x==111 && guide.y==5)
        check("At 111, 5." in chart.spoken(guide) && "empty" in guide.title)
        val hit=NightHits(94,72)
        val pixels=chart.pixels(94,72,NightChart.Viewport(111,5,.125f),hit)
        check(guide.color in pixels && hit.cells.all { it==Long.MIN_VALUE })
        check(chart.sheetCount==sheets && chart.cell(111,5)==0 && chart.cell(111,25)==0)
        check(chart.pin(0,111,5)==null && (0..2).map(chart::waypoint)==pins)
        chart.stores(ledger(total=2))
        check(chart.guidance==guide && !chart.guideTo(mouth))
        chart.stores(ledger(-41,sid=6))
        check(chart.guidance==guide && chart.destinations.single().x==111)
        chart.stores(ledger(-41,total=2))
        check(chart.guidance==null && chart.guideTo(chart.destinations.single()))
        chart.stores(ledger(total=0))
        check(chart.guidance==null && chart.destinations.isEmpty() && (0..2).map(chart::waypoint)==pins)
        chart.stores(first)
        check(chart.guideTo(mouth))
        see(1)
        check(chart.guidance==null && chart.destinations.isEmpty() && !chart.guideTo(mouth))
        chart.stores(ledger())
        check(chart.guideTo(chart.destinations.single()))
        see(2,sid=6)
        chart.stores(first)
        check(chart.guidance==null && chart.destinations.isEmpty())
        chart.stores(ledger(sid=6))
        check(!chart.guideTo(mouth) && chart.guideTo(chart.destinations.single()) && chart.guidance==guide)
        println("CAIRN_GUIDE_PASS mouth only, three pins retained, fog intact, nearest changes, rewind and new session")
    }

    private fun trailmarkCompass() {
        val chart=NightChart()
        val atlas=LumenUiAtlas.bake()
        val b=LumenQuadBatch(400,320)
        val cells=IntArray(27*17)
        var tick=0L
        fun sight(x:Int,y:Int,mark:Trailmark?) {
            chart.observe(8,++tick,x+.5,y+.5,tick,x-13,y-8,27,17,cells,null,null,
                null,null,listOfNotNull(mark),mark?.id,null,Biome.LANTERNFEN,24f,16f)
        }
        // Verify the actual atlas glyphs, plus the cloth at the projected
        // bearing. A trailmark may be beyond the surveyed terrain.
        fun read(text:String,east:Float?=null,down:Float=0f) {
            for(compact in listOf(true,false)) {
                val d=if(compact)1.25f else 2.5f
                val w=if(compact)94 else 100
                val step=if(compact)2.75f else 3f
                b.clear()
                chart.mini(b,atlas,600f,52f,d,245*d,if(compact)410*d else 700*d)
                check(b.count in 6..80 && b.dropped==0)
                val glyphs=text.filter { it!=' ' }
                var letter=0
                var flags=0
                val f=b.floats
                for(i in 0 until b.count) {
                    val k=16*i
                    check(f[k]>=600f-w*d && f[k+2]<=600f && f[k+1]>=52f && f[k+3]<=52f+59*d)
                    if(b.flags[i]==LumenQuadBatch.TEX_UI) {
                        val g=atlas.glyph(glyphs[letter++])
                        check(f[k+4]==g.u0 && f[k+5]==g.v0)
                    } else if(f[k+8]==0xd8/255f && f[k+9]==0x98/255f && f[k+10]==1f) {
                        val dx=checkNotNull(east)
                        val pole=if(dx<0f)f[k+2] else f[k]
                        val mid=600f-w*d*.5f
                        val row=52f+(if(compact)22 else 23)*d
                        check(kotlin.math.abs(pole-mid-dx*step*d)<.001f)
                        check(kotlin.math.abs(f[k+1]-row-(down*step-3)*d)<.001f)
                        flags++
                    }
                }
                check(letter==glyphs.length && flags==if(east==null)0 else 1)
            }
        }
        val mark=Trailmark(1,0,0)
        sight(0,0,mark)
        read("M1 HERE")
        sight(0,12,mark)
        read("M1 N 12",0f,-6f)
        sight(0,-1,mark)
        read("M1 S 1",0f,1f)
        check(chart.markSpoken(mark)=="Highlighted. Trailmark 1, 1 tile south. At 0, 0. Center map.")
        sight(-1000,3,mark)
        read("M1 E 1000",14f,-.042f)
        check(chart.markSpoken(mark)=="Highlighted. Trailmark 1, 1000 tiles east. 1000 east, 3 up. At 0, 0. Center map.")
        sight(-30,-40,mark)
        read("M1 SE 50",4.5f,6f)
        check(chart.markSpoken(mark)=="Highlighted. Trailmark 1, 50 tiles southeast. 30 east, 40 down. At 0, 0. Center map.")
        check(chart.pin(0,chart.x,chart.y)!=null)
        read("A HERE")
        chart.follow(null)
        read("M1 SE 50",4.5f,6f)
        sight(30,40,mark)
        read("M1 NW 50",-4.5f,-6f)
        sight(1,0,mark)
        read("M1 W 1",-1f)
        sight(-999999,0,Trailmark(Int.MAX_VALUE-1,999999,0))
        read("M E 1999998",14f)
        sight(1,0,null)
        read("X 1")
        check(chart.markSpoken(mark)=="Trailmark 1, 1 tile west. At 0, 0. Center map.")
        val held=LumenQuadBatch(400,321)
        chart.mini(held,atlas,600f,52f,1f,245f,410f)
        check(held.attempted==0)
    }

    fun verify() {
        trailmarkCompass()
        returnToCairn()
        watchNotes()
        seamSightings()
        supperTrail()
        cairnPins()
        WaylightChecks.verify()
        BlightChecks.verify()
        publicSigns()
        leadsAndDeepTravel()
        discoveries()
        destinations()
        val chart=NightChart()
        val marks=listOf(Trailmark(31,27,21))
        val cells=IntArray(27*17)
        val center=8*27+13
        cells[center+2]=Tile.LUMEN.ordinal
        val water=ByteArray(cells.size)
        water[center-2]=8
        fun sight(time:Long,x:Int,y:Int,sid:Long=4L,lit:Boolean=true) {
            chart.observe(sid,time,x+.4,y+.2,time,x-13,y-8,27,17,cells,water,
                if(lit) null else PrismaVisibilityMask(BooleanArray(cells.size)),
                null,null,marks,31,null,Biome.LANTERNFEN,24f,16f)
        }
        val ink=NightHits(200,120)
        check(chart.pin(0,0,0)==null && chart.pin(0,ink,1)==null)
        check(runCatching { NightHits(401,216) }.isFailure)
        check(runCatching { NightHits(400,217) }.isFailure)
        sight(20,-1,20)
        val frame=NightChart.Viewport(-1,20,.2f)
        val old=chart.pixels(200,120,frame)
        chart.pixels(200,120,frame,ink)
        check(ink.pixel(-1f,1f,600,360)==-1 && ink.pixel(Float.NaN,0f,600,360)==-1)
        check(ink.pixel(0f,0f,0,360)==-1 && ink.pixel(0f,360f,600,360)==-1)
        val shadow=ink.pixel(345f,180f,600,360)
        check(chart.cell(2,20)==0 && chart.pin(0,ink,shadow)==null && chart.pin(0,2,20)==null)
        check(chart.pin(0,ink,-1)==null && chart.pin(0,ink,ink.cells.size)==null)
        val tapped=ink.pixel(270f,180f,600,360)
        val wet=NightWaypoint(0,-3,20)
        check(chart.pin(0,ink,tapped)==wet && chart.following==wet)
        check(!chart.pixels(200,120,frame).contentEquals(old))
        check(chart.pin(1,-3,20)==wet && chart.waypoint(1)==null)
        check(chart.pin(1,1,20)==NightWaypoint(1,1,20))
        check(chart.pin(2,-1,20)==NightWaypoint(2,-1,20))
        check(chart.pin(3,-1,20)==null && chart.pin(-1,-1,20)==null)
        check(chart.pin(0,2,20)==null && chart.waypoint(0)==wet)
        chart.follow(0)
        check(chart.following==wet && chart.bearing==marks.single() && chart.flags===marks)
        check(wet.compass(-3,20)=="A HERE" && wet.compass(0,24)=="A NW 5")
        check(wet.compass(-6,16)=="A SE 5" && wet.compass(-3,19)=="A S 1")
        check(wet.directions(0,24).contains("west 3 · up 4"))
        chart.erase(1)
        chart.follow(1)
        check(chart.following==wet)
        chart.follow(null)
        check(chart.following==null && chart.bearing==marks.single())
        chart.follow(0)
        sight(40,930,20)
        check(chart.pin(1,ink,tapped)==null && chart.following==wet)
        check(wet.compass(chart.x,chart.y)=="A W 933")
        // Two distinct display shapes. The territory between the two
        // known windows must remain empty on both, even under a map icon.
        for((w,h) in listOf(400 to 216,94 to 216)) {
            val map=chart.fit(w,h)
            val plane=NightHits(w,h)
            chart.pixels(w,h,map,plane)
            check(chart.pin(1,plane,(h/2)*w+w/2)==null)
            val player=plane.cells.indexOf((930L shl 32) or 20L)
            check(player>=0 && chart.pin(1,plane,player)==NightWaypoint(1,930,20))
            chart.erase(1)
        }
        chart.follow(0)
        val batch=LumenQuadBatch(1536,320)
        val atlas=LumenUiAtlas.bake()
        chart.mini(batch,atlas,600f,52f,1f,245f,410f)
        check(batch.count in 8..80 && batch.dropped==0)
        for(i in 0 until batch.count) {
            val b=i*16
            check(batch.floats[b]>=497f && batch.floats[b+2]<=600f)
            check(batch.floats[b+1]>=52f && batch.floats[b+3]<=113f)
        }
        chart.miniEnabled=false
        batch.clear()
        chart.mini(batch,atlas,600f,52f,1f,245f,410f)
        check(batch.count==0 && chart.following==wet)
        // Retain only the user's coordinates once old terrain falls out of
        // the LRU. Neither a flag nor a trailmark can disclose a tile.
        for(i in 1..800) sight(40+i.toLong(),930+48*i,20)
        check(chart.sheetCount==NightChart.LIMIT && chart.cell(-3,20)==0)
        chart.pixels(200,120,frame,ink)
        check(chart.following==wet && chart.pin(1,ink,tapped)==null && chart.pin(1,-3,20)==null)
        chart.erase(0)
        check(chart.following==null && chart.waypoint(0)==null)
        sight(2,-3,20)
        check(chart.waypoint(2)==null)
        check(chart.pin(1,-3,20)!=null)
        chart.pixels(200,120,frame,ink)
        sight(5,-3,20,5L,false)
        check(chart.following==null && chart.waypoint(1)==null && chart.pin(0,ink,tapped)==null)
        check(chart.cell(-7,20)==0 && chart.pin(0,-7,20)==null)
        check(chart.bearing==marks.single() && cells[center+2]==Tile.LUMEN.ordinal)
        println("NIGHT_WAYPOINT_PASS known pixels, signed bearings, two viewport shapes, hidden tiles, stale input, LRU, rewind, new session and HUD budget")
    }
}
