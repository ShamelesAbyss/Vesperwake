// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A one-shot, paused observation. No paths, clocks or trust are inferred on Android. */
internal class QuietVisit private constructor(
    val heading:String, val detail:String, val revision:Int, val ready:Boolean, val visits:Int, val kind:Int,
    val guidingRoot:Boolean, val atRoot:Boolean
) {
    val first get()=visits==0
    companion object {
        const val PAGE=108
        const val VISIT=274
        fun read(p:IntArray):QuietVisit? {
            if(p.size!=28 || p[0]!=0x424e4431 || p[1]<0 || p[2] !in 1..9 ||
                p[3]!=(if(p[2]==5)VISIT else 0) || p[4] !in 0..2 || p[5]!=2 ||
                p[7] !in 0..120 || p[14] !in 0..1 || p[15]!=p[4]*10 ||
                (16..27).any { p[it]!=0 })return null
            val stage=p[2]
            val visits=p[4]
            val name=localSpecies(p[6]) ?: return null
            if(stage>=6 && visits!=2 || stage==5 && visits==2 ||
                stage==4 && (visits==2 || p[7]==0))return null
            if(stage!=1 && !NightHeading.inBounds(p[8],p[9]))return null
            if(stage>=7) {
                if(!NightHeading.inBounds(p[10],p[11]) || p[13] !in -128..128 ||
                    stage==7 && p[12] !in 100..119 || stage==8 && p[12]!=1 ||
                    stage==9 && p[12]!=126)return null
            } else if((10..14).any { p[it]!=0 })return null
            val title=if(visits==2)"$name   ·   Trail companion" else "Quiet visits   ·   $visits / 2"
            val note=when(stage) {
                1->"Open Map → Guide and follow Nest. Leave room for the young one to return."
                2->"Stand on the same ledge, within eight tiles of the young one. Keep the path open."
                3->"Give it space. Return in dry daylight when danger has passed."
                4->"Stay nearby for another ${(p[7]+59)/60} s of play. Time pauses here."
                5->if(visits==0)"Two quiet visits build trust. No items are spent. Earlier builds cannot reopen this world after the first visit."
                    else "It remembers you. Visit again to find food and planting sites together."
                6->"It knows your step. Follow it to food, or carry a seed near a cut grove in clear daylight."
                else->{
                    val direction=when {
                        p[13]<0->"${-p[13]} west"
                        p[13]>0->"${p[13]} east"
                        else->"Here"
                    }
                    val verb=if(p[14]==1)"Waiting" else "Leading"
                    val source=when {
                        stage==7 -> "Stand beside the sprig and gather it when offered."
                        stage==8 -> "Use your pick to collect the moss."
                        p[14]==0 -> "Follow it to the stump. Wait for it to settle before planting."
                        else -> "Check the stump in Grove → Plant. Look for the shorter growing time in this report."
                    }
                    "$verb   ·   $direction   ·   ${p[10]}, ${p[11]}\n$source"
                }
            }
            return QuietVisit(title,note,p[1],stage==5,visits,p[6],stage==9,stage==9 && p[14]==1)
        }
    }
}
