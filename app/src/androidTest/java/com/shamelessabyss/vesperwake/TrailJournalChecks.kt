// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.BackpackCatalog.Plan
import com.shamelessabyss.vesperwake.TrailJournal.Page
import com.shamelessabyss.vesperwake.TrailJournal.Link

internal object TrailJournalChecks {
    private fun fresh(kind:Int=3)=IntArray(28).apply { this[0]=0x574c4431; this[24]=kind }
    private fun roots()=IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=100 }
    private fun journal(p:IntArray,earth:Int=0,stone:Int=0,river:Boolean=true,upgraded:Boolean=false,
                        stores:NightStores?=null,sites:SiteSurvey?=null,session:Long=6,
                        root:IntArray=roots(),expedition:Boolean=true,marks:List<HorizonMark> = emptyList(),
                        room:Understory?=null,house:Homestead?=null,blight:IntArray?=null,
                        velvet:Velvetdeep?=null,forest:IntArray=IntArray(0)):TrailJournal? {
        val trail=IntArray(28).apply { if(expedition)this[27]=0x54524c31; this[10]=3 }
        val flow=IntArray(28).apply { if(river)this[9]=3 }
        val stock=BackpackCatalog.fromStock(earth,0,stone,0,upgraded)
        val road=WaterRoad(trail,session,p,RootsPanel(0,root,forest,IntArray(0),flow,blight=blight),sites,
            landmarks=marks,understory=room,house=house,velvet=velvet)
        return TrailJournal.read(road,stock,stores,HuntGuide(road,stock))
    }

    private fun travelSketches() {
        val tag=1 shl 29
        fun read(mask:Int,profiles:Int):SiteSurvey {
            val w=IntArray(28)
            w[0]=SitePage.MAGIC
            w[1]=mask
            for(i in 0..8)if(mask and (1 shl i)!=0) {
                w[3+2*i]=i*400-1700
                w[4+2*i]=i-5
            }
            w[21]=profiles
            return checkNotNull(SitePage().sample(2,4){ w.copyInto(it); true })
        }
        for(mask in 0..511) {
            var styles=tag
            for(i in 0..8)if(mask and (1 shl i)!=0)styles=styles or (((i+mask) and 7) shl (3*i))
            val sites=read(mask,styles)
            check(sites.places.size==Integer.bitCount(mask))
            for(survey in listOf(sites,sites.convergence))for(place in survey.places) {
                val page=checkNotNull(survey.sketch(place))
                check(page.known && page.archived && !page.restored && !page.home && page.socket==0)
                check(page.variant==((page.slot+mask) and 7) && page.x==place.x && page.y==place.y)
                check(survey.sketch(place.copy())==null && !page.forPage(false).archived)
            }
        }
        for(bad in listOf(0,Int.MAX_VALUE,tag or 8,tag or (1 shl 28))) {
            val sheet=read(1,bad)
            check(sheet.sketch(sheet.places.single())==null)
        }
        val sites=read(511,tag)
        val grove=checkNotNull(sites.sketch(sites.places.first()))
        val marks=listOf(grove.copy(archived=false,restored=true,socket=1,home=true))
        val notes=journal(fresh(),sites=sites,marks=marks)!!.entries(Page.RECORD)
        val pages=notes.filter { it.illustration!=null }
        check(pages.size==9 && pages.count { "Travel sketch" in it.title }==8)
        check(pages.count { "Restored" in it.title && "gold crossbar" in it.text }==1)
        check(pages.count { "Return to check" in it.text }==8)
        for(note in pages) {
            val place=(note.links.single() as Link.Follow).place
            check(place.code=='1'+checkNotNull(note.illustration).slot)
        }
        val hidden=journal(fresh(),sites=read(0,0),marks=marks)!!.entries(Page.RECORD)
        check(hidden.none { note -> note.links.any { it is Link.Follow } || "Return to check" in note.text })
    }

    private fun horizonReports() {
        val window=HorizonWindow()
        val frame=IntArray(28).apply {
            this[0]=HorizonWindow.MAGIC
            this[1]=257
            this[3]=(7 shl 24) or 2
            this[4]=-103
            this[5]=14
            this[20]=92
            this[21]=-6
            this[22]=256
            this[23]=257
            this[25]=1
        }
        var calls=0
        fun sample(t:Long,sid:Long=7,col:Int=0,epoch:Long=1)=window.sample(sid,t,col,epoch,frame[24]) {
            calls++
            frame.copyInto(it)
            true
        }
        val before=sample(10)
        check(before.size==2 && before[0]==HorizonMark(0,-103,14,2,false,false,-1,-1))
        check(before[1]==HorizonMark(8,92,-6,7,false,false,1,1))
        check(sample(15)===before && calls==1)
        check(sample(16)===before && calls==2)
        val book=journal(fresh(),sites=SiteSurvey(0,null,emptyList()),marks=before)!!
        val clues=book.entries(Page.RECORD)
        check(clues.any { "Twin firs" in it.title && "West" in it.title })
        val cards=clues.mapNotNull { it.illustration }
        check(cards.size==2 && cards.none { it.known || it.restored || it.home || it.socket!=0 })
        check(clues.none { "-103" in it.text || "92," in it.text || Link.Map in it.links })
        check(book.entries(Page.GUIDE).any { it.title=="Forked pennants" })
        frame[24]=1
        check("two tiles west" in sample(16).first().account())
        frame[2]=1
        frame[27]=1
        val restored=sample(16,epoch=2)
        check(restored.first().home && "gold crossbar" in restored.first().account())
        check(restored.first().restored && "60 health" in restored.first().account())
        val roost=restored.first()
        check("two seeds" in roost.account() && "two seeds" !in roost.forPage(false).account())
        check("two seeds" !in roost.copy(restored=false).account())
        check("two seeds" !in roost.copy(slot=4).account())
        val mixed=journal(fresh(),sites=SiteSurvey(0,null,emptyList()),marks=restored)!!
        check(mixed.entries(Page.RECORD).none { "Restored" in it.title || "crossbar" in it.text })
        check(!before.first().known && !before.first().restored)
        frame[25]=512
        check(sample(17,col=1)===restored)
        frame.fill(0)
        check(sample(18,sid=8).isEmpty())
        val old=calls
        check(sample(22,sid=8).isEmpty() && calls==old)
        check(sample(1,sid=8).isEmpty() && calls==old+1)
    }

    private fun claimedVaults() {
        fun page(family:Int=1)=IntArray(28).apply {
            intArrayOf(0x564c5231,3,-41,-21,4,family,2).copyInto(this)
        }
        fun report(words:IntArray?,sid:Long=6)=NightStores.from(null,null,null,null,session=sid,claim=words)
        fun entry(snapshot:NightStores)=journal(fresh(),stores=snapshot)!!.entries(Page.RECORD)
            .singleOrNull { "claimed vault" in it.title }
        val samples=listOf("Chalk seam" to "flint","Flooded Clay Chambers" to "copper ore",
            "Deep Crystal Shale" to "iron ore")
        val stories=mutableSetOf<String>()
        for((index,area) in samples.withIndex()) {
            val words=page(index+1)
            val snapshot=report(words)
            words.fill(0)
            val note=checkNotNull(entry(snapshot))
            check(area.first in note.title && "yielded 2 ${area.second}" in note.text)
            check("-41, -21" in note.text && "25 tiles below" in note.text && "empty on return" in note.text)
            check("Vaults claimed in this world   ·   3" in note.text && note.links==listOf(Link.Map))
            check(stories.add(note.text.substringBefore('\n')))
            check(snapshot.supplies.isEmpty() && snapshot.suppliesAtHand.iron==null)
            check(journal(fresh(),stores=snapshot)!!.entries(Page.NOW).none { "-41" in it.text })
        }
        for(empty in listOf(null,IntArray(28),page().copyOf(27),page().copyOf(29)))check(entry(report(empty))==null)
        check(entry(report(page(),0))==null && entry(report(page(),7))==null)
        for((i,v) in listOf(0 to 0x564c5431,0 to RootsPanel.QUERY,1 to 0,1 to 2049,2 to -65537,2 to 65536,
            3 to Int.MIN_VALUE,4 to Int.MAX_VALUE,4 to -12,4 to 7,5 to 0,5 to 4,6 to 1,6 to 3))
            check(report(page().apply { this[i]=v }).claimed==null)
        for(i in 7..27)check(report(page().apply { this[i]=1 }).claimed==null)
        for((x,y,depth) in listOf(Triple(-65536,-4096,10),Triple(65535,4068,27))) {
            val edge=page().apply { this[1]=2048;this[2]=x;this[3]=y;this[4]=y+depth }
            check(report(edge).claimed?.depth==depth)
            val d=if(y<0)-1 else 1
            check(report(edge.apply { this[3]+=d;this[4]+=d }).claimed==null)
        }
        println("CAIRN_JOURNAL_PASS three regions, world count, original depth, historical yield, invalid and stale reports")
    }

    private fun firstGarden() {
        for(kind in 1..2) {
            val p=fresh(kind).apply { this[19]=0x42571f01; this[9]=99; this[26]=96+kind }
            val journal=checkNotNull(journal(p,stone=4))
            val plant=journal.entries(Page.NOW).first()
            check(plant.title==if(kind==1)"The silver garden" else "The honey garden")
            check(plant.links==listOf(Link.Work(0),Link.Build))
            check("30 seconds" in plant.text && "both lamps" in plant.text)
            check(("heals" in plant.text)==(kind==2))
            check(journal.entries(Page.NOW).none { "Dawnwell" in it.title })
            val open=fresh(kind).apply { this[19]=0x42571f05;this[8]=80 }
            val clue=checkNotNull(journal(open)).entries(Page.NOW).first()
            check("natural floor" in clue.text && Link.Build in clue.links && clue.title==plant.title)
            check(checkNotNull(journal(open,river=false)).entries(Page.NOW).none { it.title==plant.title })
            open[11]=6+kind;open[26]=85
            val prepared=checkNotNull(journal(open,stone=4)).entries(Page.NOW)
            check(Link.Hunt(6+kind) in prepared.first().links && prepared.any { it.title==plant.title })
        }
    }

    private fun firstTrophy() {
        firstGarden()
        val signs=fresh().apply { this[15]=1;this[13]=16;this[26]=94 }
        val before=signs.copyOf()
        val early=checkNotNull(journal(signs,stone=2)).entries(Page.NOW)
        check(early.first().title=="Make your own trail")
        check(early[1].title=="Hollow Choir" && "16 tiles east" in early[1].text)
        check(early[1].links.first()==Link.Hunt(7) && early[1].badge==22)
        check(early[2].title.startsWith("Broken Name") && early[3].title.startsWith("Optional Chime"))
        check(early.none { "ready here" in it.text } && signs.contentEquals(before))
        signs[15]=0
        check(journal(signs,stone=2)!!.entries(Page.NOW)[1].title.startsWith("Optional Chime"))
        for(kind in 1..3) {
            val p=fresh(kind).apply { this[11]=1; this[8]=80 }
            val missing=checkNotNull(journal(p)).entries(Page.NOW)
            check(missing.first().title=="Make your own trail")
            check(missing[1].title.startsWith("Optional Chime"))
            check(missing.none { "ready here" in it.text })
            val crown=missing.single { it.title=="Wick Crown" }
            check(crown.text=="1 stone · carrying 0 · short 1")
            check(crown.links==listOf(Link.Recipe(Plan.PRESS_STONE)))
            val paths=missing.single { Link.Build in it.links }
            check(paths.links.containsAll(listOf(Link.Work(1),Link.Work(3),Link.Map)))
            // Stock alone cannot manufacture a Call, even on a matching site.
            check(journal(p,stone=1)!!.entries(Page.NOW).none { "ready here" in it.text })
            p[26]=85
            val snapshot=p.copyOf()
            val call=journal(p,stone=1)!!.entries(Page.NOW)
            check("ready here" in call.first().text && "deeper cuts" in call.first().text)
            check(Link.Hunt(1) in call.first().links && Link.Work(0) in call.first().links)
            val bill=call.single { it.title=="Wick Crown" }
            check(bill.text=="1 stone · carrying 1" && bill.links.isEmpty())
            check(p.contentEquals(snapshot))
            p[11]=7
            if(kind!=2) {
                val choir=journal(p,stone=2)!!.entries(Page.NOW)
                check(choir.first().title=="Hollow Choir")
                check(choir.single { it.title=="Broken Name" }.text=="2 stone · carrying 2")
            } else check(journal(p,stone=2)!!.entries(Page.NOW).none { "ready here" in it.text })
            for(locked in 9..10) {
                p[11]=locked
                val late=journal(p,stone=3)!!.entries(Page.NOW)
                check(late.first().title=="Make your own trail" && late[1].title=="Optional Chime" && late.none { "ready here" in it.text })
            }
            val won=fresh(kind).apply { this[12]=1; this[23]=1; this[22]=1 }
            val book=checkNotNull(journal(won))
            check(!book.introduction && book.entries(Page.NOW).none { "Optional Chime" in it.title })
            check(book.entries(Page.GUIDE).any { Link.Build in it.links })
            val hedge=book.entries(Page.GUIDE).single { it.title=="A path between trees" }
            check(hedge.links==listOf(Link.Work(1)) && "five steps" in hedge.text)
            val perch=book.entries(Page.GUIDE).single { it.title=="Feathers in the rain" }
            check(perch.links==listOf(Link.Hunt(4),Link.Build) && "1 stone and 1 Lumen" in perch.text)
            val bank=book.entries(Page.GUIDE).single { it.title=="A line in the water" }
            check("25 copper" in bank.text && "125 copper" in bank.text && bank.links==listOf(Link.Work(3)))
        }
        val old=fresh(0).apply { this[9]=81; this[26]=82 }
        val classic=journal(old,stone=3,river=false)!!.entries(Page.NOW)
        check("permanent" in classic.first().text && classic.none { "Optional Chime" in it.title })
        check(classic.single { Link.Build in it.links }.links.none { it==Link.Work(3) })
    }

    private fun homeward() {
        fun store(state:Int,session:Long=6)=NightStores.from(null,roots().apply {
            this[17]=state; this[18]=-31; this[19]=10
        },null,null,session=session)
        fun note(book:TrailJournal)=book.entries(Page.RECORD).first()
        val blank=journal(fresh())!!
        val shore=blank.plate
        check(shore==HomewardInk(0,0,HomewardInk.Hearth.CLEARING))
        check("Chime" !in note(blank).text && "Chime" !in blank.recordLine)
        check(journal(fresh(),stores=store(0))!!.plate==shore)
        for(stale in listOf(0L,5L,7L)) {
            val page=journal(fresh(),stores=store(1,stale))!!
            check(page.plate==shore && note(page).links.isEmpty())
        }
        val print=shore.pixels()
        check(print.size==HomewardInk.WIDTH*HomewardInk.HEIGHT && print.all { it ushr 24==255 })
        val states=mutableSetOf(print.contentHashCode())
        for(state in 1..3) {
            val snapshot=store(state)
            val page=journal(fresh(),stores=snapshot)!!
            val home=note(page)
            check((home.links.single() as Link.Home).point===snapshot.home)
            check("-31, 9" in home.text && ("repair" in home.text)==(state==3))
            val ink=page.plate
            check(ink.hearth==if(state==3)HomewardInk.Hearth.DAMAGED else HomewardInk.Hearth.CABIN)
            check(ink.pixels().contentEquals(ink.pixels()))
            states.add(ink.pixels().contentHashCode())
        }
        check(states.size==3)
        val relic=fresh().apply { this[22]=1;this[12]=8;this[23]=1 }
        val hidden=NightHeading("Unknown",'8',649,80,0)
        val visible=NightHeading("Harbour",'2',-22,-7,0)
        val book=journal(relic,stores=store(2),sites=SiteSurvey(2,visible,listOf(visible,hidden)))!!
        check(book.plate==HomewardInk(2,8,HomewardInk.Hearth.CABIN))
        check("1 place" in note(book).text && "1 relic" in note(book).text && "Chime" !in note(book).text)
        // Every marker needs its own visible change, including the two at the treeline.
        for(hearth in HomewardInk.Hearth.entries) {
            val full=HomewardInk(511,1023,hearth)
            val colors=full.pixels()
            for(i in 0..8)check(!full.copy(places=511 xor (1 shl i)).pixels().contentEquals(colors))
            for(i in 0..9)check(!full.copy(relics=1023 xor (1 shl i)).pixels().contentEquals(colors))
        }
        println("HOMEWARD_INK_PASS 9 stars, 10 lights, cabin, damage, spawn, fog and session changes")
    }

    private fun grazerTrail() {
        fun ledger(frame:IntArray?,sid:Long=6)=NightStores.from(null,null,null,null,session=sid,brood=frame)
        fun pages(snapshot:NightStores,river:Boolean=true,kind:Int=3)=
            checkNotNull(journal(fresh(kind),stores=snapshot,river=river))
        fun guide(book:TrailJournal):TrailJournal.Note {
            val entries=book.entries(Page.GUIDE)
            val grove=entries.single { it.title.startsWith("Fell and replant") }
            check("surface moss" in grove.text && "quarter less" in grove.text && grove.links==listOf(Link.Work(1)))
            val crossing=entries.single { it.crossing }
            check(crossing.links==listOf(Link.Build,Link.FieldReport))
            check("sprig" in crossing.text && "two clear rows" in crossing.text)
            check(book.entries(Page.NOW).none { it.crossing })
            return entries.single { it.title=="Following a young grazer" }
        }
        val woodcut=CrossingInk.pixels()
        check(woodcut.size==216*64 && woodcut.all { it ushr 24==255 })
        check((67..156).all { woodcut[42*216+it]!=woodcut[48*216+it] })
        check(CrossingInk.DESCRIPTION.contains("banner deer"))
        fun pair(book:TrailJournal)=book.entries(Page.NOW).singleOrNull { Link.FieldReport in it.links }
        val offer=intArrayOf(0x42524431,7,4,273,2,2,26,1,5,0,164,-14,155,-14,167,-14).copyOf(28)
        // Four- and six-tab legacy worlds, missing or corrupt replies, and a
        // delayed read from a different world never advertise the offer.
        for(snapshot in listOf(ledger(null),ledger(IntArray(28)),ledger(offer,0),ledger(offer,7),
            ledger(offer.copyOf(27)),ledger(offer.clone().apply { this[3]=274 }))) {
            for(river in listOf(false,true)) {
                val book=pages(snapshot,river,0)
                check(book.entries(Page.GUIDE).none { "quarter less" in it.text })
                check(book.entries(Page.GUIDE).none { Link.FieldReport in it.links || "young grazer" in it.title })
                check(pair(book)==null && Link.Work(0) in book.entries(Page.NOW).first().links)
            }
        }
        for(stage in 1..2) {
            val land=pages(ledger(intArrayOf(0x42524431,8,stage,0,2,2).copyOf(28)))
            val entry=guide(land)
            check("Leave 2 moss" in entry.text && "permanent nest" in entry.text)
            check(entry.links==listOf(Link.FieldReport,Link.Work(1)) && pair(land)==null)
        }
        val missing=offer.clone().apply { this[2]=3;this[3]=0;this[4]=1 }
        for(frame in listOf(missing,offer)) {
            val snapshot=ledger(frame)
            check(snapshot.grazers?.nest==null)
            val note=checkNotNull(pair(pages(snapshot)))
            check("Banner deer" in note.title && "2 moss" in note.text && "permanent" in note.text)
            check(note.links==listOf(Link.FieldReport) && "164" !in note.text)
        }
        for(stage in 5..6) {
            val frame=offer.clone().apply { this[2]=stage;this[3]=0;this[4]=0;this[9]=3 }
            val snapshot=ledger(frame)
            frame.fill(0)
            check(snapshot.grazers?.nest==NightStores.Location("Nest",164,-15))
            val settled=pages(snapshot)
            val note=guide(settled)
            check(pair(settled)==null && "Banner deer" in note.text && "Leave 2 moss" !in note.text)
            check("two quiet visits" in note.text && "Map → Guide → Nest" in note.text)
            check("firm ground" in note.text && "dry timber platforms" in note.text)
            check(note.links==listOf(Link.FieldReport,Link.Work(1)))
        }
    }

    private fun village() {
        val designs=mutableSetOf<Int>()
        for(west in -1..3)for(east in -1..3) {
            if(east<0 && west<0)continue
            var first:IntArray?=null
            for(side in listOf(-1,1)) {
                val stage=if(side<0)west else east
                if(stage<0)continue
                val other=if(side<0)east else west
                val shape=if(side<0)1 else 3
                val data=IntArray(28)
                intArrayOf(0x554e4431,42,17,side,3,stage,36,shape).copyInto(data,15)
                if(other>=0)intArrayOf(0x44495031,other,shape xor 2).copyInto(data,23)
                val room=checkNotNull(Understory.read(data))
                val notes=checkNotNull(journal(fresh(),room=room))
                val card=notes.entries(Page.NOW).first()
                check(card.title.startsWith("Thimblewick") && card.links==listOf(Link.Build,Link.Work(1)))
                check(("Mallow   “" in card.text)==(west>=0) && ("Purl   “" in card.text)==(east>=0))
                check(notes.entries(Page.GUIDE).any { it.title.startsWith(if(stage>=2)"Goldroot" else "Understory") })
                check(notes.entries(Page.GUIDE).none { it.title=="Smoke under stone" })
                check(("earth in the gap" in card.text && "tuck" in card.text)==(west<0 || east<0))
                if(west==3 && east==3)check("Count yours in Grove" in card.text)
                val bowls=notes.entries(Page.NOW).filter { it.title=="The third bowl" }
                if(west==3 && east==3) {
                    // A farther room must not hide the illustration for a local hazard.
                    val rot=IntArray(28).apply { intArrayOf(0x43524231,2,1,1,89,-20,8).copyInto(this) }
                    val mixed=checkNotNull(journal(fresh().apply { this[16]=98 },room=room,blight=rot))
                    val now=mixed.entries(Page.NOW)
                    check(now.single { it.workshop!=null }.workshop===room)
                    val vine=now.single { it.pollen!=null }
                    check(vine.pollen==FoxgloveInk.WAX && vine.title.startsWith("Pollenveil"))
                    check(mixed.entries(Page.GUIDE).none { it.workshop!=null || it.pollen!=null })
                    val invite=bowls.single()
                    check(invite.links==listOf(Link.Work(6)) && "15 life" in invite.text &&
                        "one wood" in invite.text && "one moss" in invite.text && "40" in invite.text)
                } else check(bowls.isEmpty())
                val pixels=ThimblewickInk.from(room).pixels()
                check(((105..111).all { pixels[48*216+it]==0xffffefbb.toInt() })==(west==3 && east==3))
                val eastHalf=pixels.indices.filter { it%ThimblewickInk.W>=ThimblewickInk.W/2 }
                check((eastHalf.count { pixels[it]==0xffdb6647.toInt() }>=6)==(east>=0))
                check((eastHalf.count { pixels[it]==0xffb67772.toInt() }>=6)==(east<0))
                check(pixels.size==216*64 && pixels.all { it ushr 24==255 })
                if(first==null) {
                    first=pixels
                    check(designs.add(pixels.contentHashCode()))
                } else check(first.contentEquals(pixels))
            }
        }
        check(designs.size==24)
        val rumor=journal(fresh())!!.entries(Page.GUIDE).single { it.title=="Smoke under stone" }
        check("Grove" in rumor.text && "stone roof" in rumor.text && "dry gallery" in rumor.text)
        check(rumor.links==listOf(Link.Work(1),Link.Work(2)))
        check(journal(fresh(),river=false)!!.entries(Page.GUIDE).none { it.title==rumor.title })
        check(journal(fresh())!!.entries(Page.NOW).none { it.title.startsWith("Thimblewick") })
    }

    private fun thread() {
        val flowers=IntArray(28).apply {
            intArrayOf(0x43524231,1,0,2,-19,-8,14,-18,-8,15).copyInto(this)
        }
        fun notes(river:Boolean=true)=journal(fresh(),river=river,blight=flowers)!!.entries(Page.NOW)
            .filter { it.title.startsWith("Shuttle") }
        check("-18, -8" in notes().single().text && notes().single().links==listOf(Link.Defense))
        check(notes(false).isEmpty())
        flowers[6]=15
        check("-19, -8" in notes().single().text)
        flowers[6]=1
        flowers[9]=14
        check(notes().isEmpty())
        flowers[9]=15
        flowers[1]=2
        check(notes().isEmpty())
    }

    private fun foxglove() {
        val wild=fresh()
        val bed=IntArray(28).apply { intArrayOf(0x43524231,2,1,1,89,-20,8).copyInto(this) }
        fun read()=checkNotNull(journal(wild,blight=bed))
        fun clue()=read().entries(Page.NOW).single { it.title.startsWith("Pollenveil") }
        for(brew in listOf(0,97,98,99,0)) {
            wild[16]=brew
            check(read().pollen==if(brew==98)FoxgloveInk.WAX else FoxgloveInk.VEIL)
            check(("Your Wax is warm" in clue().text)==(brew==98))
            check(clue().links==listOf(Link.Defense) && clue().pollen==read().pollen)
        }
        wild[16]=98
        bed[6]=7
        check(read().pollen==null && read().entries(Page.NOW).none { it.title.startsWith("Pollenveil") })
        bed[6]=15
        bed[1]=1
        check(read().pollen==null)
        intArrayOf(0x43524231,2,0,3,88,-20,13,89,-20,15,90,-20,13).copyInto(bed)
        fun mouse(river:Boolean=true)=journal(wild,river=river,blight=bed)!!.entries(Page.NOW)
            .filter { it.title.startsWith("Pip   ") }
        check(mouse().single().links==listOf(Link.Work(2)))
        check("89, -20" in mouse().single().text && "either" in mouse().single().text)
        check(mouse().single().pollen==FoxgloveInk.PIP_BOTH)
        check(mouse(false).isEmpty() && clue().pollen==FoxgloveInk.WAX)
        bed[6]=7
        check(mouse().single().pollen==FoxgloveInk.PIP_EAST && "east" in mouse().single().text)
        bed[6]=13
        bed[12]=7
        check(mouse().single().pollen==FoxgloveInk.PIP_WEST && "west" in mouse().single().text)
        for(print in listOf(FoxgloveInk.PIP_WEST,FoxgloveInk.PIP_EAST,FoxgloveInk.PIP_BOTH)) {
            val pixels=print.pixels()
            check(pixels.size==216*64 && pixels.all { it ushr 24==255 })
            check((pixels[15*216+55]==0xfffff8df.toInt())==(print!=FoxgloveInk.PIP_EAST))
            check((pixels[15*216+159]==0xfffff8df.toInt())==(print!=FoxgloveInk.PIP_WEST))
            check(pixels[45*216+104]==0xffffb451.toInt() && pixels.contentEquals(print.pixels()))
        }
        bed[6]=7
        check(mouse().isEmpty() && "Your Wax is warm" in clue().text)
        val a=FoxgloveInk.WAX.pixels()
        val b=FoxgloveInk.VEIL.pixels()
        check(a.size==216*64 && a.all { it ushr 24==255 } && b.all { it ushr 24==255 })
        check(a.contentEquals(FoxgloveInk.WAX.pixels()) && a.indices.count { a[it]!=b[it] }>200)
    }

    private fun gillsong() {
        val selection=roots()
        intArrayOf(-19,44,2,15,3,3,1,56620).copyInto(selection,15)
        val trees=IntArray(28)
        selection.copyInto(trees,7,15,20)
        trees[12]=selection[21]
        fun shelves(id:Int):List<TrailJournal.Note> {
            trees[13]=id
            return checkNotNull(journal(fresh(),root=selection,forest=trees)).entries(Page.NOW)
                .filter { "little shelves" in it.title }
        }
        val key=56620 or (1 shl 16)
        if(BuildConfig.MYCELITH) {
            val clue=shelves(key).single()
            check("-18, 43" in clue.text && "west of the lamp" in clue.text && clue.gills==null)
            check(clue.links==listOf(Link.Build,Link.Work(1)))
        } else check(shelves(key).isEmpty())
        check(shelves(key xor 1).isEmpty() && shelves(key or (1 shl 18)).isEmpty())

        val raw=IntArray(28)
        fun sample(zone:Int,state:Int,side:Int,x:Int= -19,y:Int=44,phase:Int=0):Velvetdeep {
            intArrayOf(0x56454c31,x,y,side,x+5*side,y-10,y-8,x-side,y-1,zone,15,phase,state).copyInto(raw,15)
            return checkNotNull(Velvetdeep.read(raw))
        }
        fun guide(v:Velvetdeep?):List<TrailJournal.Note> {
            val book=checkNotNull(journal(fresh(),velvet=v))
            check(book.entries(Page.NOW).none { it.gills!=null })
            check(book.entries(Page.RECORD).none { it.gills!=null })
            return book.entries(Page.GUIDE)
        }
        val w=GillsongInk.W
        val h=GillsongInk.H
        val designs=mutableListOf<IntArray>()
        for(zone in 1..3)for(state in intArrayOf(0,1,0x4c4f4f4d)) {
            var west:IntArray?=null
            for(side in intArrayOf(-1,1)) {
                val v=sample(zone,state,side)
                val notes=guide(v)
                val roof=notes.single { it.title.startsWith("Velvetdeep") }
                check(roof.text==v.hint && roof.links==listOf(Link.Work(1)) && roof.gills==null)
                val cards=notes.filter { it.title.startsWith("Mycelith") }
                if(!BuildConfig.MYCELITH) {
                    check(cards.isEmpty() && notes.none { it.gills!=null })
                    continue
                }
                val note=cards.single()
                check(notes.single { it.gills!=null }===note)
                val ink=checkNotNull(note.gills)
                val print=ink.pixels()
                check(ink.description in note.text && (if(side<0)"east" else "west") in ink.description)
                val bank=if(side<0)"west" else "east"
                check("three steps $bank of the stem" in note.text && "half the time" in note.text)
                check("one moss" in note.text && note.links==listOf(Link.Work(1)))
                check(listOf("Dew","Amber","Crystal")[zone-1] in ink.description)
                check(when(state) {
                    0 -> "dark"
                    1 -> "Focus"
                    else -> "silk"
                } in ink.description)
                check(print.size==w*h && print.all { it ushr 24==255 })
                // The fixed lamp, hand and cap must agree with the spoken cue on either bank.
                fun lit(x:Int,y:Int)=print[y*w+(if(side<0)w-1-x else x)]==0xfffff4c4.toInt()
                check(lit(27,42) && lit(137,37)==v.active && lit(122,26)==v.silk)
                check(designs.none { it.contentEquals(print) }) { "Repeated Mycelith plate $zone/$state/$side" }
                designs.add(print)
                if(side<0)west=print else {
                    val left=checkNotNull(west)
                    for(y in 0 until h)for(x in 0 until w)check(left[y*w+x]==print[y*w+w-1-x])
                }
                // Reusing the native page and changing the animation phase cannot alter an open book.
                for(other in listOf(v,sample(zone,state,side,phase=239),sample(zone,state,side,103,-27))) {
                    val copy=GillsongInk.from(other).pixels()
                    check(print.contentEquals(copy))
                }
                ink.pixels().fill(0)
                check(print.contentEquals(ink.pixels()) && print.first()!=0)
            }
        }
        check(designs.size==if(BuildConfig.MYCELITH)18 else 0)
        // A stale room with an invalid lamp and an empty reading both clear the illustration.
        raw[22]=raw[16]
        repeat(2) {
            val missing=Velvetdeep.read(raw)
            check(missing==null && guide(missing).none { it.gills!=null || it.title.startsWith("Mycelith") })
            raw.fill(0)
        }
    }

    fun verify() {
        gillsong()
        foxglove()
        village()
        thread()
        for(state in 0..2)for(offset in listOf(0,4))for(bite in 0..2) {
            if(offset==0 && bite!=0)continue
            val house=Homestead(42,6,3,3,IntArray(13){3},IntArray(13),offset,bite,state)
            val guide=journal(fresh(),house=house)!!
            val notes=guide.entries(Page.NOW)
            val bird=notes.singleOrNull { it.title.startsWith("Rusk") }
            check((bird==null)==(state==0))
            check(notes.any { it.title.startsWith("Sedge") }==(offset!=0))
            check(notes.count { it.portrait==TrailJournal.Portrait.SEDGE }==if(offset==0)0 else 1)
            check(notes.count { it.portrait==TrailJournal.Portrait.RUSK }==if(state==0)0 else 1)
            check(guide.entries(Page.GUIDE).single { it.title=="A fork in the sky" }.links==listOf(Link.Work(3),Link.Build))
            if(bird!=null)check(when {
                state==2 -> "diving hunters"
                bite==2 -> "amber flag"
                offset!=0 -> "twine"
                else -> "forked tail"
            } in bird.text)
            check(journal(fresh(),house=house,river=false)!!.entries(Page.NOW).none { it.title.startsWith("Rusk") })
        }
        for(offset in listOf(-6,0,2))for(phase in 0..2) {
            val house=Homestead(-74,13,1,3,IntArray(13){3},IntArray(13),offset,phase)
            fun post(river:Boolean)=journal(fresh(),river=river,house=house)!!.entries(Page.NOW)
                .singleOrNull { it.title.startsWith("Sedge") }
            val entry=post(true)
            check(journal(fresh(),house=house)!!.entries(Page.GUIDE).any { it.title=="The fish-tail flag" })
            check(journal(fresh(),house=house,river=false)!!.entries(Page.GUIDE).none { it.title=="The fish-tail flag" })
            check(post(false)==null && (entry==null)==(offset==0))
            if(entry!=null) {
                check(entry.links==listOf(Link.Work(3)))
                check((if(offset<0)"6 tiles west" else "2 tiles east") in entry.text)
                check(listOf("moving ferry","amber flag","reel in Market")[phase] in entry.text)
                check("${-74+offset}, 13" in entry.text && "Cast here" !in entry.text)
                if(phase==0)check("Stand at my post" in entry.text && "one moss" in entry.text)
            }
        }
        grazerTrail()
        homeward()
        firstTrophy()
        claimedVaults()
        horizonReports()
        val pile=IntArray(28).apply {
            this[0]=RootsPanel.QUERY; this[3]=125; this[8]=990; this[25]=97; this[27]=9
        }
        val full=pile.copyOf().apply { this[8]=999; this[25]=99 }
        check(RootsPanel.logReceipt(pile,full)=="+9 timber   /   +2 seeds")
        pile[25]=98
        check(RootsPanel.logReceipt(pile,full)=="+9 timber   /   +1 seed")
        pile[25]=99
        check(RootsPanel.logReceipt(pile,full)=="+9 timber   /   Seeds full")
        pile[27]=11
        check(RootsPanel.logReceipt(pile,full)=="+9 timber   /   Pile remains")
        pile[25]=98
        check(RootsPanel.logReceipt(pile,full)==null)
        check(RootsPanel.logReceipt(full,full)==null)
        LandmarkPaintChecks.verify()
        HighboughPaintChecks.verify()
        PrismwayPaintChecks.verify()
        StarwellPaintChecks.verify()
        VellumInkChecks.verify()
        JournalFollowChecks.verify()
        ReliquaryCueChecks.verify()
        travelSketches()
        // Unified Tiny −55, paid lamps at (13,2) and (27,2). Trip the
        // beam without losing either lamp or the other household flags.
        val fen=HorizonWindow()
        val pair=intArrayOf(HorizonWindow.MAGIC,392,264,119539712,0,0,0,0,0,0,15,6,
            0,0,0,0,0,0,-48,6,25,6,256,264,264,136,256,512)
        fun banks(tick:Long)=fen.sample(55,tick,25,tick,264) { pair.copyInto(it); true }
        val clear=banks(788)
        check(clear.filter { it.linked }.map { it.slot }==listOf(3,8))
        check(clear.none { it.home })
        check(clear.last().account().contains("Prismway lit") && !clear.last().forPage(false).linked)
        pair[27]=256
        val occluded=banks(789)
        check(occluded.none { it.linked } && occluded.last().home && occluded.last().restored)
        pair[27]=512
        pair[2]=8
        check(banks(790)===occluded)
        pair[2]=264
        pair[20]=26
        check(banks(791)===occluded)
        pair[20]=25
        check(banks(794).last().linked)
        // The column stays fixed while taking off and landing. Only Rust
        // can arm the glint. Never carry protection through a failed read.
        var guardReads=0
        fun standing(time:Long,grounded:Boolean,ok:Boolean=true)=
            fen.sample(55,time,25,794,264,grounded) {
                guardReads++
                pair.copyInto(it)
                ok
            }
        pair[27]=1536
        check(standing(795,true).count { it.guarded }==2)
        check(standing(796,true).last().guarded && guardReads==1)
        pair[27]=512
        check(standing(797,false).none { it.guarded } && guardReads==2)
        pair[27]=1536
        val landed=standing(798,true)
        check(landed.last().guarded && !landed.last().forPage(false).guarded)
        check(standing(799,false,false).none { it.guarded })
        check(standing(800,true).last().guarded)
        pair[27]=1024
        check(standing(801,false).none { it.guarded })
        check(fen.sample(56,1,25,0,0,true) { false }.isEmpty())
        BellPaintChecks.verify()
        WreckPaintChecks.verify()
        WindCrossingChecks.verify()
        val ink=LandmarkInk()
        for(v in 0..7) {
            val shapes=mutableSetOf<Int>()
            for(i in 0..8) {
                val sign=HorizonMark(i,12,7,v,false,false,0)
                val clue=ink.impress(sign)
                check(shapes.add(clue.contentHashCode()))
                val otherCoast=sign.copy(x=-3833,y=-45)
                check(clue.contentEquals(ink.impress(otherCoast)))
                val lit=sign.copy(known=true,restored=true,home=true,socket=-1)
                check(clue.contentEquals(ink.impress(lit.forPage(false))))
                val visited=ink.impress(sign.copy(known=true))
                check(!visited.contentEquals(clue) && !visited.contentEquals(ink.impress(lit)))
                check(visited.contentEquals(ink.impress(otherCoast.copy(known=true))))
                check(ink.impress(lit).contentEquals(ink.impress(lit.copy(x=-3833,y=-45))))
                check(clue.any { it==0xffff7151.toInt() } && clue.any { it==0xff81ffe4.toInt() })
            }
        }
        val press=Link.Recipe(Plan.PRESS_STONE)
        val pick=Link.Recipe(Plan.MOSSBOUND_PICK)
        for(kind in 0..3)for(earth in 0..7)for(stone in 0..4) {
            val p=fresh(kind).apply {
                this[8]=80
                if(stone>=3) {
                    if(kind==0) {this[9]=81;this[26]=82} else this[9]=99
                }
            }
            val copy=p.copyOf()
            val book=checkNotNull(journal(p,earth,stone))
            val entries=book.entries(Page.NOW)
            if(kind!=0){
                check(entries.first().title=="Make your own trail")
                check(Link.Build in entries.first().links && Link.Map in entries.first().links)
                check("Chime" !in entries.first().text)
            }
            val note=entries[if(kind==0)0 else 1]
            check(book.introduction && Link.Work(0) in note.links)
            check((press in note.links)==(stone<3))
            if(stone<3) {
                check("Cut down" in note.text && "$stone of 3" in note.title)
                val short=(3-stone)*2-earth
                if(short>0)check("$short more earth" in note.text)
                else check("more earth" !in note.text)
                val count=minOf(3-stone,earth/2)
                check(("press $count stone" in note.text)==(count>0))
            } else if(kind==0) {
                check("Chime / Null" in note.text && "Chime / Rot" in note.text && "permanent" in note.text)
            } else check("Awaken Chime" in note.text && "permanent" !in note.text)
            check(p.contentEquals(copy))
        }
        check("Awaken Chime" !in journal(fresh(),stone=3)!!.entries(Page.NOW)[1].text)
        val awake=fresh().apply { this[22]=1;this[13]=16;this[15]=1 }
        val first=journal(awake)!!
        check(!first.introduction && first.entries(Page.NOW).first().title=="Reed Regent")
        check(first.entries(Page.NOW).any { "16 tiles east" in it.text })
        check(first.entries(Page.NOW).any { press in it.links })
        check(first.entries(Page.GUIDE).any { pick in it.links })
        val station=awake.copyOf().apply {this[11]=1;this[26]=85}
        check("ready here" in journal(station,stone=1)!!.entries(Page.NOW).first().text)
        val won=awake.copyOf().apply { this[12]=1;this[23]=1 }
        val record=journal(won,upgraded=true)!!
        check(record.entries(Page.NOW).first().title=="Unstruck Bell")
        check(record.entries(Page.RECORD).any { "Marsh Seal" in it.title })
        check(record.entries(Page.RECORD).any { "Mossbound" in it.text })
        check(record.entries(Page.GUIDE).none { pick in it.links })
        check(record.entries(Page.GUIDE).any { "Windlass" in it.text && Link.Work(5) in it.links })
        check(record.entries(Page.GUIDE).any { "Traces" in it.title && Link.Map in it.links })
        val older=journal(fresh(0),river=false)!!
        check(older.entries(Page.GUIDE).flatMap { it.links }.none { it==Link.Work(4) || it==Link.Work(5) })
        val orchard=NightHeading("Grove",'1',-17,-1,0)
        val hidden=NightHeading("Private",'2',649,80,0)
        val report=SiteSurvey(1,orchard,listOf(orchard,hidden))
        val history=journal(won,sites=report)!!.entries(Page.RECORD)
        check(history.any { Link.Map in it.links && "-17, -1" in it.text })
        check(history.none { "649" in it.text || "Private" in it.text })
        val home=roots().apply { this[17]=1; this[18]=-31; this[19]=10 }
        val market=roots().apply {
            this[13]=1;this[21]=48;this[22]=-21;this[27]=129 or (1 shl 22)
        }
        val stores=NightStores.from(market,home,null,null)
        val town=journal(won,stores=stores)!!
        check(town.entries(Page.GUIDE).any { "-31, 9" in it.text })
        check(town.entries(Page.GUIDE).any { "Ivy the healer" in it.text })
        check(town.entries(Page.NOW).any { "48, -21" in it.text && Link.Work(3) in it.links })
        val seals=awake.copyOf().apply { this[12]=192;this[23]=2 }
        check(journal(seals)!!.entries(Page.NOW).none { "crystal" in it.text })
        seals[22]=9
        val dual=journal(seals)!!.entries(Page.NOW).single { it.title=="The ripe seam" }
        check("one crystal" in dual.text && "one amber" in dual.text && "gives both" in dual.text)
        for(kind in 1..2) {
            val single=seals.copyOf().apply {this[24]=kind;this[23]=1;this[12]=if(kind==1)64 else 128}
            val hint=journal(single)!!.entries(Page.NOW).single { it.title=="The ripe seam" }
            check(("one crystal" in hint.text)==(kind==1) && ("one amber" in hint.text)==(kind==2))
            check("gives both" !in hint.text)
        }
        val end=awake.copyOf().apply { this[12]=1023;this[23]=8;this[22]=25 }
        check(journal(end)!!.entries(Page.NOW).first().title==NightfallEnding.CONVERGENCE.title)
        check(journal(end)!!.entries(Page.RECORD).flatMap { it.links }.filterIsInstance<Link.Hunt>().size==10)
        for((index,value) in listOf(0 to 0,14 to 3,26 to 90,12 to 1000,23 to 0,24 to 0,24 to 1,24 to 2,22 to 0)) {
            check(journal(end.copyOf().apply {this[index]=value})==null)
        }
        check(journal(awake,session=0)==null && journal(awake,expedition=false)==null)
        check(journal(awake,root=roots().apply {this[7]=0})==null)
        println("TRAIL_JOURNAL_PASS 160 opening inventories, legacy choice, press and pick links, both harvests, ten relics, sealed pages, fog, home, recovery")
    }
}
