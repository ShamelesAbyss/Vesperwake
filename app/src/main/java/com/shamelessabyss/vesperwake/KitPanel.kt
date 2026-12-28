// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** RRT1 page 5. Item numbers and effects follow Rust kit.rs.
 * No local inventory or tap prediction. */
private data class Pattern(val name: String, val cost: String, val effect: String)
private val patterns = arrayOf(
    Pattern("Empty", "", ""),
    Pattern("Reed spear", "1 wood 1 stone", "Reach 5 / +25%"),
    Pattern("Yew bow", "2 wood 1 moss", "Reach 8 / two hands"),
    Pattern("Wood arrows", "1 wood", "6 shots / +15% / Ember"),
    Pattern("Stone arrows", "1 wood 1 stone", "6 shots / +40% / Frost"),
    Pattern("Iron arrows", "1 wood 1 iron", "6 shots / +65% / Storm"),
    Pattern("Buckler", "2 wood 1 stone", "+1 life / faster guard"),
    Pattern("Moss hood", "1 wood 1 moss", "Head / +1 hunt life"),
    Pattern("Bark coat", "2 wood 2 stone", "Chest / +1 hunt life"),
    Pattern("Reed guards", "1 wood 1 moss", "Legs / half push"),
    Pattern("Spring boots", "1 wood 1 stone", "Feet / +12 lift ticks"),
    Pattern("Glow knot", "1 moss 1 Lumen", "Charm / longer guard"),
    Pattern("Field bench", "2 wood 1 stone", "Weapons 13-16 and 26-28"),
    Pattern("Wire sword", "1 wood 1 copper", "Reach 3 / +50%"),
    Pattern("Twin knives", "1 stone 2 copper", "Reach 2 / two 85% hits"),
    Pattern("Hook halberd", "1 wood 2 iron", "Reach 4 / +65% / stagger"),
    Pattern("Maul", "2 wood 3 stone", "Reach 2 / +90% / stagger"),
    Pattern("Prospect", "Copper pick", "Floor or adjacent wall"),
    Pattern("Cut crystal", "1 Lumen", "For Hollow Mail"),
    Pattern("Press amber", "1 moss", "For Marrow Bow"),
    Pattern("Dawn Forge", "4 silver 3 slag", "Opens 21-25"),
    Pattern("Kite wings", "7 silver 1 slag", "+25 lift ticks"),
    Pattern("Hollow Mail", "3 silver 2 slag 5 crystal", "+2 hunt life"),
    Pattern("Marrow Bow", "3 silver 2 slag 5 amber", "+30% shot"),
    Pattern("Star Dial", "2 silver 1 slag", "Longer guard"),
    Pattern("Oracle Key", "1 silver 4 slag", "Blocks embers"),
    Pattern("Windlass crossbow", "2 wood 1 copper 2 iron", "Reach 10 / twin shot / stagger"),
    Pattern("Fen sickle", "2 wood 1 moss", "Reach 3 / two 80% hits"),
    Pattern("Bell staff", "1 wood 1 Lumen 1 copper", "Reach 6 / +30% / longer guard")
)

internal const val KIT_LAST = 28
internal val kitBows = setOf(2, 23, 26)
internal val kitTwoHanded = kitBows + setOf(14, 15, 16, 28)
internal fun dawnHunt(item:Int)=when(item) {
    21->4
    22->7
    23->8
    24->3
    25->5
    else->0
}
private fun relicGate(id:Int) = if(id==27) "Defeat the Reed Regent" else "Defeat the Unstruck Bell"

// Read the ready quote only. p[13] is also the held amount on a shortage.
private val RootsPanel.hotIron get()=page==5 && p[0]==RootsPanel.QUERY &&
    p[15]==5 && p[5]==212 && p[25]==0 && p[13]==12 && p[20] in 0..48

internal fun RootsPanel.kitLabel(v: Int): String = when (v) {
    210 -> "Prev"
    211 -> "Next"
    212 -> when (p[15]) {
        17 -> if (p[13] == 1) "Silver below" else "Slag below"
        in 3..5 -> if(hotIron) "Make 12" else "Make 6"
        else -> "Make"
    }
    213 -> if (p[15] in 3..5) "Load" else "Equip"
    214 -> "Stow"
    225 -> "Heal +" + (100 - p[7]).coerceIn(0, 30)
    226 -> "Make 12"
    227 -> if (p[14] and 3 == 1) "Silver west" else "Slag west"
    228 -> if (p[14] ushr 2 == 1) "Silver east" else "Slag east"
    229 -> "Unmake 6"
    else -> ""
}

