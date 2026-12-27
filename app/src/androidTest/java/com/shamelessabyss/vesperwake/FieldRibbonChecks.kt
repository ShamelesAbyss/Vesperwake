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
        p[3]=173
        check(FieldRibbon.forPage(page(3))!!.items.none { it.label.startsWith("Cook") })
        p[3]=0
        p[27]=1
        check(FieldChoice.nearby(p)==FieldChoice.TRADE)
        p[27]=256
        p[7]=0
        check(FieldRibbon.forPage(page(3))==null && FieldChoice.nearby(p)==0 && !FieldChoice.fishingHere(trail))
    }
}
