// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Display order only. A slot is occupied iff Rust's RRT1 page 7 sets its worn bit.
 * Stations, prospecting and refinements are patterns, never equipment slots. */
internal enum class WornSlot(val title:String, vararg val patterns:Int) {
    HAND("Hand",1,2,13,14,15,16,23),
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
    val patterns=kitListings(words,"",0)
    fun count(item:KitListing)=(words[item.id+2] ushr 8) and 255
    fun equipped(item:KitListing)=words[item.id+2] and 65536 != 0
    fun worn(slot:WornSlot)=patterns.firstOrNull { it.id in slot.patterns && equipped(it) }
    fun options(slot:WornSlot)=patterns.filter { it.id in slot.patterns }
    fun reserveOffhand()=worn(WornSlot.HAND)?.id in bothHands
    fun takesBothHands(row:KitListing?)=row?.id in bothHands
    fun isBow(row:KitListing?)=row?.id in bows

    fun inspect(row:KitListing):String {
        val hand=worn(WornSlot.HAND)
        val ammo=worn(WornSlot.AMMO)
        val conflict=when {
            row.id==6 && reserveOffhand() -> "Wearing the buckler stows ${hand?.name}."
            row.id in bothHands && worn(WornSlot.SHIELD)!=null -> "Two hands. Equipping stows the buckler."
            row.id in bows && ammo!=null -> "${ammo.name} loaded · ${count(ammo)} shots"
            row.id in bows -> "Load arrows in the quiver to fire."
            row.id in 3..5 && hand?.id !in bows -> "Needs a Yew bow or Marrow Bow to fire."
            row.id in bothHands -> "Uses both hands."
            else -> ""
        }
        return listOf(row.effect,row.comparison,conflict,requirement(row)).filter { it.isNotBlank() }.joinToString("\n")
    }

    fun requirement(row:KitListing):String =
        when(words[row.id+2] and 255) {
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
            13 -> "Check the Dawn Forge for the missing materials or relic."
            14 -> "Stand next to a fresh seam."
            else -> ""
        }

    companion object {
        private val bothHands=setOf(2,14,15,16,23)
        private val bows=setOf(2,23)
        fun from(page:IntArray):NightEquipment? {
            if(page.size!=28 || page[0]!=RootsPanel.QUERY || page[2] !in 1..25) return null
            // Only surface items when the active sibling and worn flags agree.
            val book=NightEquipment(page.copyOf())
            for(item in book.patterns) {
                if(book.count(item)>(if(item.id in 3..5) 60 else 1)) return null
                if(book.equipped(item) && WornSlot.entries.none { item.id in it.patterns }) return null
            }
            for(slot in WornSlot.entries) {
                val equipped=book.options(slot).filter(book::equipped)
                if(equipped.size>1 || equipped.any { book.count(it)==0 }) return null
                val id=equipped.firstOrNull()?.id ?: 0
                if(slot.patterns.any { page[it+2] ushr 17 != id }) return null
            }
            if(book.reserveOffhand() && book.worn(WornSlot.SHIELD)!=null) return null
            return book
        }
    }
}
