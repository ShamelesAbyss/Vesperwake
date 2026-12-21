// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A still picture and the existing catalog's labels for a single fitting.
 * No field command, save key, inventory delta or prediction of combat outcomes. */
internal data class PackLook(val art:Int,val item:KitListing?,val effect:String,val detail:String)
internal data class PackComparison(
    val slot:WornSlot,val now:PackLook,val preview:PackLook,
    val displaced:List<String>,val owned:Boolean
) {
    val stowing get()=preview.item==null
    val heading get()=when {
        stowing -> "If stowed"
        !owned -> "Preview · unowned"
        slot==WornSlot.AMMO -> "If loaded"
        else -> "If equipped"
    }
}

/** Reject keys or rows from a previous paused snapshot, even if the ID matches. */
internal fun NightEquipment.fitSlot(row:KitListing):WornSlot? {
    if(patterns.none { it===row }) return null
    return WornSlot.entries.firstOrNull { row.id in it.patterns }
}

internal fun NightEquipment.compare(row:KitListing):PackComparison? {
    val slot=fitSlot(row) ?: return null
    val current=patterns.filter(::equipped)
    val stow=equipped(row)
    val remove=current.filter { item ->
        item.id in slot.patterns ||
            (takesBothHands(row) && item.id==6) ||
            (row.id==6 && takesBothHands(item))
    }
    val next=if(stow) current-remove else (current-remove)+row
    fun look(rows:List<KitListing>):PackLook {
        fun picked(part:WornSlot)=rows.firstOrNull { it.id in part.patterns }
        val item=picked(slot)
        val hand=picked(WornSlot.HAND)
        val ammo=picked(WornSlot.AMMO)
        val shield=picked(WornSlot.SHIELD)
        val unloaded=isBow(hand) && (ammo==null || count(ammo)==0)
        val effect=when {
            item==null -> ""
            slot==WornSlot.HAND && unloaded -> "Two hands · needs arrows to shoot"
            else -> item.effect
        }
        val detail=when(slot) {
            WornSlot.HAND -> when {
                unloaded -> "Hand strikes only"
                isBow(hand) && ammo!=null -> "${ammo.name} · ${count(ammo)} shots"
                takesBothHands(hand) -> "Uses both hands"
                shield!=null -> "${shield.name} · ${shield.effect}"
                else -> "Offhand free"
            }
            WornSlot.AMMO -> when {
                !isBow(hand) -> "Equip a bow to shoot"
                unloaded -> "No shots ready"
                ammo!=null -> "${hand?.name} · ${count(ammo)} shots"
                else -> ""
            }
            WornSlot.SHIELD -> when {
                takesBothHands(hand) -> "${hand?.name} uses both hands"
                hand!=null -> hand.name
                else -> "Hand free"
            }
            WornSlot.HEAD,WornSlot.BODY,WornSlot.LEGS,WornSlot.FEET -> {
                val pieces=listOf(WornSlot.HEAD,WornSlot.BODY,WornSlot.LEGS,WornSlot.FEET)
                    .count { picked(it)!=null }
                if(pieces==4) "Armor 4/4 · +10% damage" else "Armor $pieces/4"
            }
            else -> ""
        }
        val art=rows.fold(0) { bits,e -> bits or (1 shl (e.id-1)) }
        return PackLook(art,item,effect,detail)
    }
    return PackComparison(slot,look(current),look(next),remove.filter { it!==row }.map { it.name },row.packed)
}
