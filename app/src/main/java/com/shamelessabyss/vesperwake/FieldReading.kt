// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One immutable SYN1 page. The renderer never reads the simulator directly. */
internal class FieldReading private constructor(
    val wildlife:String, val weather:String, val pasture:String?,
    val cost:String, val age:String, val terrain:String, val forage:ForageReading?,
    val family:FieldFamily?, val planting:PlantingWindow?, val visit:QuietVisit?, val flight:FlightReading?
) {
    companion object {
        const val PAGE=105
        fun read(p:IntArray,family:FieldFamily?=null,planting:PlantingWindow?=null,visit:QuietVisit?=null,flight:FlightReading?=null):FieldReading? {
            if(p.size!=28 || p[0]!=0x53594e31 || p[1] !in 1..32 || p[2] !in 0..14 ||
                p[3] !in 0..p[2] || p[4] !in 0..1 || p[5] !in 0..1 ||
                p[6]<0 || p[7]<p[6] || p[8]<0 || p[11] !in 1..1024 ||
                (14..19).any { p[it]<0 })return null
            val observation=if(p[19]==0) {
                if((20..27).any { p[it]!=0 })return null
                null
            } else ForageReading.decode(p) ?: return null
            val patch=when {
                p[9]==-1 && p[10]==-1 -> null
                p[9] !in 0..13 || p[10] !in 0..p[9] -> return null
                p[9]==0 -> "No exposed growing ground in this survey"
                else -> "Growth on ${p[10]} of ${p[9]} sampled soil tiles"
            }
            val weather=when {
                p[4]==1 && p[5]==1 -> "Rain above  ·  Under shelter"
                p[4]==1 -> "Rain  ·  Exposed"
                p[5]==1 -> "Dry  ·  Under shelter"
                else -> "Dry  ·  Open air"
            }
            return FieldReading(
                "${p[2]} awake  ·  ${p[3]} on alert",weather,patch,
                "Last step  ${p[6]} µs    ·    Peak sampled  ${p[7]} µs",
                "${p[1]} of 32 records  ·  ${p[11]} bytes reserved\nLast sample ${p[8]} ticks ago",
                "Rebuilds   ${p[14]} local  ·  ${p[15]} parallel\n"+
                "Pans   ${p[17]} local  ·  ${p[18]} parallel\n"+
                if(p[16]>0) "Worker pool ready" else "Local terrain sampling",observation,family,planting,visit?.takeIf { family?.nest!=null },flight
            )
        }
    }
}

/** Last evaluated sprig choice, distinct from the animal's subsequent movement. */
internal class ForageReading private constructor(val title:String,val trail:String,val trace:String,val kind:Int) {
    companion object {
        fun decode(p:IntArray):ForageReading? {
            if(p.size!=28 || p[19]<=0 || p[21] !in 1..5 || p[22] !in 0..2 ||
                p[23]<0 || p[24] !in 0..4 || p[25] !in 0..4 || p[26] !in 0..1 ||
                p[27] < -1 || p[24]+p[25]==0 ||
                (p[22]!=0 && p[23+p[22]]==0))return null
            val name=localSpecies(p[20]) ?: return null
            val pace=when(p[21]){1,2->"Cautious";3->"Measured";else->"Bold"}
            val action=when(p[22]){1->"Chose west";2->"Chose east";else->"Paused"}
            val sky=if(p[26]==1)"Rain" else "Dry"
            val choices=buildList {
                if(p[24]>0)add("west "+p[24])
                if(p[25]>0)add("east "+p[25])
            }.joinToString("   ·   ")
            val age=when(val seconds=p[23]/60){
                0->"just now"
                in 1..59->"$seconds s ago"
                else->"${seconds/60} min ago"
            }
            val output=if(p[27]<0)"" else "   ·   Score "+String.format(java.util.Locale.ROOT,"%.3f",p[27]/1000.0)
            return ForageReading("$name   ·   $pace","$action   ·   $sky   ·   $age\nSprigs in reach (tiles)   $choices",
                "CORTEX   ·   ${p[19]} choices$output",p[20])
        }
    }
}
