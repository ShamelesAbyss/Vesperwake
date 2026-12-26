// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Read-only fitting checks across the nine actual slots and every pattern.
 * Deliberately build a fresh page with identical values for stale drag tests. */
internal object NightComparisonChecks {
    private fun page(vararg wearing:Int,empty:Boolean=false):IntArray {
        val p=IntArray(28)
        p[0]=RootsPanel.QUERY
        p[2]=1
        for(slot in WornSlot.entries) {
            val active=slot.patterns.singleOrNull { it in wearing } ?: 0
            for(id in slot.patterns) {
                val n=when { empty->0; id in 3..5->12; else->1 }
                if(id>25) {
                    val packed=when { empty->0x81; active==id->0xe9; else->0xa9 }
                    p[intArrayOf(14,19,22)[id-26]]=packed shl 24
                    continue
                }
                p[id+2]=(active shl 17) or (if(active==id)65536 else 0) or (n shl 8) or (if(empty)1 else 0)
            }
        }
        return p
    }
    private fun NightEquipment.row(id:Int)=patterns.single { it.id==id }
    private fun NightEquipment.fit(id:Int)=checkNotNull(compare(row(id)))
    fun verify() {
        val sample=listOf(
            page(),page(empty=true),page(1,3,6,7,8,9,10,11,21),page(2,4),
            page(23),page(13,6,22,25),page(15,5,24),page(26,4),page(27,6),page(28)
        )
        var previews=0
        for(raw in sample) {
            val snapshot=raw.copyOf()
            val book=checkNotNull(NightEquipment.from(raw))
            val previous=checkNotNull(NightEquipment.from(raw))
            val worn=book.patterns.filter(book::equipped).fold(0) { mask,row -> mask or (1 shl (row.id-1)) }
            for(row in book.patterns) {
                val actual=book.compare(row)
                val expected=WornSlot.entries.singleOrNull { row.id in it.patterns }
                for(filter in NightGearFilter.entries) {
                    val show=expected!=null && when(filter) {
                        NightGearFilter.ALL -> true
                        NightGearFilter.CARRIED -> row.packed
                        NightGearFilter.WORN -> book.equipped(row)
                    }
                    check(filter.accepts(book,row,null)==show)
                    check(!filter.accepts(book,previous.row(row.id),null))
                    for(slot in WornSlot.entries)
                        check(filter.accepts(book,row,slot)==(show && slot==expected))
                }
                check(book.compare(previous.row(row.id))==null)
                check(book.fitSlot(previous.row(row.id))==null)
                check(book.quickFit(previous.row(row.id))==null)
                check(book.requirementCode(previous.row(row.id))==null)
                check(PackShelf.kit(row.id)!=PackShelf.ALL)
                if(expected==null) { check(actual==null);continue }
                previews++
                check(actual!=null && actual.slot==expected && book.fitSlot(row)==expected)
                check(actual.now.art==worn && actual.now.item===book.worn(expected))
                check(actual.owned==row.packed)
                check(actual.stowing==book.equipped(row))
                check(actual.preview.item==if(actual.stowing)null else row)
                val ids=book.patterns.filter { actual.preview.art and (1 shl (it.id-1)) !=0 }
                val complete=ids.isNotEmpty() && ids.all { it.packed } &&
                    (!ids.any(book::isBow) || ids.any { it.id in WornSlot.AMMO.patterns })
                check(book.quickFit(row)==if(complete)actual.preview.art else null)
                for(slot in WornSlot.entries)check(ids.count { it.id in slot.patterns }<=1)
                if(ids.any(book::takesBothHands))check(ids.none { it.id==6 })
                check(book.compare(row)==actual)
            }
            check(snapshot.contentEquals(raw))
        }
        check(previews==230)
        val dressed=checkNotNull(NightEquipment.from(page(1,3,6,7,8,9,10)))
        val both=dressed.fit(23)
        check(both.displaced.toSet()==setOf("Reed spear","Buckler"))
        check(both.preview.detail.contains("12 shots"))
        check(dressed.fit(26).preview.detail.contains("6 volleys"))
        check(dressed.fit(27).displaced==listOf("Reed spear"))
        check(dressed.fit(28).displaced.toSet()==setOf("Reed spear","Buckler"))
        check(dressed.fit(8).let { it.stowing && "+10%" in it.now.detail && "3/4" in it.preview.detail })
        check(dressed.fit(22).let { "+2 hunt life" in it.preview.effect && "4/4" in it.preview.detail })
        val bow=checkNotNull(NightEquipment.from(page(2)))
        check(bow.quickFit(bow.row(2))==null)
        check(PackArt.entries.none { it.active(bow) })
        for((kind,ids) in mapOf(PackArt.AXE to intArrayOf(13),PackArt.BLADE to intArrayOf(27),
            PackArt.EMBER to intArrayOf(2,3),PackArt.FROST to intArrayOf(23,4),
            PackArt.STORM to intArrayOf(26,5),PackArt.BELL to intArrayOf(28))) {
            val kit=checkNotNull(NightEquipment.from(page(*ids)))
            check(PackArt.entries.single { it.active(kit) }==kind)
            check(nightButtonPixels(kind.glyph)?.size==256)
        }
        check(bow.fit(6).displaced==listOf("Yew bow"))
        check(bow.fit(2).now.detail=="Hand strikes only")
        check(bow.fit(3).preview.detail.contains("12 shots"))
        val locked=checkNotNull(NightEquipment.from(page(empty=true)))
        check(!locked.fit(24).owned && "Grove" in locked.requirement(locked.row(24)))
        println("NIGHT_COMPARISON_PASS $previews fittings, 9 slots, 28 patterns, stale rows and no inventory changes")
    }
}
