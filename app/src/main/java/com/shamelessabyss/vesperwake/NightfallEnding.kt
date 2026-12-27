// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** An idle WLD1 receipt from Rust. The same words carry health and anchor Y during a duel. */
internal enum class NightfallEnding(val title:String, passage:String, gift:String, seals:String="seven") {
    NULLBLOOM(
        "The Names Return",
        "A name rings out of the broken bell. Then another. By dawn the forest is loud with people calling to one another across the water. The last voice in the Choir is yours.",
        "Echo of the Choir · On every rematch you hear the warning earlier and have longer to respond."
    ),
    GILDED_ROT(
        "The Last Wick",
        "The Saint’s gold runs down the hive in thin bright threads. A child cups the last drop in a shell. At dusk the first window lights up. All along the shore, the others follow.",
        "Heart of Wax · Start every rematch with one extra life."
    ),
    CONVERGENCE(
        "The Lantern Choir",
        "A violet bell hangs from each bough in the orchard. The first drop of rain sets them ringing. Below the roots a dozen gold lights answer, one for every family coming home.",
        "Echo of the Choir and Heart of Wax · Every rematch begins with one extra life and gives you longer to answer warnings.",
        "eight"
    );

    val story = "$passage\n\n$gift\n\nAll $seals seals, the Star Mantle and Oracle Glass are yours. " +
        "The world stays open. Keep building, return to your home or challenge the bosses again.\n\n" +
        "VESPERWAKE\nA game by ShamelesAbyss\nBuilt with EIDOLITH and LUMEN\n\n" +
        "In loving memory of Ashlan Haley Rapponotti"

    companion object {
        fun read(p:IntArray?):NightfallEnding? {
            if(p==null || p.size!=28 || p[0]!=0x574c4431 || p[14]!=0 ||
                p[26]==90 || p[22] and 0x10==0) return null
            // Guard against an in-flight health packet before its first warning.
            return when {
                p[24]==1 && p[23]==7 && p[12]==0x37f -> NULLBLOOM
                p[24]==2 && p[23]==7 && p[12]==0x3bf -> GILDED_ROT
                p[24]==3 && p[23]==8 && p[12]==0x3ff -> CONVERGENCE
                else -> null
            }
        }
    }
}
