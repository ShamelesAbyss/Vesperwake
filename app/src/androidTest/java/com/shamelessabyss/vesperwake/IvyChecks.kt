// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog

internal object IvyChecks {
    fun verify() {
        val stock=BackpackCatalog.fromStock(0,1,0,0,false)
        val trail=IntArray(28).apply { this[27]=0x54524c31 }
        fun history(kind:Int,seals:Int=0)=IntArray(28).apply {
            this[0]=0x574c4431
            this[12]=seals
            if(seals!=0)this[22]=1
            this[23]=Integer.bitCount(seals and 255)
            this[24]=kind
        }
        fun visit(wild:IntArray,boards:Int=2,sid:Long=7,quote:LanternOrders?=null,
                  coins:Int=83,life:Int=66):String? {
            val market=IntArray(28).apply {
                this[0]=RootsPanel.QUERY
                this[7]=life
                this[11]=coins
                this[27]=129 or (boards shl 22)
            }
            val stores=NightStores.from(market,null,null,null,session=sid)
            val road=WaterRoad(trail,7,wild,RootsPanel(3,market,IntArray(0),IntArray(0)))
            val before=wild.copyOf()
            val words=IvyNotes.read(road,stores,quote,stock,HuntGuide(road,stock))
            check(before.contentEquals(wild))
            return words
        }
        fun line(kind:Int,seals:Int=0)=checkNotNull(visit(history(kind,seals)))
        val nullbloom=line(1)
        val rot=line(2)
        check("Choir" in nullbloom && "Lumen" in nullbloom && "Saint" !in nullbloom)
        check("Saint" in rot && "moss" in rot && "Choir" !in rot)
        check("Choir" in line(3) && "Saint" in line(3) && "Spores" in line(3,64) && "Fracture" in line(3,128))
        for(kind in 2..3) {
            val wax=history(kind).apply { this[16]=98 }
            check("gold pollen" in checkNotNull(visit(wax)))
            check(visit(wax,boards=1)==null && visit(wax,sid=9)==null)
            wax[16]=97
            check(visit(wax)==line(kind))
        }
        val both=history(3,192)
        val quiet=line(3,192)
        val lines=listOf(line(0),nullbloom,rot,line(3),line(1,64),line(2,128),line(3,64),line(3,128),quiet)
        check(lines.distinct().size==lines.size && lines.all { it.length<=100 && '\n' !in it })
        check(line(3,1)==line(3) && line(3,0x3ff)==quiet)
        check(visit(both,life=100)==quiet && visit(both,sid=8)==null && visit(both,life=0)==null)
        for(boards in 0..1)check(visit(both,boards)==null)
        for((index,value) in listOf(0 to 0,14 to 1,26 to 90,22 to 0,23 to 1,24 to 1,24 to 2,24 to 4))
            check(visit(both.copyOf().apply { this[index]=value })==null)

        val shaded=checkNotNull(LanternOrders.read(LanternOrderChecks.sample().apply { this[14]=0;this[21]=-2 }))
        val care=shaded.offers[1]
        check("your tree" in checkNotNull(visit(both,6,quote=shaded)))
        check(visit(both,6,quote=shaded,coins=82)==quiet && visit(both,2,quote=shaded)==quiet)
        check(shaded.accepts(care) && care.verb==276 && care.deal=="Restore 34 life for 1 moss")
        println("IVY_NOTES_PASS afflictions, both seal orders, live bower, stale visits and duel guards")
    }
}
