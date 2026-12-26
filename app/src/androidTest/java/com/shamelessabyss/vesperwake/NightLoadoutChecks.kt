// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Host checks for the Gear editor. kit.rs and deep_country_drift.rs replay live expeditions. */
internal object NightLoadoutChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        println("LOADOUT_PASS starter prompts, hand conflicts, quiver counts, remapped slots, Surveyor succession, stale and invalid reports")
    }

    fun verify() {
        surveyorFavorites()
        fun bits(vararg ids:Int)=ids.fold(0){mask,id -> mask or NightLoadouts.bit(id)}
        fun source(owned:Set<Int>,worn:Set<Int> = emptySet()):NightLoadouts {
            val page=IntArray(28)
            page[0]=RootsPanel.QUERY
            page[1]=39
            page[2]=1
            for(slot in WornSlot.entries) {
                val active=slot.patterns.singleOrNull { it in worn } ?: 0
                for(id in slot.patterns) {
                    val count=when { id !in owned -> 0; id in 3..5 -> 5; else -> 1 }
                    if(id<=25) {
                        page[id+2]=(active shl 17) or (if(active==id)65536 else 0) or (count shl 8)
                    } else {
                        val extra=128 or (if(active==id)64 else 0) or (count shl 5)
                        page[intArrayOf(14,19,22)[id-26]]=extra shl 24
                    }
                }
            }
            return NightLoadouts(checkNotNull(NightEquipment.from(page)))
        }

        val empty=source(emptySet())
        for((index,item) in listOf(1,2,6).withIndex()) check(empty.needed(empty.suggest(index))==item)
        val full=source((1..28).toSet(),setOf(1,6,7))
        check(full.worn==bits(1,6,7))
        check(!full.intact(-1) && !full.intact(0) && !full.intact(1 shl 28))
        check(!full.intact(bits(1,13)) && !full.intact(bits(28,6)) && !full.intact(bits(12)))
        check(full.intact(bits(28,22,25)) && full.needed(bits(26))==3)
        val switch=full.next(full.worn,WornSlot.HAND)
        check(switch==bits(2,3,7) && "Buckler" in full.changes(switch))
        check(full.next(switch,WornSlot.SHIELD)==bits(3,6,7))
        check(full.next(bits(8,3),WornSlot.BODY)==bits(22,3))
        check(full.next(bits(25),WornSlot.CHARM)==0)
        val volley=full.suggest(1)
        check(full.selected(volley,WornSlot.HAND)==26 && full.selected(volley,WornSlot.AMMO)==5)
        val packet=IntArray(28)
        packet[0]=NightLoadouts.PREVIEW or volley
        packet[1]=39
        packet[2]=10
        packet[14]=205
        val stats=checkNotNull(full.stats(volley,39,packet))
        check("2 volleys + 1 single" in stats && "205%" in stats)
        check(full.stats(volley,40,packet)==null && full.stats(volley,39,packet.copyOf(27))==null)
        check(full.stats(full.suggest(2),39,packet)==null)
        val spent=source((1..28).toSet()-5)
        check(spent.needed(volley)==5 && spent.stats(volley,39,packet)==null)
        check(spent.next(volley,WornSlot.AMMO)==(volley xor bits(5,3)))
        for(index in 0..2) {
            var mask=full.suggest(index)
            for(slot in WornSlot.entries) repeat(slot.patterns.size+1) {
                mask=full.next(mask,slot)
                check(mask==0 || full.intact(mask))
            }
        }
        check(full.worn==bits(1,6,7))
    }

    private fun surveyorFavorites() {
        fun market(hp:Int,profile:Int=2)=RootsPanel(3,IntArray(28).apply { this[7]=hp },
            IntArray(0),IntArray(0),IntArray(28).apply { this[9]=profile })
        fun oath(state:Int)=checkNotNull(HeroOath.read(IntArray(28).apply {
            this[0]=0x4f415431
            this[1]=state
            for(i in 2..5) this[i]=0x51515151
            for(i in 6..9) this[i]=0x36363636
        }))
        val original=HeroIdentity.newHero().copy(id=oath(1).hero)
        val before=NightLoadouts.key("A",40101L,original,oath(1))
        check(before=="fit_A_40101_${original.id}")
        check(!NightLoadouts.available(market(0),false))
        // Immediately after New scout the wardrobe can still cache the
        // retired hero and state 2. A reload returns state 3 and no hero.
        val live=market(100)
        check(NightLoadouts.available(live,false))
        val successor=NightLoadouts.key("A",40101L,original,oath(2))
        check(successor!=before && successor==NightLoadouts.key("A",40101L,null,oath(3)))
        check(successor!=NightLoadouts.key("A",40101L,null,null))
        check(!NightLoadouts.available(live,true))
        check(!NightLoadouts.available(market(100,0),false))
    }
}
