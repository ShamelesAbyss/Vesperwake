// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Paused view of a keeper's directions. No map address, discovery or item action. */
internal class KeeperLetter private constructor(val speaker:String,val bearing:String,val tale:String,val guidance:String?=null) {
    companion object {
        const val PAGE=124
        private val guild=listOf("Nera  ·  Stonecutter","Orrin  ·  Ferryman","Siv  ·  Rigger")
        private val tales=listOf(
            "Two firs hold the old high path. We used to sling a bed between them to carry the sick. Look up for a rope against the needles.",
            "Count seven faces in the sand. My sister left her chisel under the middle one. Bring a copper pick and leave yourself a way up.",
            "At low water we crossed on the spokes. Look for a wheel in the reeds and follow the channel back to its broken intake.",
            "We set a lamp on the dry bank where the glass road meets the marsh. Take moss to the shallows. The fish come right up to your boots.",
            "The crews sewed glass into their nets to catch the first light. Look for a shallow shelf at the dawn shore and bring moss for bait.",
            "My father strung bells through the ribs of a wreck. Find the drowned beacon and work from the last strip of dry ground.",
            "The low bell used to blow off the ridge every winter. Bring one block to brace its vane. Watch where the wind takes the snow.",
            "Two pale seams mark the old way down. There’s a crane above them. Leave a stair as you dig. The old crew cut theirs into the west wall.",
            "The caravan walked by ear. Listen where the reeds run out. They set glass posts along the rise, each cut to a different pitch."
        )
        fun read(kiln:IntArray,p:IntArray?):KeeperLetter? {
            if(kiln.size!=28 || kiln[0]!=0x4b494c31 || kiln[26]!=3 || kiln[27]!=1 ||
                p==null || p.size!=28 || p[0]!=0x42494c4c || p[1]!=kiln[1] ||
                p[2]!=kiln[2] || p[2] !in guild.indices || p[3] !in 0..9 ||
                p[4] !in -1..1 || p[5] !in 0..3 || (p[4]==0)!=(p[5]==0) ||
                p[6] !in 0..1 || (p[4]==0 && p[6]!=0) || (7..27).any { p[it]!=0 })return null
            val speaker=guild[p[2]]
            if(p[3]==0)return if(p[5]!=0)null else KeeperLetter(speaker,"All nine trails",
                "You’ve walked every road in the book. This time, tell me what you saw. Your drawings are in Journal → Discoveries.")
            val side=if(p[4]<0)"west" else "east"
            val direction=when(p[5]) {
                0 -> "By this gate"
                1 -> "A short walk $side"
                2 -> "Further $side along the trail"
                else -> "A long journey $side"
            }
            val guidance=if(p[6]==1)
                "The $side exit is blocked. Check the bank just beyond the roof. Clear two cells of headroom or go round by the fire."
            else "Follow the forked pennant. Your map records the place when you arrive."
            return KeeperLetter(speaker,direction,tales[p[3]-1],guidance)
        }
    }
}
