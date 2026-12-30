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

    private fun paidBeacon() {
        val (bank,q)=stall(175)
        val lamp=1 shl 26
        val tide=256 or 512 or 1024 or 2048 or (2 shl 17) or (1 shl 19)
        bank[27]=tide or lamp
        val book=checkNotNull(MarketBook.read(bank,q))
        check("beacon" in book.description(175) && "Lumen" !in book.stock(175))
        check("green line" in book.description(169))
        val offer=checkNotNull(book.order(175))
        check("1 moss" in OceanLine.hint(bank) && "Lumen" !in OceanLine.hint(bank))
        check(OceanLine.beacon(bank[27]) && !OceanLine.lantern(bank[27]))
        check(!OceanLine.beacon(lamp) && !OceanLine.beacon(lamp or 256 or (1 shl 17)))
        check(!OceanLine.beacon(bank[27] or (1 shl 20)))
        val dark=bank.copyOf().also { it[27]=tide }
        check(!offer.matches(dark,q) && "Lumen" in OceanLine.hint(dark))
        check("one Lumen" in checkNotNull(MarketBook.read(dark,q)).description(175))
        val batch=LumenQuadBatch(79,64)
        OceanLine.draw(bank[27],batch,32f,32f,32f,90L,4)
        check(batch.count in 1..15 && batch.dropped==0)
        println("SIGHTGLASS_MARKET_PASS lit and unlit tariffs, stale review, region, line and 15-quad cap")
    }

    private fun fishingLamp() {
        val (shore,q)=stall(169)
        val lamp=1 shl 25
        shore[27]=256 or 2048 or lamp
        val book=checkNotNull(MarketBook.read(shore,q))
        check("half the time" in book.description(169))
        val plan=checkNotNull(book.order(169))
        val normal=shore.copyOf().also { it[27]=it[27] xor lamp }
        check(!plan.matches(normal,q) && "half the time" !in checkNotNull(MarketBook.read(normal,q)).description(169))
        check(!OceanLine.lantern(lamp) && !OceanLine.lantern(shore[27] or (1 shl 17)))
        val panel=RootsPanel(3,shore,IntArray(0),IntArray(0))
        check(panel.boards==0 && "Half the wait" in panel.status)
        fun draw(bits:Int,room:Int,tick:Long):LumenQuadBatch {
            val b=LumenQuadBatch(room+64,64)
            OceanLine.draw(bits,b,64f,32f,32f,tick)
            check(b.dropped==0 && b.count==b.attempted)
            for(i in 0 until b.count) {
                val j=16*i
                check(b.floats[j]>=48f && b.floats[j+2]<=80f &&
                    b.floats[j+1]>=32f && b.floats[j+3]<=40f)
            }
            return b
        }
        check(draw(shore[27],7,0).count==0)
        val hooked=shore[27] or 512
        check(draw(hooked,6,0).count==0 && draw(hooked xor lamp,7,0).count==0)
        for(tick in 0L..119L) {
            val idle=draw(hooked,7,tick)
            val bite=draw(hooked or 1024,7,tick)
            check(idle.count==7 && bite.count==7 && bite.floats[1]<idle.floats[1])
        }
        // Bank (-3,-2), signed float offset (+1,-1). The fractional camera
        // projects the water cell at x=148..180, y=60..92 on a 256x192 pane.
        val ids=ShortArray(25) { -1 }
        val trail=IntArray(28).apply { this[27]=0x54524c31 }
        val wild=IntArray(28).apply { this[0]=0x574c4431 }
        val road=WaterRoad(trail,1L,wild,panel)
        fun projected(cx:Double=-2.625,cy:Double=-1.875,room:Int=40,tick:Long=0L):LumenQuadBatch {
            val b=LumenQuadBatch(room+64,64)
            road.manifestation(b,128f,96f,cx,cy,32f,-2.5,-2.72,tick,ids,-4,-4,5)
            check(b.dropped==0 && b.count==b.attempted)
            return b
        }
        val cast=hooked or (3 shl 12)
        shore[27]=cast
        for(fill in 4..15) {
            ids[7]=(0x6100 or (239+fill)).toShort()
            val surface=92f-32f*(fill/15f)
            val line=projected()
            check(line.count==28)
            check(kotlin.math.abs(line.floats[16*16+1]+32f*.32f-surface)<.001f)
            for(i in 21 until 28) {
                val j=i*16
                check(line.floats[j]>=148f && line.floats[j+2]<=180f &&
                    line.floats[j+1]>=surface && line.floats[j+3]<=92f)
            }
        }
        ids[7]=0x41ff // full natural water without a measured pool
        check(projected().count==28 && projected(room=27).count==21)
        check(projected(cx=2.0625).count==0 && projected(cx=-5.0625).count==0)
        check(projected(cy=.03125).count==0 && projected(cy=-5.03125).count==0)
        for(invalid in listOf(-1,0x61f2,0x62ff,0x4101)) {
            ids[7]=invalid.toShort()
            check(projected().count==0)
        }
        ids[7]=0x61f3 // 4/15, the shallowest admitted fill
        shore[27]=cast or 1024
        for(tick in 0L..119L) {
            val line=projected(tick=tick)
            check(line.count==28)
            for(i in 21 until 28)
                check(line.floats[i*16+1]>=92f-32f*4/15 && line.floats[i*16+3]<=92f)
        }
        // A deep-water embellishment also requires its second submerged cell.
        shore[27]=(cast xor lamp) or (1 shl 17)
        check(projected().count==21)
        ids[12]=0x41ff
        check(projected().count==36 && projected(cy=-4.03125).count==21)
    }

    private fun minnow() {
        val (bank,q)=stall(169)
        val shade=1 shl 19
        val lamp=1 shl 25
        val offer=256 or 2048 or shade
        bank[27]=offer
        val book=checkNotNull(MarketBook.read(bank,q))
        val order=checkNotNull(book.order(169))
        check("Shaded bank" in book.location && book.title(169)=="Cast line")
        check("3 extra seconds" in book.description(169) && "one moss" in book.description(169))
        val panel=RootsPanel(3,bank,IntArray(0),IntArray(0))
        check("+3s to reel" in panel.status && panel.label(6)=="Cast line")
        bank[27]=offer xor shade
        check(!order.matches(bank,q) && !OceanLine.shaded(bank))
        bank[27]=offer or lamp
        val both=checkNotNull(MarketBook.read(bank,q))
        check("half the time" in both.description(169) && "3 extra seconds" in both.description(169))
        check("Half the wait" in panel.status && "Shade +3s" in panel.status)
        for(conflict in listOf(256,512,1024,2048,1 shl 12,1 shl 17,2 shl 17,1 shl 29,1 shl 30)) {
            bank[27]=offer xor conflict
            check(!OceanLine.shaded(bank))
        }
        bank[27]=offer
        bank[3]=0
        check(!OceanLine.shaded(bank) && !OceanLine.shaded(IntArray(0)))
        val cast=offer or 512 or (3 shl 12)
        bank[27]=cast
        check(OceanLine.shaded(bank) && "Close Market" in checkNotNull(MarketBook.read(bank,q)).location)
        for(conflict in listOf(256,1 shl 12,4 shl 12,3 shl 15,1 shl 17,2 shl 17,1 shl 29)) {
            check(!OceanLine.shaded(bank.copyOf().apply { this[27]=cast xor conflict }))
        }
        // Negative bank coordinates. Check the float's actual foreground
        // projection and the same HUD reserve used for the lamp and crab.
        val water=ShortArray(35){-1}
        fun draw(word:Int,tick:Long=0L,room:Int=34,ids:ShortArray?=water):LumenQuadBatch {
            val b=LumenQuadBatch(room+64,64)
            val page=RootsPanel(3,bank,IntArray(0),IntArray(0),castX=word,tide=bank)
            page.drawCast(b,128f,96f,-2.625,-1.875,32f,-2.5,-2.72,tick,ids,-6,-4,7)
            check(b.dropped==0 && b.criticalDrops==0 && b.attempted==b.count)
            return b
        }
        check(draw(605).count==0)
        water[11]=0x41ff
        check(draw(605,ids=null).count==21 && draw(605,room=33).count==21)
        check(draw(0).count==21 && draw(609).count==21)
        val still=draw(605)
        check(still.count==34 && still.floats.contentEquals(draw(605).floats))
        check(still.floats[16*16]!=draw(605,30).floats[16*16])
        // Trail defers the line to the rod pass. Compare just the minnow
        // and leaf after the 48-sample line with the idle Market projection.
        val trail=RootsPanel(0,stall().first,IntArray(0),IntArray(0),castX=605,tide=bank)
        val fitted=LumenQuadBatch(66+64,64)
        trail.drawCast(fitted,128f,96f,-2.625,-1.875,32f,-2.5,-2.72,0L,water,-6,-4,7,
            TrailPose.TIDE_5,132f,69f)
        check(fitted.count==66 && fitted.dropped==0)
        check(fitted.floats.copyOfRange(48*16,61*16).contentEquals(still.floats.copyOfRange(16*16,29*16)))
        bank[27]=cast or lamp
        check(draw(605,room=33).count==28)
        val lit=draw(605,room=48)
        check(lit.count==34 && lit.floats[17*16+8]!=still.floats[17*16+8])
        for(dx in listOf(-2,-1,1,2))for(fill in 4..15)for(word in listOf(605,609)) {
            bank[27]=offer or 512 or ((dx+2) shl 12) or (if(word>=609)1024 else 0)
            bank[3]=if(word>=609)170 else 0
            water[10+dx]=(0x6100 or (239+fill)).toShort()
            val x=132f+32f*dx
            val surface=92f-32f*fill/15f
            for(tick in listOf(0L,30L,90L)) {
                val line=draw(word,tick)
                check(line.count==34)
                for(i in 16 until 29) {
                    val at=16*i
                    val p=line.floats
                    check(p[at]>=x-16f && p[at]<p[at+2] && p[at+2]<=x+16f)
                    check(p[at+1]>=surface-.001f && p[at+1]<p[at+3] && p[at+3]<=92f)
                }
                check(line.floats[29*16]==x-.08f*32f)
            }
        }
        println("MINNOW_MARKET_PASS cast quote, lamp, stale order, marine exclusion and 288 float projections")
    }

    private fun brineglass() {
        val (coast,q)=stall(175)
        val crab=1 shl 27
        val pearl=1 shl 28
        val late=256 or 512 or 1024 or 2048 or (2 shl 17) or (1 shl 19) or (1 shl 26)
        val climbing=late or crab or (3 shl 12)
        val ready=climbing or pearl
        coast[27]=climbing
        val review=checkNotNull(MarketBook.read(coast,q))
        val old=checkNotNull(review.order(175))
        val panel=RootsPanel(3,coast,IntArray(0),IntArray(0))
        check("Crab climbing" in panel.title && "Wait" in panel.status && panel.label(6)=="Haul +1 Cu ore")
        check("1 copper ore" in review.title(175) && "close Market" in review.description(175))
        check("+1 copper ore" in checkNotNull(OceanLine.receipt(coast)))
        coast[27]=ready
        val fresh=checkNotNull(MarketBook.read(coast,q))
        check(!old.matches(coast,q) && fresh.order(175)?.matches(coast,q)==true)
        check("Pearl raised" in panel.title && "2 copper ore" in panel.detail && panel.label(6)=="Haul +2 Cu ore")
        check("2 copper ore" in fresh.title(175) && "one moss" in fresh.description(175))
        check("1 moss" in panel.status && "Lumen" !in fresh.stock(175))
        check("+2 copper ore" in checkNotNull(OceanLine.receipt(coast)))
        check("1 copper ore" in review.title(175))
        check(MarketBook.read(coast,q.copyOf().apply { this[7]=0 })==null)
        check(MarketBook.read(coast,q.copyOf().apply { this[8]=this[3]-1 })==null)
        for(change in listOf(256,512,1024,2048,1 shl 17,1 shl 19,1 shl 20,1 shl 21,
                1 shl 25,1 shl 26,crab,1 shl 12,3 shl 15)) {
            val invalid=coast.copyOf().apply { this[27]=ready xor change }
            check(!OceanLine.pearl(invalid) && OceanLine.receipt(invalid)==null)
            check(MarketBook.read(invalid,q)==null)
        }
        val missing=coast.copyOf().apply { this[3]=0 }
        check(OceanLine.receipt(missing)==null && MarketBook.read(missing,q)==null)
        check(OceanLine.receipt(IntArray(0))==null)
        val water=ShortArray(25){0x41ff}
        fun draw(tick:Long,room:Int=23):LumenQuadBatch {
            val b=LumenQuadBatch(room+64,64)
            panel.drawCast(b,128f,96f,-2.625,-1.875,32f,-2.5,-2.72,tick,water,-4,-4,5)
            check(b.dropped==0 && b.criticalDrops==0 && b.attempted==b.count)
            return b
        }
        check(draw(1L,22).count==21)
        for(side in listOf(-1,1))for(fill in 4..15)for(phase in 0..1)for(tick in listOf(0L,239L,240L)) {
            coast[27]=late or crab or ((side+2) shl 12) or (phase shl 28)
            val col=6+side
            water[col]=(0x6100 or (239+fill)).toShort()
            val top=92f-32f*(fill/15f)
            val b=draw(tick)
            val i=22*16
            check(b.count==23 && b.flags[22]==8 && b.flags[21]==0)
            check(b.floats[i]==132f+side*32f && kotlin.math.abs(b.floats[i+1]-top)<.001f)
            check(b.floats[i+2]==32f && b.floats[i+3]==(tick%240).toFloat())
            check(b.floats[i+4]==phase.toFloat() && b.floats[i+5]==side.toFloat())
            check(b.floats[i+8]==(if(tick==0L)0f else 1f) && b.floats[i+9]==fill.toFloat())
            check(b.floats[i+15]==8f && b.floats[i-15]==b.floats[i+1])
            check(kotlin.math.abs(b.floats[i-13]-top-32f*(1f+fill/15f)*.60f)<.001f)
        }
        water[12]=-1
        check(draw(20L).count==21)
        println("BRINEGLASS_MARKET_PASS 1 or 2 copper ore, 1 moss, changed offers and 144 live line projections")
    }

    private fun freshCatch() {
        for(life in listOf(1,64,100)) {
            val (bank,q)=stall(170,173,copper=80)
            bank[7]=life; bank[8]=0; bank[27]=256 or 512 or 1024 or 2048
            q[7]=1; q[17]=0; q[24]=25
            val waiting=bank.copyOf().apply {
                fill(0,3,7)
                this[27]=this[27] and 1024.inv()
            }
            val resting=checkNotNull(MarketBook.read(waiting,q.copyOf().apply { this[24]=125 }))
            check("Close Market" in resting.location && resting.order(173)==null)
            val original=bank.copyOf()
            val rates=q.copyOf()
            val book=checkNotNull(MarketBook.read(bank,q))
            check(book.first==MarketShelf.SELL && book.entries(MarketShelf.SELL).first()==173)
            check(book.shelves.flatMap(book::entries).count { it==173 }==1)
            check(book.entries(MarketShelf.SERVICES)==listOf(170) && book.order(171)==null)
            check(book.title(173).startsWith("Fresh catch") && book.price(173)==25L)
            check("one moss" in book.description(173) && book.stock(173)=="Moss 1")
            val panel=RootsPanel(3,bank,IntArray(0),IntArray(0))
            check(panel.label(7)=="Fresh +25C = 105" && FieldStrip.actionMark(panel,173)==22)
            val current=checkNotNull(NightStores.from(bank,null,null,null).stall)
            check("Fresh catch" in current.summary && current.offers.last().label==panel.label(7))
            val order=checkNotNull(book.order(173))
            check(order.matches(bank,q) && bank.contentEquals(original) && q.contentEquals(rates))
            val cooked=q.copyOf().apply { this[24]=125 }
            check(!order.matches(bank,cooked) && MarketBook.read(bank,cooked)==null)
            check(MarketBook.read(bank,q.copyOf().apply { this[7]=0 })==null)
            val gone=bank.copyOf().apply { this[3]=0; this[4]=0; this[27]=256 }
            check(!order.matches(gone,cooked) && checkNotNull(MarketBook.read(gone,cooked)).order(173)==null)
            bank[8]=1
            check(!order.matches(bank,q) && MarketBook.read(bank,q)==null)
            if(life<100)bank[4]=171
            cooked[17]=100
            val fire=checkNotNull(MarketBook.read(bank,cooked))
            if(life<100)check(fire.order(171)!=null && fire.order(173)==null)
            else {
                check(fire.title(173).startsWith("Cooked fish") && fire.price(173)==125L)
                check("one timber" in fire.description(173) && "Timber 1/" in fire.stock(173))
                val stove=RootsPanel(3,bank,IntArray(0),IntArray(0))
                check(stove.label(7)=="Cook +125C = 205" && FieldStrip.actionMark(stove,173)==23)
            }
        }
        println("FRESH_CATCH_MARKET_PASS one moss, 25C, cooked and supper routes, stale reviews")
    }

    @JvmStatic fun main(args:Array<String>)=verify()

    private fun mender() {
        val (p,q)=stall()
        val cast=256 or 512 or 2048 or (3 shl 12)
        fun panel(stage:Int)=RootsPanel(3,p,IntArray(0),IntArray(0),bankStage=stage)
        for(extra in listOf(0,1 shl 19,1 shl 25)) {
            p[27]=cast or extra
            check("stay on this bank" in checkNotNull(MarketBook.read(p,q)).location)
            check("Sedge" in checkNotNull(MarketBook.read(p,q,1)).location)
            check("Sedge" in NightStores.from(p,null,null,null,bankStage=1).market.first())
            check("stand still" in NightStores.from(p,null,null,null).market.first())
            check("Sedge" in panel(1).title && "amber flag" in panel(1).status)
            check("Sedge" !in panel(0).title && "Sedge" !in panel(2).title)
            val trail=RootsPanel(0,p,IntArray(0),IntArray(0),castX=601,tide=p,bankStage=1)
            check("amber flag" in checkNotNull(trail.lineHint))
            p[27]=p[27] or 1024
            check("Sedge" !in panel(1).title && "amber flag" !in panel(1).status)
            check("Sedge" !in checkNotNull(MarketBook.read(p,q,1)).location)
        }
        for(bit in listOf(256,512,1024,2048,1 shl 12,1 shl 17,2 shl 17,1 shl 29)) {
            p[27]=cast xor bit
            check(!OceanLine.watched(p,1))
        }
    }

    fun verify() {
        mender()
        minnow()
        freshCatch()
        brineglass()
        fishingLamp()
        paidBeacon()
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
