// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One immutable SYN1 page. The renderer never reads the simulator directly. */
internal class FieldReading private constructor(
    val wildlife:String, val weather:String, val pasture:String?,
    val cost:String, val age:String, val terrain:String
) {
    companion object {
        const val PAGE=105
        fun read(p:IntArray):FieldReading? {
            if(p.size!=28 || p[0]!=0x53594e31 || p[1] !in 1..32 || p[2] !in 0..14 ||
                p[3] !in 0..p[2] || p[4] !in 0..1 || p[5] !in 0..1 ||
                p[6]<0 || p[7]<p[6] || p[8]<0 || p[11] !in 1..1024 ||
                (14..18).any { p[it]<0 } || (19..27).any { p[it]!=0 })return null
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
                if(p[16]>0) "Worker pool ready" else "Local terrain sampling"
            )
        }
    }
}
