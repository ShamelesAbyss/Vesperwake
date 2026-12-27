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
                        root:IntArray=roots(),expedition:Boolean=true):TrailJournal? {
        val trail=IntArray(28).apply { if(expedition)this[27]=0x54524c31; this[10]=3 }
        val flow=IntArray(28).apply { if(river)this[9]=3 }
        val stock=BackpackCatalog.fromStock(earth,0,stone,0,upgraded)
        val road=WaterRoad(trail,session,p,RootsPanel(0,root,IntArray(0),IntArray(0),flow),sites)
        return TrailJournal.read(road,stock,stores,HuntGuide(road,stock))
    }

    fun verify() {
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
            val note=book.entries(Page.NOW).first()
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
        check("Awaken Chime" !in journal(fresh(),stone=3)!!.entries(Page.NOW).first().text)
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
