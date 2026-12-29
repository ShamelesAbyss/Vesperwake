// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Tile

internal object FieldRibbonChecks {
    fun verify(){
        val a=IntArray(28).apply{this[27]=0x54524c31}
        val p=IntArray(28).apply{this[0]=RootsPanel.QUERY;this[7]=80;this[3]=124;this[4]=125}
        fun page(id:Int)=RootsPanel(id,p,IntArray(0),IntArray(0))
        val road=WaterRoad(a,999,IntArray(28),page(0))
        check(road.quietField(false) && !road.quietField(true))
        check(FieldRibbon.forPage(page(0))==null)
        check(FieldChoice.best(road,Tile.AIR,false,false,0)==FieldChoice.GROVE)
        check(FieldChoice.best(road,Tile.EARTH,false,true,13,validBuild=true)==FieldChoice.BUILD)
        check(FieldChoice.best(road,Tile.AIR,false,false,13)==FieldChoice.TRADE)
        check(FieldChoice.best(road,Tile.AIR,true,false,13)==0)
        val keys=FieldRibbon.forPage(page(1))!!
        check(keys.items.map{it.label}==listOf("Trail","Chop","Take logs"))
        check(keys.side(0f)==10 && keys.side(.5f)==6 && keys.side(1f)==7)
        p[3]=163;p[4]=165;p[5]=169;p[6]=172
        check(FieldChoice.nearby(p)==FieldChoice.FISH)
        check(FieldRibbon.forPage(page(3))!!.items.map{it.side}==listOf(10,8))
        p.fill(0,3,7)
        val offer=IntArray(28).apply {
            this[0]=0x574c4431;this[8]=80;this[9]=99;this[11]=7;this[24]=3;this[26]=85
        }
        val free=WaterRoad(a,999,offer,page(0))
        check(!free.quietField(false) && free.permits(5) && free.permits(4))
        for(phase in 1..5) {
            val live=offer.copyOf().apply {
                this[14]=phase;this[26]=90;this[9]=if(phase==1)87 else 0
                this[8]=when(phase){1->86;3->88;4->89;5->91;else->0}
            }
            val fight=WaterRoad(a,999,live,page(0))
            check(fight.roots==null && fight.scenery?.page==0)
            check(!fight.quietField(false) && !fight.quietField(true))
            check(fight.permits(5) && fight.command(5)=="Withdraw")
            check(fight.permits(4)==(phase==1))
            check(fight.permits(3)==(phase!=2))
        }
        val inspect=FieldChoice.best(free,Tile.AIR,false,false,0)
        check(free.firstHunt && inspect==FieldChoice.HUNT_SITE)
        check(FieldChoice.label(free,inspect)=="Hunt site" && free.command(5)=="Call Hollow Choir")
        check(free.permits(5) && free.permits(4) && free.command(4)=="Awaken Chime")
        check("Pay on claim" in free.status().orEmpty())
        check(FieldChoice.best(free,Tile.AIR,false,false,FieldChoice.FISH)==FieldChoice.FISH)
        check(FieldChoice.best(free,Tile.EARTH,false,true,0,validBuild=true)==FieldChoice.BUILD)
        val quiet=WaterRoad(a,999,offer.copyOf().apply { this[8]=0;this[11]=0;this[26]=94 },page(0))
        check(!quiet.firstHunt && FieldChoice.best(quiet,Tile.AIR,false,false,0)==FieldChoice.ROSE)
        check(quiet.command(5)=="Set lamp" && quiet.permits(5))
        p[27]=256
        val bank=FieldChoice.nearby(p)
        check(bank==FieldChoice.FISH)
        check(!FieldChoice.fishingHere(page(0)) && !FieldChoice.fishingHere(page(1)))
        val trail=RootsPanel(0,p,IntArray(0),IntArray(0),siteHint=bank)
        check(FieldChoice.fishingHere(trail))
        check(FieldRibbon.forPage(page(3))!!.items.map { it.label }==listOf("Trail"))
        // The true purse and the denomination breakdown are different
        // readings of the same Rust page. A quote never looks like payment.
        p[11]=125;p[17]=1;p[18]=25
        check(page(3).detail.endsWith("1B  25C"))
        check(page(3).status=="125 copper  /  Bring 1 moss for bait")
        check(road.status()!="125 copper  /  Bring 1 moss for bait")
        p[3]=169;p[27]=256 or 2048
        val fishing=WaterRoad(a,999,IntArray(28),page(3))
        check(fishing.status()=="125 copper  /  1 moss per catch, faster in rain")
        p[11]=-1;p[12]=1
        check(page(3).status=="8589934591 copper  /  1 moss per catch, faster in rain")
        p[11]=0;p[12]=0
        check(page(3).status.startsWith("0 copper"))
        p[27]=256 or 512
        check(page(3).status.startsWith("Wait for the bite"))
        p[27]=256 or 1024
        check(page(3).status.startsWith("Reel for lamp oil"))
        p[27]=256
        p[7]=100;p[8]=1 // Cooked sale, with one log.
        p[3]=173
        check(page(3).status.startsWith("Sell cooked fish"))
        check(FieldRibbon.forPage(page(3))!!.items.none { it.label.startsWith("Cook") })
        p[3]=0
        // Use the real Market verbs, never the Grove word on closed Trail.
        val quote=p.copyOf().apply {
            this[7]=100
            this[27]=256 or 512 or 2048 or (3 shl 12) or (1 shl 15)
        }
        fun line(word:Int,open:Boolean=false)=RootsPanel(if(open)3 else 0,if(open)quote else p,
            IntArray(0),IntArray(0),castX=word,tide=quote)
        val wild=IntArray(28)
        fun field(word:Int)=WaterRoad(a,999,wild,line(word)).status()
        check(field(601)?.startsWith("Wait for the bite")==true && line(609).lineHint==null)
        quote[27]=quote[27] or 1024
        quote[3]=170
        quote[4]=173
        check(line(608).lineHint==null && line(0).lineHint==null)
        for(word in 609..612) {
            check(field(word)=="Bite!   Fish +1 Lumen   /   Market +125C")
            check(line(word,true).status=="Bite!   Reel +1 Lumen   /   Market +125C")
        }
        check(FieldRibbon.forPage(line(609,true))!!.items.map { it.label }==listOf("Trail","Reel +1 Lumen"))
        wild[20]=-1
        check(field(609)?.startsWith("Loose footing")==true)
        wild[20]=0
        quote[4]=171
        check(field(609)?.endsWith("Cook to heal")==true)
        quote[3]=0
        check(field(609)?.contains("Lumen")==false)
        quote[4]=173
        check(field(609)?.endsWith("125C for cooked fish")==true)
        // Trail's Grove count still says one log. The live Market page
        // owns both the price and the choices shown on the fishing line.
        quote[7]=42;quote[8]=0
        check(field(609)?.endsWith("25C for fresh fish")==true)
        check(line(609,true).label(7)=="Fresh +25C = 25")
        check(FieldRibbon.forPage(line(609,true))!!.items.single().label=="Trail")
        quote[3]=170
        for(word in 609..612) {
            check(field(word)=="Bite!   Fish +1 Lumen   /   Market +25C")
            check(line(word,true).status=="Bite!   Reel +1 Lumen   /   Market +25C")
        }
        check(FieldRibbon.forPage(line(609,true))!!.items.map { it.label }==listOf("Trail","Reel +1 Lumen"))
        quote[4]=0
        check(field(609)?.contains("Market")==false)
        quote[27]=256
        check(line(609).lineHint==null)
        p[27]=1
        check(FieldChoice.nearby(p)==FieldChoice.TRADE)
        p[27]=256
        p[7]=0
        check(FieldRibbon.forPage(page(3))==null && FieldChoice.nearby(p)==0 && !FieldChoice.fishingHere(trail))
    }
}
