// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.TrailPose.*

internal data class Technique(val name:String, val steps:List<String>, val frames:List<TrailPose>)

/** Indexed by the Kit pattern, independent of inventory order or the current hand.
 * Each caption stays beside its illustration. Only the live fight can award a move. */
internal object Fieldnotes {
    private fun page(name:String, first:TrailPose, a:String, second:TrailPose, b:String,
                     third:TrailPose, c:String) =
        Technique(name, listOf(a, b, c), listOf(first, second, third))

    private val pages = mapOf(
        1 to page("Slipwake",
            SLIP_0, "Face the shooter on dry ground.",
            SLIP_4, "Flick Mount toward the bolt as it nears.",
            FLECHE, "Thrust at that hunter as your boots land."),
        2 to page("Backdraw",
            LOOSE_LEVEL_0, "Load arrows. Parry a hunter’s bolt.",
            LOOSE_LEVEL_2, "Stand on dry ground 5 to 9 tiles away.",
            LOOSE_LEVEL_5, "Land a direct shot to cover your retreat."),
        5 to page("Stormglass",
            LOOSE_LOW_1, "Load iron arrows in a Yew or Marrow bow.",
            LOOSE_LOW_3, "Wait for a hunter to take aim in water.",
            LOOSE_LOW_4, "Fire into the bed just short of its feet."),
        6 to page("Parry",
            GUARD_RAISE, "Pair the buckler with a one-handed weapon.",
            PARRY_CONTACT, "Tap Guard just before a bolt hits.",
            PARRY_SWEEP, "Strike while the mint ring lasts."),
        13 to page("Silkcut",
            SILK_0, "Face the incoming bolt with Guard down.",
            SILK_3, "Swing level into it just before impact.",
            SILK_6, "Strike again as the blade flashes."),
        14 to page("Crosscut",
            CROSS_0, "Get within two tiles on dry ground.",
            CROSS_2, "Aim a little high and strike.",
            CROSS_3, "As the ring clears, cut low at that foe."),
        15 to page("Snare",
            SNARE_0, "Keep a dry, level path to one hunter.",
            SNARE_1, "Aim straight from about 3.5 tiles away.",
            SNARE_3, "Strike as it takes aim. Stay grounded."),
        16 to page("Heelstrike",
            MAUL_LOAD, "Parry a bolt on clear, dry ground.",
            ANVIL_TURN, "Get between two hunters within 4.5 tiles.",
            ANVIL_CRUSH, "When both take aim, strike straight down."),
        23 to page("Frost and Return",
            LOOSE_HIGH_0, "Load stone arrows before a hunt.",
            LOOSE_HIGH_2, "Hit the moving mark with Frost arrow.",
            LOOSE_HIGH_5, "Parry. On Return, cast at the open core."),
        26 to page("Twin shot",
            LOOSE_LOW_0, "Load at least two arrows.",
            LOOSE_LOW_2, "Aim at a hunter as its warning appears.",
            LOOSE_LOW_5, "Fire the pair to interrupt its shot."),
        27 to page("Recurve",
            RECURVE_0, "Aim Throw blade high on a boss warning.",
            RECURVE_4, "On a miss, stay near the green trail.",
            RECURVE_6, "Tap Guard as the blade comes home."),
        28 to page("Needle",
            CHANNEL_0, "Save 60 focus and parry a hunter’s bolt.",
            CHANNEL_2, "Stand 5 to 9 tiles away on dry ground.",
            CHANNEL_4, "Aim straight and fire three tight bolts.")
    )

    // A second leaf shares its weapon and the current Hero, never the
    // selected step or the cached picture of the first technique.
    private val reverse=mapOf(
        1 to page("Shorthaft",
            SHORT_0, "Face a hunter on level ground.",
            SHORT_1, "Thrust straight as it aims, 1.25 to 3 tiles away.",
            SHORT_5, "Copper sparks mean the shot broke."),
        2 to page("Sunshot",
            LOOSE_LOW_0, "Light the floor crystal under the Hollow Sun.",
            LOOSE_LOW_3, "Fall over it. Release lock and aim straight down.",
            LOOSE_LOW_5, "Fire once to rise. Land before another lift."),
        13 to page("Crowncut",
            CROWN_0, "Face a bolt with Guard down.",
            CROWN_1, "Slash about 30 degrees up just before impact.",
            CROWN_6, "Return the bolt to recover up to 40 focus."),
        14 to page("Reprise",
            CROSS_2, "Land Crosscut. Follow the shove.",
            CROSS_1, "Finish that hunter with a level third cut.",
            CROSS_5, "On the gold line, turn. Recover twice as fast."),
        15 to page("Wingover",
            SAIL_0, "Glide down toward a hunter drawing a shot.",
            PLUNGE, "Aim the hook down and across. Hit before it fires.",
            SAIL_2, "Steer through the catch. Release to coast."),
        16 to page("Bellvault",
            WINDRUN_3, "Run at full stride on dry, level ground.",
            BELLVAULT_0, "Finish one aiming hunter just over two tiles ahead.",
            BELLVAULT_2, "Jump while the paired arrows rise. Steer in flight."),
        26 to page("Rainpin",
            AIR_RISE, "Load two arrows in the Windlass. Jump over open air.",
            LOOSE_LOW_1, "At the top, aim down and across.",
            LOOSE_LOW_5, "Fire both shafts in a tight, fast pair."),
        28 to page("Hushbell",
            CHANNEL_1, "Stand on dry ground with 60 focus. Lower Guard.",
            CHANNEL_3, "Let the hunters’ bolts come within three tiles.",
            CHANNEL_5, "Aim straight up. Attack to break shots on both sides.")
    )
    private val skirl=page("Skirl",
        SLIP_1, "Load a Yew or Marrow bow on dry ground.",
        SLIP_6, "Flick Mount through an incoming bolt.",
        LOOSE_LEVEL_1, "As cover ends, shoot back for a faster arrow.")
    private val book=pages.mapValues { (item,first) ->
        listOfNotNull(first,reverse[item],if(item==2)skirl else null)
    }

    fun lessons(item:Int):List<Technique> = book[item].orEmpty()
    fun forItem(item:Int):Technique? = pages[item]
    fun matches(item:Int,term:String) = lessons(item).any { it.name.contains(term,ignoreCase=true) }
}
