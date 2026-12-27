// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Tile

internal object FieldRibbonChecks {
    fun verify(){
        val a=IntArray(28).apply{this[27]=0x54524c31}
        val p=IntArray(28).apply{this[0]=RootsPanel.QUERY;this[7]=80;this[3]=124;this[4]=125}
        fun page(id:Int)=RootsPanel(id,p,IntArray(0),IntArray(0))
        val road=WaterRoad(a,999,IntArray(28),page(0))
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
        p[3]=173
        check(page(3).status.startsWith("Sell cooked fish"))
        check(FieldRibbon.forPage(page(3))!!.items.none { it.label.startsWith("Cook") })
        p[3]=0
        p[27]=1
        check(FieldChoice.nearby(p)==FieldChoice.TRADE)
        p[27]=256
        p[7]=0
        check(FieldRibbon.forPage(page(3))==null && FieldChoice.nearby(p)==0 && !FieldChoice.fishingHere(trail))
    }
}
