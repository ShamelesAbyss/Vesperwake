// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One paused FLT1 observation in GENESIS habitat order. No Android flight clock. */
internal class FlightReading private constructor(
    val heading:String,val detail:String,val owl:Boolean,val west:Boolean,val progress:Float
) {
    companion object {
        const val PAGE=109
        private val labels=arrayOf("Auroral Sea","Dreadtide","Lanternfen","Vitrial Steppe",
            "Sunscar","Rimepeak","Windgrass","Cloudpine")
        fun read(p:IntArray):FlightReading? {
            if(p.size!=28 || p[0]!=0x464c5431 || p[1] !in 1..3 ||
                p[4] !in 7..12 || p[4]==p[3] || p[13] !in 5..12 ||
                p[12] !in 0..1799 || (14..27).any { p[it]!=0 })return null
            val source=when(p[2]){20->8;28->12;else->return null}
            if(p[3]!=source || p[5]==p[7] ||
                !NightHeading.inBounds(p[5],p[6]) || !NightHeading.inBounds(p[7],p[8]) ||
                !NightHeading.inBounds(Math.floorDiv(p[9],16),Math.floorDiv(p[10],16)))return null
            val food=when(p[11]){1->"moss";in 100..119->"sprig";else->return null}
            val name=localSpecies(p[2]) ?: return null
            val home=labels[source-5]
            val landing=labels[p[4]-5]
            val here=labels[p[13]-5]
            val stage=when(p[1]) {1->"On the wing";2->"Feeding";else->"Flying home"}
            val returning=p[1]==3
            val start=if(returning)p[7] else p[5]
            val end=if(returning)p[5] else p[7]
            val direction=if(end<start)"west" else "east"
            val journey=if(returning)"$landing $direction to $home" else "$home $direction to $landing"
            val feet=if(p[1]==2)"At $here" else "Over $here"
            val progress=(p[9]-start*16-8).toFloat()/((end-start)*16)
            return FlightReading("$name   ·   $stage",
                "$journey\n$feet   ·   $food at ${p[7]}, ${p[8]}",
                p[2]==28,end<start,progress.coerceIn(0f,1f))
        }
    }
}
