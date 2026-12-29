// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object LanternOrderChecks {
    fun sample(shift:Int=1):IntArray=intArrayOf(
        0x48534531,12,6,275,276,277,shift,66,2,2,1,4,0,
        if(shift==1)69 else 72,if(shift==2)8 else 12,if(shift==3)280 else 260,83,0
    ).copyOf(28)

    private fun bowerCare() {
        // The only zero-copper commission. Wick and Bran keep their prices.
        for(dx in (-12..12).filter { it!=0 })for(shift in 1..3) {
            val page=sample(shift).apply {
                this[3]=0;this[18]=3;this[16]=0
                this[14]=0;this[21]=dx
            }
            val quote=checkNotNull(LanternOrders.read(page))
            val care=quote.offers[1]
            check(care.deal=="Restore 34 life for 1 moss" && quote.accepts(care))
            check((if(dx>0)"east" else "west") in care.advice && "copper" in care.advice)
            check(!quote.accepts(checkNotNull(LanternOrders.read(page)).offers[1]))
            for((i,bad) in listOf(21 to 0,21 to 13,21 to -13,21 to Int.MIN_VALUE,
                14 to 12,13 to 0,15 to 0,10 to 0,7 to 100,2 to 1,22 to 1))
                check(LanternOrders.read(page.copyOf().apply {this[i]=bad})==null)
            page[4]=0;page[10]=0;page[19]=2
            val missing=checkNotNull(LanternOrders.read(page)).offers[1]
            check(!missing.ready && "moss" in missing.advice.lowercase())
            page[7]=100;page[19]=4
            check("full life" in checkNotNull(LanternOrders.read(page)).offers[1].advice)
        }
        println("BOWER_CARE_PASS 72 shifts and offsets, no copper, stale or invalid terms, full health, missing moss")
    }

    fun verify() {
        bowerCare()
        for(shift in 1..3) {
            val p=sample(shift)
            val book=checkNotNull(LanternOrders.read(p))
            check(book.worker==NightStores.Trader.entries[shift-1] && book.revision==12)
            check(book.offers.map {it.verb}==listOf(275,276,277))
            check(book.offers.all(book::accepts))
            check(book.offers[1].deal.contains("34 life"))
            check(book.offers[0].advice.contains("boat"))
            check(!book.accepts(LanternOrders.read(p)!!.offers.first()))
            p.fill(0)
            check(book.offers.all(book::accepts) && book.copper==83L)
        }
        for(n in 0..5) {
            val page=sample().apply {
                this[2]=n
                this[12]=4
                for((i,trader) in NightStores.Trader.entries.withIndex()) {
                    if(trader.boards>n){this[i+3]=0;this[i+18]=1}
                }
            }
            val shelf=checkNotNull(LanternOrders.read(page))
            for(item in shelf.offers)check(shelf.accepts(item)==(item.person.boards<=n))
        }
        val low=sample().apply {
            this[3]=0;this[18]=3;this[16]=67
            this[4]=0;this[19]=4;this[7]=100
            this[5]=0;this[20]=2;this[8]=1
        }
        val declined=checkNotNull(LanternOrders.read(low))
        check(declined.offers.none(declined::accepts))
        check("2 copper" in declined.offers.first().advice && "full life" in declined.offers[1].advice)
        val limit=sample().apply {this[16]=-1;this[17]=499999;this[5]=0;this[20]=6}
        check(LanternOrders.read(limit)?.copper==2147483647999999L)
        for((slot,bad) in listOf(0 to 0,1 to -1,2 to 7,3 to 276,4 to 0,5 to 275,
            6 to 0,6 to 4,7 to 100,8 to 1,9 to 1,10 to 0,11 to 8190,12 to 33,
            13 to 0,14 to 0,15 to -1,16 to 0,17 to 500000,18 to 1,19 to 4,20 to 1,21 to 1,27 to 3))
            check(LanternOrders.read(sample().apply {this[slot]=bad})==null)
        check(LanternOrders.read(sample().copyOf(27))==null)
        println("HOUSE_OFFERS_PASS three shifts, seven loft states, capacity limits and frozen quotes")
    }
}
