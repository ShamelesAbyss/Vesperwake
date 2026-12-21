// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** JVM-readable display tests. No world, inventory, gameplay or save fixture. */
internal object NightEquipmentChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        println("NIGHT_PACK_INDEX_PASS 9 slots, 25 patterns, cross-hand warnings, ammunition, validation and isolation")
    }

    fun verify() {
        val invalid=NightStores.from(IntArray(28),IntArray(2),IntArray(0),IntArray(1))
        check(invalid.home==null && invalid.dropped==null && invalid.supplies.isEmpty())
        val market=IntArray(28).apply {
            this[0]=RootsPanel.QUERY; this[7]=80; this[8]=42; this[11]=-1; this[12]=1
            this[13]=3; this[21]=-12; this[22]=33; this[27]=2; this[3]=161; this[4]=162
        }
        val cabin=market.copyOf().apply { this[17]=3; this[18]=-8; this[19]=13 }
        val kit=market.copyOf().apply { this[9]=0x07080102; this[18]=6; this[27]=25 }
        val stores=NightStores.from(market,cabin,kit,intArrayOf(2,14,15,16))
        check(stores.home==NightStores.Location("Repair home",-8,12))
        check(stores.dropped==NightStores.Location("Pack",-12,33))
        check(stores.recovery.last().contains("Coins") && stores.market.none { it.contains("lamps") })
        check(stores.supplies.first().contains("8589934591"))
        check(stores.supplies.any { it.contains("Silver 7") && it.contains("Amber 2") })
        market.fill(0)
        check(stores.dropped?.x==-12)
        val actions=listOf("Jump","Guard","Use","Pause","Survey","Pack","Craft","Journal")
        val sprites=actions.map { checkNotNull(nightButtonPixels(it)) }
        check(sprites.all { it.size==256 && it.count { pixel-> pixel!=0 } in 40..190 })
        check(sprites.distinctBy { it.contentHashCode() }.size==actions.size)
        check(nightButtonPixels("Future action")==null)
        check(com.shamelessabyss.vesperwake.core.Tile.entries.take(5).map(::nightToolArt).toSet()==(-4..0).toSet())
        val links=NightLinks(null)
        check(!links.any && !links.assign(-1,"kit.3") && !links.assign(0,"stock.AIR|kit.1"))
        check(links.assign(0,"stock.MOSS") && links.assign(1,"plan.press-stone"))
        check(links.assign(1,"stock.MOSS") && links.encode()=="plan.press-stone|stock.MOSS|")
        check(links.assign(2,"kit.11") && links.assign(0,"kit.11"))
        val again=NightLinks(links.encode())
        check(again[0]=="kit.11" && again[1]=="stock.MOSS" && again[2]=="plan.press-stone")
        again.clear(0)
        check(again[0]==null && links[0]=="kit.11")
        check(!NightLinks("bad|bad").any && NightLinks("kit.1|kit.1|")[1]==null)
        // Independent of the grouping used in the Android menu. Matches kit.rs SLOTS.
        val masks=listOf(setOf(1,2,13,14,15,16,23),setOf(3,4,5),setOf(6),setOf(7),setOf(8,22),
            setOf(9),setOf(10),setOf(11,24,25),setOf(21))
        check(WornSlot.entries.map { it.patterns.toSet() }==masks)
        fun page(vararg equipped:Int):IntArray {
            val words=IntArray(28)
            words[0]=RootsPanel.QUERY
            words[2]=1
            for(slot in masks) {
                val active=slot.singleOrNull { it in equipped } ?: 0
                for(id in slot) {
                    val amount=if(id in 3..5) 18 else 1
                    words[id+2]=(active shl 17) or (if(id==active)65536 else 0) or (amount shl 8)
                }
            }
            return words
        }
        val old=page(1,3,6,7,22,9,10,24,21)
        val book=checkNotNull(NightEquipment.from(old))
        check(book.patterns.size==25 && !book.reserveOffhand())
        check(WornSlot.entries.all { book.worn(it)!=null })
        val ammo=checkNotNull(book.worn(WornSlot.AMMO))
        check(book.count(ammo)==18 && book.inspect(ammo).contains("bow"))
        check(book.inspect(book.patterns.single { it.id==23 }).contains("stows the buckler"))
        check(book.inspect(book.patterns.single { it.id==8 }).contains("Hollow Mail"))
        old.fill(0)
        check(book.count(ammo)==18 && book.worn(WornSlot.BODY)?.id==22)
        val bow=checkNotNull(NightEquipment.from(page(23,4)))
        check(bow.reserveOffhand())
        check(bow.inspect(checkNotNull(bow.worn(WornSlot.HAND))).contains("18 shots"))
        check(bow.inspect(bow.patterns.single { it.id==6 }).contains("stows Marrow Bow"))
        check(NightEquipment.from(IntArray(27))==null && NightEquipment.from(old)==null)
        check(NightEquipment.from(page(2,6))==null)
        check(NightEquipment.from(page(2).apply { this[3]=0 })==null)
        check(NightEquipment.from(page(2).apply { this[4]=this[4] and 0xff00.inv() })==null)
        check(NightEquipment.from(page(1).apply { this[4]=this[4] or 65536 })==null)
        check(NightEquipment.from(page(3).apply { this[5]=this[5] or 0xff00 })==null)
        check(NightEquipment.from(page().apply { this[14]=65536 })==null)
    }
}