private fun item(n: Int) = patterns.getOrElse(n) { patterns[0] }
internal fun kitItemName(n:Int)=item(n).name
internal fun RootsPanel.kitTitle(): String {
    val n = p[15]
    val state = when {
        n in 3..5 -> "  " + p[15 + n] + "/60" + if (p[22] == n) " loaded" else ""
        p[6] == 214 -> "  Worn"
        p[6] == 213 -> "  Packed"
        p[25] == 9 -> "  Ready"
        else -> ""
    }
    return "$n/" + p[27] + "  " + item(n).name + state
}

internal fun RootsPanel.kitDetail(): String {
    val n = p[15]
    val recipe = item(n)
    val armor = if (p[23] == 4) "Set +10% damage" else "Armor " + p[23] + "/4"
    return when {
        hotIron -> "Cindercomb   /   1 wood 1 iron   /   12 shots +65%"
        p[5] == 225 -> "HP " + p[7] + "/100   /   1 moss 1 earth"
        n == 12 && p[25] == 9 -> "Weapons 13-16, 26-28   /   Heal   /   Arrows"
        p[5] == 226 -> item(p[22]).name + "   /   2 wood" + when (p[22]) {
            4 -> " 2 stone"
            5 -> " 2 iron"
            else -> ""
        }
        p[25] == 9 -> recipe.effect + "   /   " + armor
        else -> recipe.cost + "   /   " + recipe.effect
    }
}

internal fun RootsPanel.kitStatus(): String {
    val n = p[15]
    val missing = p[25]
    val supply = arrayOf("", "wood", "stone", "moss", "Lumen", "copper", "iron", "tool tier")
    when (missing) {
        in 1..7 -> return "Need " + supply[missing] + " " + p[13] + "/" + p[14] + when (missing) {
            1 -> "   /   Fell a tree in Grove"
            2 -> "   /   Dig below the soil"
            3 -> "   /   Cut green topsoil"
            4 -> "   /   Buy a lamp at Market"
            5 -> "   /   Mine with flint knife"
            6 -> "   /   Mine with copper pick"
            else -> if (p[14] == 1) "   /   River flint knife" else "   /   River copper pick"
        }
        8 -> return if (n in 3..5) "Need room for 6   /   Load and hunt" else "Stack full   /   Use at Dawn Forge"
        10 -> return "Make the field bench at 12 first"
        11 -> return "Win six distinct hunts to ascend"
        12 -> return "Build Dawn Forge at 20 first"
        13 -> when (p[13]) {
            1 -> return if (n == 22) "Nullbloom only   /   Try Marrow Bow" else "Gilded Rot only   /   Try Hollow Mail"
            2 -> return "Defeat " + when (dawnHunt(n)) {
                4 -> "Tempest Scribe"
                7 -> "Hollow Choir"
                8 -> "Saint of Wax"
                3 -> "Pearl Widow"
                else -> "Walking Furnace"
            } + " to unlock"
        }
        14 -> if (p[14] == 0) return "Find fresh rock   /   Stand beside a seam"
        15 -> return relicGate(n) + "   /   Field bench"
    }
    if (hotIron) return "Storm arrows   /   Double yield while the comb is hot"
    if (p[6] == 229) return "6 wood arrows for 1 timber   /   Have " + p[18]
    if (n == 12 && missing == 9) return "Heal with moss and earth   /   Reuse 6 wood arrows"
    if (n == 7 && missing == 9 && p[7] in 1..99 && p[5] != 225)
        return "Stand on ground with 1 moss and 1 earth"
    if (n in 17..25 && missing != 9) {
        val s = p[9]
        return "Silver " + (s ushr 24) + " Slag " + (s ushr 16 and 255) +
            " Crystal " + (s ushr 8 and 255) + " Amber " + (s and 255)
    }
    val twoHands = n in kitTwoHanded
    val wearsShield = p[17] and (1 shl 5) != 0
    if (twoHands && wearsShield) return "Two hands   /   Equipping stows Buckler"
    if (n == 6 && p[21] in kitTwoHanded)
        return "Equipping stows " + item(p[21]).name
    if (p[6] == 213 && p[10] != 0) return "Replaces " + item(p[10]).name + "   /   " + item(p[10]).effect
    if (n in kitBows) {
        return if (p[22] == 0) "Load arrows at 3-5 or strike by hand"
        else if(n==26) item(p[22]).name + "   /   " + p[p[22]+15] + " left   /   Last fires solo"
        else item(p[22]).name + "   /   " + p[p[22] + 15] + " shots"
    }
    if (n == 6) return "Pairs with spear, sword or sickle"
    if (n == 15) return "Snare   /   Catch a winding hunter at reach"
    if (n == 14) return "Crosscut   /   Aim high then low on one hunter"
    if (n == 27) return "Follow up quickly   /   Buckler fits"
    if (n == 28) return "Bell pulse guards you at close range"
    if (n == 20) return "Forge ready   /   Prospect at 17"
    if (p[6] == 214) return "Hunt life +" + p[26] + "   /   " +
        if (p[23] == 4) "Full set +10% damage" else "Full armor grants +10% damage"
    return "Slot   " + item(p[10]).name + "   /   Hand   " + item(p[21]).name
}

