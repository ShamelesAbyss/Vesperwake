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
        FieldStripChecks.verify()
        NightComparisonChecks.verify()
        for(width in listOf(200,240,258,292,308,344,390,480,560,620,740,980))
        for(height in listOf(200,230,256,320,400,670))
        for(font in listOf(1f,1.3f,1.6f,2f,2.5f)) {
            val fit=PackGeometry.forPanel(width,height,font)
            check(fit.columns in 1..6 && fit.slots in 1..3)
            val listRoom=(width-32)*(if(fit.split).56f else 1f)
            val heroRoom=(width-32)*(if(fit.split).41f else 1f)
            check(listRoom/fit.columns>=48f && heroRoom/fit.slots>=48f)
            if(height<348 || width<414) check(fit.compact)
            if(fit.menuOnly) {
                check(fit.compact && fit.stackActions)
                check((width-32)/2>=48)
            } else if(fit.compact) check((width-32)-2*80*font>=48f)
            if(!fit.stackPortrait) check(heroRoom-94>=124f*font)
            if(!fit.stackActions) check(width-32>=320*font)
        }
        check(PackGeometry.forPanel(306,256,2f).columns==1)
        check(PackGeometry.forPanel(306,256,2f).let { it.menuOnly && it.stackPortrait && it.stackActions })
        check(!PackGeometry.forPanel(306,256,1f).menuOnly)
        check(PackGeometry.forPanel(306,256,Float.NaN)==PackGeometry.forPanel(306,256,1f))
        check(PackGeometry.forPanel(344,400,1f).stackActions)
        check(PackGeometry.forPanel(740,620,1f).split)
        for(verb in 132..135) check(NightSound.accepted(verb,0)==25)
        check(NightSound.accepted(136,0)==null)
        val items=listOf("stock.AIR","stock.EARTH","kit.7","kit.21")
        val layout=NightArrangement("kit.0|kit.7|kit.7|stock.BEDROCK|bad|kit.26|stock.EARTH")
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
}
