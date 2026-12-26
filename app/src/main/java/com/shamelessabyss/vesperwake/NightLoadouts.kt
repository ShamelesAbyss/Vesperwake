// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A favorite is a list of item numbers, never stock. Rust publishes both
 * the live catalogue and the effects of fitting that exact selection. */
internal class NightLoadouts(private val book:NightEquipment) {
    companion object {
        const val EQUIP=280
        const val PREVIEW=0x30000000
        const val MAX=0x0fffffff
        val names=listOf("Vanguard","Volley","Ward")
        fun bit(id:Int)=if(id in 1..KIT_LAST) 1 shl (id-1) else 0

        // OAT1 retires the original hero permanently. Only the current field
        // page describes whether the Surveyor is alive, including after 168.
        fun available(panel:RootsPanel?,duel:Boolean)=
            panel!=null && !duel && !panel.dead && panel.tabCount==6
        fun key(slot:String,seed:Long?,hero:HeroIdentity?,oath:HeroOath?):String {
            val owner=if(oath?.retired==true) "surveyor_${oath.world}" else hero?.id.toString()
            return "fit_${slot}_${seed}_$owner"
        }
    }

    private val slots=WornSlot.entries
    private val rows=book.patterns.associateBy { it.id }
    val worn=book.patterns.filter(book::equipped).fold(0){mask,item -> mask or bit(item.id)}
    private fun owned(id:Int)=rows[id]?.packed==true
    fun selected(mask:Int,slot:WornSlot)=slot.patterns.firstOrNull { mask and bit(it)!=0 } ?: 0
    private fun without(mask:Int,slot:WornSlot)=slot.patterns.fold(mask){m,id -> m and bit(id).inv()}

    fun intact(mask:Int):Boolean {
        if(mask !in 1..MAX) return false
        var remaining=mask
        for(slot in slots) {
            val id=selected(mask,slot)
            if(id>0 && id !in rows) return false
            remaining=remaining and bit(id).inv()
        }
        return remaining==0 && !(selected(mask,WornSlot.HAND) in kitTwoHanded && mask and bit(6)!=0)
    }

    // Offer the starter recipe if the defining slot is missing. The
    // owning world still has to supply it before the set can be worn.
    fun suggest(index:Int):Int {
        fun first(vararg ids:Int)=bit(ids.firstOrNull(::owned) ?: 0)
        val armor=first(7) or first(22,8) or first(9) or first(10) or first(21)
        val charm=if(index==2) first(24,11,25) else first(25,24,11)
        val hand=when(index) {
            0 -> first(16,15,14,27,13,1,28).takeIf { it!=0 } ?: bit(1)
            1 -> first(26,23,2).takeIf { it!=0 } ?: bit(2)
            else -> first(13,27,1)
        }
        val extra=when {
            index==1 -> first(5,4,3).takeIf { it!=0 } ?: bit(3)
            index==2 -> bit(6)
            selected(hand,WornSlot.HAND) !in kitTwoHanded -> first(6)
            else -> 0
        }
        return armor or charm or hand or extra
    }

    fun next(mask:Int,slot:WornSlot):Int {
        val current=selected(mask,slot)
        val candidates=slot.patterns.filter(::owned)
        val next=candidates.getOrNull(candidates.indexOf(current)+1) ?: 0
        var outfit=without(mask,slot) or bit(next)
        if(next in kitTwoHanded) outfit=without(outfit,WornSlot.SHIELD)
        if(next==6 && selected(outfit,WornSlot.HAND) in kitTwoHanded)
            outfit=without(outfit,WornSlot.HAND)
        if(next in kitBows && selected(outfit,WornSlot.AMMO)==0)
            outfit=outfit or bit(WornSlot.AMMO.patterns.firstOrNull(::owned) ?: 0)
        return outfit
    }

    fun needed(mask:Int):Int? {
        if(mask==0) return 1
        for(slot in slots) {
            val item=selected(mask,slot)
            if(item!=0 && !owned(item)) return item
        }
        return if(selected(mask,WornSlot.HAND) in kitBows && selected(mask,WornSlot.AMMO)==0) 3 else null
    }

    fun name(mask:Int,slot:WornSlot):String {
        val id=selected(mask,slot)
        val row=rows[id] ?: return "Empty"
        val count=if(slot==WornSlot.AMMO) " ×"+book.count(row) else ""
        return row.name+count+if(!row.packed) " · missing" else ""
    }

    fun changes(mask:Int):String {
        val stow=book.patterns.filter { book.equipped(it) && mask and bit(it.id)==0 }
        return if(stow.isEmpty()) "" else stow.joinToString(", ","Stows ") { it.name }
    }

    fun stats(mask:Int,revision:Int,p:IntArray):String? {
        if(!intact(mask) || needed(mask)!=null || p.size!=28 || p[0]!=(PREVIEW or mask) || p[1]!=revision)
            return null
        val hand=rows[selected(mask,WornSlot.HAND)]
        val ammo=rows[selected(mask,WornSlot.AMMO)]
        val style=if(p[12]==1) " per hit ×2" else ""
        val shot=if(hand?.id in kitBows && ammo!=null) " · "+book.shots(hand,ammo) else ""
        val extra=listOfNotNull(
            if(p[4]!=0) "Stagger" else null,
            if(p[7]>0) "Tell +${p[7]} ticks per beat" else null,
            if(p[13]<6) "Push 6 → ${p[13]}" else null,
            if(p[10]!=0) "Buckler" else null,
            if(p[9]!=0) "Ember proof" else null,
            if(p[8]>0) "Lift +${p[8]} ticks" else null,
            if(p[6]==4) "Set bonus included" else null
        )
        return listOf(
            (hand?.name ?: "Unarmed")+shot,
            "Reach ${p[2]} · ${p[14]}% base$style · Recovery ${p[3]} ticks",
            "Hunt life +${p[5]} · Armor ${p[6]}/4",
            extra.joinToString(" · ")
        ).filter(String::isNotEmpty).joinToString("\n")
    }
}
