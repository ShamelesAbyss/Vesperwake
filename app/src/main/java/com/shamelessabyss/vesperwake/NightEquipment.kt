// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Display order only. A slot is occupied iff Rust's RRT1 page 7 sets its worn bit.
 * Stations, prospecting and refinements are patterns, never equipment slots. */
internal enum class WornSlot(val title:String, vararg val patterns:Int) {
    HAND("Hand",1,2,13,14,15,16,23,26,27,28),
    AMMO("Quiver",3,4,5),
    SHIELD("Offhand",6),
    HEAD("Head",7),
    BODY("Chest",8,22),
    LEGS("Legs",9),
    FEET("Feet",10),
    CHARM("Charm",11,24,25),
    BACK("Back",21)
}

internal class NightEquipment private constructor(private val words:IntArray) {
    val patterns=describeKit(words,"",0)
    fun count(item:KitListing)=(words[item.id+2] ushr 8) and 255
    fun equipped(item:KitListing)=words[item.id+2] and 65536 != 0
    fun worn(slot:WornSlot)=patterns.firstOrNull { it.id in slot.patterns && equipped(it) }
    fun options(slot:WornSlot)=patterns.filter { it.id in slot.patterns }
    fun reserveOffhand()=worn(WornSlot.HAND)?.id in bothHands
    fun takesBothHands(row:KitListing?)=row?.id in bothHands
    fun isBow(row:KitListing?)=row?.id in bows
    fun shots(hand:KitListing?,ammo:KitListing):String {
        val n=count(ammo)
        if(hand?.id!=26) return "$n shots"
        if(n==1) return "1 single"
        val pair=if(n<4) "1 volley" else "${n/2} volleys"
        return if(n%2==0) pair else "$pair + 1 single"
    }

    fun inspect(row:KitListing):String {
        val hand=worn(WornSlot.HAND)
        val ammo=worn(WornSlot.AMMO)
        val conflict=when {
            row.id==6 && reserveOffhand() -> "Wearing the buckler stows ${hand?.name}."
            row.id in bothHands && worn(WornSlot.SHIELD)!=null -> "Two hands. Equipping stows the buckler."
            row.id in bows && ammo!=null -> "${ammo.name} loaded · ${shots(row,ammo)}"
            row.id in bows -> "Load arrows in the quiver to fire."
            row.id in 3..5 && hand?.id !in bows -> "Load a bow or crossbow to fire."
            row.id in bothHands -> "Uses both hands."
            else -> ""
        }
        val role=when(row.id) {
            26 -> "Forged · Wood 155%, stone 180%, iron 205% per volley. Last arrow fires alone."
            27 -> "Reed Regent relic · Strike twice in one opening. Leaves room for a buckler."
            28 -> "Unstruck Bell relic · Reduces push by one, even with guards."
            in 21..25 -> "Dawn Forge relic"
            in 13..16 -> "Field bench weapon"
            else -> ""
        }
        return listOf(role,row.effect,row.comparison,conflict,requirement(row)).filter { it.isNotBlank() }.joinToString("\n")
    }

    fun requirementCode(row:KitListing):Int? =
        if(patterns.any { it===row }) words[row.id+2] and 255 else null

    fun requirement(row:KitListing):String =
        when(requirementCode(row)) {
            1 -> "Wood · fell a tree in Grove."
            2 -> "Stone · dig below soil or press earth."
            3 -> "Moss · harvest green topsoil."
            4 -> "Lumen · buy a lamp at Market."
            5 -> "Copper ore · use a flint knife."
            6 -> "Iron ore · use a copper pick."
            7 -> "Upgrade the mining tool in Workshop."
            8 -> if(row.id in 3..5) "Needs room for six arrows." else "This stack is full."
            10 -> "Make the field bench first."
            11 -> "Requires Ascension."
            12 -> "Make the Dawn Forge first."
            13 -> "Check the Dawn Forge for missing materials or hunt rewards."
            14 -> "Stand next to a fresh seam."
            15 -> "Claim the hunt reward, then craft at the field bench."
            else -> ""
        }

    companion object {
        private val bothHands=kitTwoHanded
        private val bows=kitBows
        fun from(page:IntArray):NightEquipment? {
            val rows=kitRows(page) ?: return null
            // Only surface items when the active sibling and worn flags agree.
            val book=NightEquipment(rows)
            for(item in book.patterns) {
                if(book.count(item)>(if(item.id in 3..5) 60 else 1)) return null
                if(book.equipped(item) && WornSlot.entries.none { item.id in it.patterns }) return null
            }
            for(slot in WornSlot.entries) {
                val equipped=book.options(slot).filter(book::equipped)
                if(equipped.size>1 || equipped.any { book.count(it)==0 }) return null
                val id=equipped.firstOrNull()?.id ?: 0
                if(slot.patterns.any { it+2<rows.size && rows[it+2] ushr 17 != id }) return null
            }
            if(book.reserveOffhand() && book.worn(WornSlot.SHIELD)!=null) return null
            return book
        }
    }
}