// The catalogue is a snapshot from one paused Rust session. A result only
// navigates to a pattern. Payment and equipping still need fresh Kit actions.
internal data class KitListing(val id:Int, val name:String, val cost:String,
    val effect:String, val state:String, val packed:Boolean, val available:Boolean,
    val comparison:String)

// RRT1 remains 28 words. Rows 12, 17 and 20 have no wearable slot, so
// their high bytes carry the three additional weapons. Accept an intact
// original catalogue or an intact extension, never a partial copy.
internal fun kitRows(page:IntArray):IntArray? {
    if(page.size!=28 || page[0]!=RootsPanel.QUERY) return null
    val carrier=intArrayOf(14,19,22)
    val extended=carrier.any { page[it] ushr 24 != 0 }
    val last=if(extended) KIT_LAST else 25
    if(page[2] !in 1..last) return null
    val rows=page.copyOf(last+3)
    if(extended) for((i,index) in carrier.withIndex()) {
        val extra=page[index] ushr 24
        if(extra and 128==0 || extra and 31>15) return null
        rows[index]=page[index] and 0xffffff
        rows[28+i]=(extra and 31) or ((extra and 32) shl 3) or
            ((extra and 64) shl 10) or (page[3] and (31 shl 17))
    }
    if(carrier.any { rows[it] ushr 17!=0 }) return null
    return rows
}

internal fun kitListings(page:IntArray,query:String,filter:Int):List<KitListing> =
    kitRows(page)?.let { describeKit(it,query,filter) }.orEmpty()

internal fun describeKit(page:IntArray,query:String,filter:Int):List<KitListing> {
    val terms=query.trim().split(Regex("\\s+"))
    return (1 until page.size-2).mapNotNull { id ->
        val row=page[id+2]
        val n=(row ushr 8) and 255
        val worn=row and 65536!=0
        val ready=(row and 255)==0
        val active=row ushr 17
        val state=when {
            worn && id in 3..5 -> "Loaded ×$n"
            worn -> "Worn"
            n>0 && id in 3..5 -> "Packed ×$n"
            n>0 -> "Packed"
            ready -> "Ready"
            row and 255==15 -> relicGate(id)
            row and 255==10 -> "Needs field bench"
            row and 255==11 -> "Needs Ascension"
            row and 255==12 -> "Needs Dawn Forge"
            else -> "Needs supplies or progress"
        }
        val compare=if(active!=0 && active!=id) "Equipped · "+item(active).name+" · "+item(active).effect else ""
        val p=item(id)
        val role=when(id) {
            22 -> "Nullbloom • Hollow Choir • Void Chord"
            23 -> "Gilded Rot • Saint of Wax • Golden Marrow"
            26 -> "Crossbow • forged"
            27 -> "Reed Regent relic • one hand"
            28 -> "Unstruck Bell relic • resists push"
            else -> ""
        }
        val text="$id ${p.name} ${p.cost} ${p.effect} $state $role"
        if((filter==1 && n==0) || (filter==2 && !ready) || (filter==3 && !worn) ||
            (filter==4 && id !in WornSlot.HAND.patterns) || (filter==5 && id !in 21..25 && id !in 27..28) ||
            terms.any { !text.contains(it,ignoreCase=true) && !Fieldnotes.matches(id,it) }) null
        else KitListing(id,p.name,p.cost,p.effect,state,n>0,ready,compare)
    }.sortedBy { when { it.packed->0;it.available->1;else->2 } }
}
