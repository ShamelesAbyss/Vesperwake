// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** RRT1 page 5. Item numbers and effects follow Rust kit.rs.
 * No local inventory or tap prediction. */
private data class Pattern(val name: String, val cost: String, val effect: String)
private val patterns = arrayOf(
    Pattern("Empty", "", ""),
    Pattern("Reed spear", "1 wood 1 stone", "Reach 5 / +25%"),
    Pattern("Yew bow", "2 wood 1 moss", "Reach 8 / two hands"),
    Pattern("Wood arrows", "1 wood", "6 shots / +15%"),
    Pattern("Stone arrows", "1 wood 1 stone", "6 shots / +40%"),
    Pattern("Iron arrows", "1 wood 1 iron", "6 shots / +65%"),
    Pattern("Buckler", "2 wood 1 stone", "Offhand / +1 life"),
    Pattern("Moss hood", "1 wood 1 moss", "Head / +1 life"),
    Pattern("Bark coat", "2 wood 2 stone", "Chest / +1 life"),
    Pattern("Reed guards", "1 wood 1 moss", "Legs / half push"),
    Pattern("Spring boots", "1 wood 1 stone", "Feet / +12 lift ticks"),
    Pattern("Glow knot", "1 moss 1 Lumen", "Charm / longer guard"),
    Pattern("Field bench", "2 wood 1 stone", "Opens weapons 13-16"),
    Pattern("Wire sword", "1 wood 1 copper", "Reach 3 / +50%"),
    Pattern("Twin knives", "1 stone 2 copper", "Reach 2 / two 85% hits"),
    Pattern("Hook halberd", "1 wood 2 iron", "Reach 4 / +65%"),
    Pattern("Maul", "2 wood 3 stone", "Reach 2 / +90%"),
    Pattern("Prospect", "Copper pick", "Underfoot"),
    Pattern("Cut crystal", "1 Lumen", "For Hollow Mail"),
    Pattern("Press amber", "1 moss", "For Marrow Bow"),
    Pattern("Dawn Forge", "4 silver 3 slag", "Opens 21-25"),
    Pattern("Kite wings", "7 silver 1 slag", "+25 lift ticks"),
    Pattern("Hollow Mail", "3 silver 2 slag 5 crystal", "+2 life"),
    Pattern("Marrow Bow", "3 silver 2 slag 5 amber", "+30% shot"),
    Pattern("Star Dial", "2 silver 1 slag", "Longer guard"),
    Pattern("Oracle Key", "1 silver 4 slag", "Blocks embers")
)

internal fun RootsPanel.kitLabel(v: Int): String = when (v) {
    210 -> "Prev"
    211 -> "Next"
    212 -> when (p[15]) {
        17 -> if (p[13] == 1) "Silver" else "Slag"
        in 3..5 -> "Make 6"
        else -> "Make"
    }
    213 -> if (p[15] in 3..5) "Load" else "Equip"
    214 -> "Stow"
    else -> ""
}

private fun item(n: Int) = patterns.getOrElse(n) { patterns[0] }
internal fun RootsPanel.kitTitle(): String {
    val n = p[15]
    val state = when {
        n in 3..5 -> "  " + p[15 + n] + if (p[22] == n) " loaded" else "/60"
        p[6] == 214 -> "  Worn"
        p[6] == 213 -> "  Packed"
        p[25] == 9 -> "  Ready"
        else -> ""
    }
    return "$n/" + p[27] + "  " + item(n).name + state
}

internal fun RootsPanel.kitDetail(): String {
    val recipe = item(p[15])
    return if (p[25] == 9) {
        recipe.effect + "   /   Life +" + p[26] + "   Armor " + p[23] + "/4"
    } else recipe.cost + "   /   " + recipe.effect
}

internal fun RootsPanel.kitStatus(): String {
    val n = p[15]
    val missing = p[25]
    val supply = arrayOf("", "wood", "stone", "moss", "Lumen", "copper", "iron", "tool tier")
    when (missing) {
        in 1..7 -> return "Need " + supply[missing] + "   " + p[13] + "/" + p[14] + when (missing) {
            1 -> "   /   Fell a tree"
            7 -> "   /   River tools"
            else -> ""
        }
        8 -> return "Stack full"
        10 -> return "Make the field bench at 12 first"
        11 -> return "Win six distinct hunts to ascend"
        12 -> return "Build Dawn Forge at 20 first"
        14 -> return "Stand on exposed stone or deep slag"
    }
    if (n >= 17 && missing != 9) {
        val s = p[9]
        val gate = when (n) {
            21 -> "Kite"
            22 -> "Choir"
            23 -> "Saint"
            24 -> "Widow"
            25 -> "Kiln"
            else -> ""
        }
        val need = if (missing == 13 && gate.isNotEmpty()) " / $gate" else ""
        return "Ag " + (s ushr 24) + " Slag " + (s ushr 16 and 255) +
            " Gem " + (s ushr 8 and 255) + " Amber " + (s and 255) + need
    }
    if (n == 2 || n == 23) {
        return if (p[22] == 0) "Load arrows at 3-5 or strike by hand"
        else item(p[22]).name + "   /   " + p[p[22] + 15] + " shots"
    }
    if (n == 6) return "Pairs with spear or sword only"
    if (n == 12 || n == 20) return "Carried workshop   /   Pick tier " + p[24]
    return "Slot   " + item(p[10]).name + "   /   Hand   " + item(p[21]).name
}
