// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Detached receipts only. No edit is sent and no slot is opened. */
internal object MarketDeskChecks {
    fun stall(vararg offers:Int,copper:Long=300):Pair<IntArray,IntArray> {
        val page=IntArray(28).apply {
            this[0]=0x52525431;this[1]=797;this[2]=1
            offers.copyInto(this,3)
            this[7]=100;this[8]=8;this[9]=30;this[10]=8190
            this[11]=copper.toInt();this[12]=(copper ushr 32).toInt()
            this[14]=8188;this[15]=(copper/1_000_000).toInt()
            this[16]=(copper/10_000%100).toInt();this[17]=(copper/100%100).toInt()
            this[18]=(copper%100).toInt();this[26]=32;this[27]=1
        }
        val details=IntArray(28).apply {
            page.copyInto(this,0,0,3)
            this[3]=8192;this[4]=999;this[5]=4;this[6]=2;this[7]=12;this[8]=7
            this[14]=100;this[15]=-40;this[16]=-10;this[17]=800;this[18]=-150
            this[23]=-20;this[24]=125;this[27]=44
        }
        return page to details
    }

    fun verify() {
        val (p,q)=stall(163,164,165,166,copper=4_294_967_303L)
        val book=checkNotNull(MarketBook.read(p,q))
        check(book.balance==4_294_967_303L && book.denomination(0)==4294)
        check(book.price(166)==800L && book.price(164)==-40L && book.order(167)==null)
        val action=checkNotNull(book.order(166))
        check(action.revision==797 && action.verb==166 && action.matches(p,q))
        for(i in 0..27) {
            check(!action.matches(p.copyOf().apply { this[i]++ },q))
            check(!action.matches(p,q.copyOf().apply { this[i]++ }))
        }
        check(!action.matches(p,null) && !action.matches(p,IntArray(1)))
        check(!MarketOrder(book,176).matches(p,q))
        check(MarketBook.read(p,null)==null && MarketBook.read(p,IntArray(28))==null)
        check(MarketBook.read(p.copyOf(27),q)==null)
        check(MarketBook.read(p,q.copyOf().apply { this[1]++ })==null)
        check(MarketBook.read(p,q.copyOf().apply { this[15]=40 })==null)
        check(MarketBook.read(p,q.copyOf().apply { this[6]++ })==null)
        check(MarketBook.read(p.copyOf().apply { this[3]=177 },q)==null)
        check(MarketBook.read(p.copyOf().apply { this[18]++ },q)==null)
        val before=p.copyOf()
        p[8]++
        check(!action.matches(p,q) && action.matches(before,q))
        val (poor,rates)=stall(163,copper=3)
        val limited=checkNotNull(MarketBook.read(poor,rates))
        check(limited.unavailable(164)=="Need 37 more copper")
        check(limited.order(164)==null && limited.order(166)==null)
        poor[10]=1;rates[6]=8191
        check(MarketBook.read(poor,rates)?.unavailable(165)=="Make room for 2 earth")
        poor[14]=0;rates[5]=8192
        check(MarketBook.read(poor,rates)?.unavailable(164)=="Lumen stack full")
        val (home,terms)=stall(172,163,164,176)
        home[27]=129 or (4 shl 22);home[7]=29
        terms[9]=70;terms[10]=60;terms[14]=120;terms[15]=-25;terms[16]=-8;terms[17]=960
        val residents=checkNotNull(MarketBook.read(home,terms))
        check(residents.price(164)==-25L && residents.trader(164)==MarketKeeper.WICK)
        check(residents.trader(172)==MarketKeeper.IVY && "70" in residents.description(172))
        check(residents.trader(163)==MarketKeeper.BRAN && residents.order(166)==null)
        // Seed 1963716225. The same safe home before and after fitting four
        // loft boards. A review from one visit cannot spend on the other.
        val early=intArrayOf(1381127217,520461076,1,163,164,165,166,100,14,30,8191,80,0,0,8192,
            0,0,0,80,238,-20,0,0,0,0,0,32,129)
        val earlyPrices=intArrayOf(1381127217,520461076,1,8192,999,0,1,0,0,0,0,0,0,0,
            100,-40,-10,1400,-150,0,0,0,0,-20,125,0,0,44)
        val later=intArrayOf(1381127217,1739213932,1,163,164,165,166,100,10,30,8191,80,0,0,8192,
            0,0,0,80,238,-20,0,0,0,0,0,32,16777345)
        val laterPrices=intArrayOf(1381127217,1739213932,1,8192,999,0,1,0,0,0,0,0,0,0,
            120,-25,-8,1200,-150,0,0,0,0,-20,125,0,0,44)
        val empty=checkNotNull(MarketBook.read(early,earlyPrices))
        val settled=checkNotNull(MarketBook.read(later,laterPrices))
        check(empty.price(166)==1400L && settled.price(166)==1200L)
        check(empty.price(165)==-10L && settled.price(165)==-8L)
        check(empty.trader(163)==MarketKeeper.HOME && settled.trader(163)==MarketKeeper.BRAN)
        check(empty.order(164)?.matches(later,laterPrices)==false && MarketBook.read(later,earlyPrices)==null)
        for(v in 160..176) {
            val (live,detail)=stall(v)
            if(v==160 || v==168)live[7]=0
            val menu=checkNotNull(MarketBook.read(live,detail))
            check(menu.shelves.any { v in menu.entries(it) })
            check(menu.order(v)?.matches(live,detail)==true && menu.unavailable(v)==null)
            check(menu.title(v).isNotBlank() && menu.description(v).isNotBlank() && menu.stock(v).isNotBlank())
        }
    }
}
