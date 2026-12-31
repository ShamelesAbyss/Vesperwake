// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Sandbox

/** Runtime-free checks on the same display code as the Android sheet. */
internal object NightPackChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        println("NIGHT_PACK_TOUCH_PASS compact widths and fonts, custom order, stale review, capacity, gross/net")
    }
    fun verify() {
        KilnChecks.verify()
        LanternOrderChecks.verify()
        IvyChecks.verify()
        HomePlanChecks.verify()
        CraftingCodexChecks.verify()
        FieldStripChecks.verify()
        NightComparisonChecks.verify()
        NightHuntChecks.verify()
        SmartGroveChecks.verify()
        verifyMeasuredButtons()
        verifyJournalPrints()
        verifyCounter()
        for(width in listOf(200,240,258,292,308,344,390,480,560,620,740,980))
        for(height in listOf(200,230,256,320,400,670))
        for(font in listOf(1f,1.3f,1.6f,2f,2.5f)) {
            val fit=PackGeometry.forPanel(width,height,font)
            check(fit.columns in 1..6 && fit.slots in 1..3)
            val listRoom=(width-32)*(if(fit.split).56f else 1f)
            val heroRoom=(width-32)*(if(fit.split).41f else 1f)
            check(listRoom/fit.columns>=48f && heroRoom/fit.slots>=48f)
            val filterRoom=NightPackLayout.listWidth(width-32,fit.split)-16
            check(filterRoom>=48 && filterRoom<=listRoom)
            // Sort, gear and recipe filters share the same measured rows.
            for(labels in listOf(listOf(91,57),listOf(52,46,36),listOf(41,46,36,63))) {
                val sizes=labels.map { (it*font).toInt()+20 }
                val rows=NightPackLayout.rows(filterRoom,sizes)
                check(rows.flatten()==labels.indices.toList())
                for(row in rows) check(row.sumOf { sizes[it].coerceAtMost(filterRoom) }<=filterRoom)
                if(width==308 && font==2f) check(rows.size>1)
                if(width==740 && font==1f) check(rows.size==1)
            }
            if(height<348 || width<414) check(fit.compact)
            if(!fit.stackPortrait) check(heroRoom-94>=124f*font)
            if(!fit.stackActions) check(width-32>=320*font)
        }
        check(PackGeometry.forPanel(306,256,2f).columns==1)
        check(PackGeometry.forPanel(306,256,2f).let { it.stackPortrait && it.stackActions })
        check(PackGeometry.forPanel(306,256,Float.NaN)==PackGeometry.forPanel(306,256,1f))
        check(PackGeometry.forPanel(344,400,1f).stackActions)
        check(PackGeometry.forPanel(740,620,1f).split)
        for(verb in 132..135) check(NightSound.accepted(verb,0)==25)
        // Grove owns 136. Neither Feed nor an unused neighbour may sound like a pack transfer.
        check(Sporelight.TEND==136 && NightSound.accepted(136,0)==18)
        for(verb in 137..143) check(NightSound.accepted(verb,0)==null)
        val items=listOf("stock.AIR","stock.EARTH","kit.7","kit.21")
        val layout=NightArrangement("kit.0|kit.7|kit.7|stock.BEDROCK|bad|kit.29|stock.EARTH")
        check(NightArrangement("kit.26|kit.27|kit.28").encode()=="kit.26|kit.27|kit.28")
        check(layout.encode()=="kit.7|stock.EARTH")
        check(!layout.swap("kit.21","stock.AIR",items.take(3)))
        check(!layout.swap("kit.7","kit.7",items))
        check(!layout.swap("kit.7","stock.AIR",items+"kit.7"))
        check(layout.swap("kit.7","stock.AIR",items))
        check(layout.encode()=="kit.7|stock.EARTH|stock.AIR|kit.21")
        check(layout.swap("kit.7","stock.AIR",listOf("kit.7","stock.AIR")))
        val reopened=NightArrangement(layout.encode())
        check(reopened.rank("stock.AIR")<reopened.rank("kit.7"))
        check(reopened.rank("stock.EARTH")==1 && reopened.rank("kit.21")==3)
        check(reopened.encode().split('|').sorted()==items.sorted())
        check(reopened.rank("kit.12")==Int.MAX_VALUE)
        check(NightArrangement("kit.7|"+"a".repeat(500)).encode().isEmpty())

        fun craft(earth:Int=8,moss:Int=5,stone:Int=4,lumen:Int=1,owned:Boolean=false)=
            BackpackCatalog.fromStock(earth,moss,stone,lumen,owned)
        val book=craft()
        // A large Earth balance must not default to pressing an entire stack.
        for(earth in listOf(0,1,2,3,4,8,Sandbox.MAX_EDITS))
        for(stone in listOf(0,1,2,Sandbox.MAX_EDITS))
        for(owned in listOf(true,false)) {
            val inventory=craft(earth=earth,stone=stone,owned=owned)
            val pickGoal=checkNotNull(inventory.formula("mossbound-pick"))
            val request=NightPress.forGoal(inventory,pickGoal)
            if(owned || stone>=2) check(request==null) else {
                check(request!=null && request.missing==2-stone)
                check(request.amount==minOf(2-stone,earth/2))
                check(request.spend==request.amount*2)
                check(request.shortEarth==maxOf(0,(2-stone)*2-earth))
                check(NightPress.forGoal(inventory,pickGoal.copy())==null)
                val preview=NightBatch.from(request.recipe,request.amount)
                if(request.amount==0) check(preview==null) else {
                    check(preview!=null && preview.amount==request.amount)
                    check("${request.spend} Earth" in preview.details())
                    val token=checkNotNull(preview.review())
                    preview.cancel()
                    check(!preview.take(token))
                }
            }
            val refill=NightPress.forGoal(inventory,checkNotNull(inventory.formula("kindle-lumen")))
            if(stone==0) check(refill?.amount==minOf(1,earth/2)) else check(refill==null)
            check(inventory==craft(earth=earth,stone=stone,owned=owned))
        }
        check(NightBatch.from(book.formula("press-stone"),0)==null)
        check(NightBatch.from(book.formula("press-stone"),5)==null)
        val press=checkNotNull(NightBatch.from(book.formula("press-stone")))
        check(press.amount==1 && press.max==4)
        check(!press.set(0) && !press.set(Int.MAX_VALUE))
        val old=checkNotNull(press.review())
        check(press.set(4) && !press.take(old))
        check("8 Earth" in press.details() && "4 Stone" in press.details())
        val dismissed=checkNotNull(press.review())
        press.cancel()
        check(!press.take(dismissed))
        val first=checkNotNull(press.review())
        val second=checkNotNull(press.review())
        check(!press.take(first) && press.take(second) && !press.take(second))
        check(press.review()==null && !press.set(1))
        val kindle=checkNotNull(NightBatch.from(book.formula("kindle-lumen")))
        check(kindle.max==4 && kindle.set(4))
        check("1 starting Lumen" in kindle.details() && "8 Lumen" in kindle.details() &&
            "+4 Lumen" in kindle.details())
        val other=checkNotNull(NightBatch.from(book.formula("kindle-lumen")))
        check(other.set(4) && !other.take(checkNotNull(kindle.review())))
        val pick=checkNotNull(NightBatch.from(book.formula("mossbound-pick")))
        check(pick.max==1 && !pick.set(2) && "2 stone" in pick.details())
        check(NightBatch.from(craft(owned=true).formula("mossbound-pick"))==null)
        check(NightBatch.from(craft(earth=1).formula("press-stone"))==null)
        check(NightBatch.from(craft(lumen=Sandbox.MAX_EDITS).formula("kindle-lumen"))==null)
        check(NightBatch.from(craft(lumen=Sandbox.MAX_EDITS-1).formula("kindle-lumen"))?.max==1)
        check(book==craft())
    }

    private fun verifyCounter() {
        for(n in 0..6) {
            val p=IntArray(28).apply {
                this[0]=RootsPanel.QUERY
                this[7]=42
                this[8]=12
                this[11]=275
                this[27]=129 or (n shl 22)
                intArrayOf(163,164,165,172).copyInto(this,3)
            }
            val native=RootsPanel(3,p,IntArray(0),IntArray(0))
            val counter=checkNotNull(NightStores.from(p,null,null,null).stall)
            check(counter.boards==n && counter.coins==275L)
            check(counter.offers.map { it.label }==(6..9).map(native::label))
            check(counter.offers.mapNotNull { it.trader }.toSet()==
                NightStores.Trader.entries.filter { it.boards<=n }.toSet())
            p[27]=0
            val distant=checkNotNull(NightStores.from(p,null,null,null).stall)
            check(distant.boards==null && distant.offers.none { it.trader!=null })
            p[7]=0
            check(NightStores.from(p,null,null,null).stall?.offers?.isEmpty()==true)
            check(counter.boards==n && counter.offers.size==4)
        }
    }

    private fun verifyJournalPrints() {
        // The viewport is the space left after wrapped controls, not the
        // dialog height. Fold from a wide sheet into a short one and back.
        for(artHeight in listOf(64,54)) {
            fun fit(w:Int,h:Int,cap:Int=128)=NightPackLayout.journalPrint(w,h,cap,216,artHeight)
            val wide=fit(968,470)
            check(wide.second==128)
            for(width in listOf(168,274,540,988,1040))
            for(height in listOf(48,76,96,128,166,240,512))
            for(cap in listOf(128,192,384)) {
                val (w,h)=fit(width,height,cap)
                check(w in 1..width && h in 32..minOf(cap,height*3/4))
                check(216*h-w*artHeight in 0 until artHeight)
            }
            check(fit(968,96).second==72)
            check(fit(968,470)==wide)
        }
    }

    private fun verifyMeasuredButtons() {
        var count=0
        // Exercise the panel widths from the 540x1200 cover, Classic
        // 988x1024 and 1040x850 captures plus extremes on either side.
        for(width in listOf(168,208,248,274,312,367,399,480,688,968))
        for(scale in listOf(1f,1.3f,1.6f,2f,2.5f))
        for(active in 0..4)
        for(footerHidden in listOf(true,false)) {
            fun button(text:Int)=maxOf(48,(text*scale).toInt()+12)
            val tabs=listOf(33,32,34,51,39,27,48,33).map(::button)
            val more=button(34)
            val close=button(37)
            val plan=NightPackLayout.header(width,tabs,active,more,close,footerHidden)
            if(active==0) {
                val journal=NightPackLayout.header(width,tabs,6,more,close,footerHidden)
                check(6 in journal.direct || journal.direct.isEmpty() && journal.more && tabs[6]+more+close>width)
                if(journal.direct.isNotEmpty()) {
                    check(journal.direct.sumOf { tabs[it] }+close+(if(journal.more)more else 0)<=width)
                }
            }
            if(footerHidden) check(plan.more)
            if(!plan.more) check(plan.direct==tabs.indices.toList())
            if(plan.direct.isEmpty()) {
                check(width/2>=48 && more+close+tabs[active]>width)
            } else {
                check(active in plan.direct && plan.direct==plan.direct.distinct().sorted())
                check(plan.direct.sumOf { tabs[it] }+close+(if(plan.more)more else 0)<=width)
            }
            if(width==367 && scale==1f) check((0..4).all { it in plan.direct })
            if(width>=688 && scale==1f) check(plan.direct==tabs.indices.toList())
            // Routes, Defense, Returns and a long route name.
            val nav=listOf(43,55,52,120).map(::button)
            val room=width-16
            val rows=NightPackLayout.rows(room,nav)
            check(rows.flatten()==nav.indices.toList())
            for(row in rows) check(row.sumOf { nav[it].coerceAtMost(room) }<=room)
            val sizes=listOf(99,41,55,31,68,133).map(::button)
            val groups=NightPackLayout.rows(width,sizes)
            check(groups.flatten()==sizes.indices.toList())
            for(group in groups) check(group.sumOf { sizes[it].coerceAtMost(width) }<=width)
            count++
        }
        println("PACK_HEADER_PASS $count measured-width cases, complete tabs, active destination, wrapped actions")
    }
}
