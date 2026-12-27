// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Immutable KIL1 receipt from the paused world. No Android price or entitlement logic. */
internal class WayfireKiln private constructor(
    val revision:Int,val lit:Int,val station:String,val access:Int,val coins:Long,
    val supplies:String,val offers:List<Offer>,val keeper:Boolean,val letter:KeeperLetter?
) {
    class Offer(val title:String,val effect:String,val badge:Int,val price:String,
                val reason:String?,val verb:Int,val result:String,
                val material:String,val held:Int,val needed:Int,val fee:Int,val lights:Int)

    val hint get()=if(keeper)"All copper fees are halved. Material costs and required fires stay the same. Leave the doorway clear for grazers in the rain." else when(access) {
        0 -> "Find a wayfire in Map → Guide. Stand beneath its arch."
        1 -> "Draw your weapon and strike here. Clear the patrol to light this kiln."
        2 -> "Move under the flame with a clear path to the hearth."
        3 -> "Choose one recipe. The kiln takes payment when you return to the trail."
        else -> "Finish the fight, put away your hook and stand on foot under the flame."
    }

    companion object {
        const val PAGE=102
        private val names=listOf("Moss balm","Fired masonry","Frost quiver","Lightglass")
        private val materials=listOf("","moss","earth","stone")
        private val badges=listOf(-2,-3,4,-4)
        fun read(p:IntArray,waybill:IntArray?=null):WayfireKiln? {
            if(p.size!=28 || p[0]!=0x4b494c31 || p[1]<0 || p[2] !in -1..2 ||
                p[7] !in 0..3276 || p[11] !in 0..499999 || (12..15).any { p[it] !in 0..8192 } ||
                p[16] !in 1..100 || p[17] !in 0..60 || p[26] !in 0..4 || p[27] !in 0..1 || p[27]==1 && p[26]!=3 ||
                (p[26]==0)!=(p[2]==-1) || (p[26]>=2 && p[7]==0))return null
            val copper=(p[11].toLong() shl 32) or (p[10].toLong() and 0xffffffffL)
            val offers=ArrayList<Offer>(4)
            repeat(4) { i ->
                val verb=p[i+3]
                val price=p[18+i]
                val fee=price and 255
                val need=price ushr 8 and 15
                val material=price ushr 12 and 15
                val output=price ushr 16 and 255
                val lights=price ushr 24
                val state=p[22+i]
                if(material !in 1..3 || fee==0 || need==0 || lights !in 1..2 || state !in 0..5 ||
                    (p[26]!=3)!=(state==1) || verb!=(if(state==0)268+i else 0) ||
                    (output==0 && (i!=0 || state==0)))return null
                val reason=when(state) {
                    0,1 -> null
                    2 -> "Light $lights wayfires to unlock"
                    3 -> if(i==0)"Already at full health" else "Make space for a full batch"
                    4 -> "Gather more ${materials[material]}"
                    else -> "Need more copper"
                }
                val result=when(i) {
                    0 -> if(output>0) "Heal $output HP" else "Restore health"
                    1 -> "$output stone"
                    2 -> "$output arrows"
                    else -> "$output Lumen"
                }
                val effect=when(i) {
                    0 -> "Use immediately"
                    1 -> "For walls and supports"
                    2 -> "Frost ammunition for a bow"
                    else -> "Place a lamp or raise a ward"
                }
                offers+=Offer(names[i],"$result  ·  $effect",badges[i],
                    "$need ${materials[material]}  +  $fee copper",reason,verb,
                    if(i==0)"Restored $output HP" else "Made $result",
                    materials[material],p[11+material],need,fee,lights)
            }
            val title=if(p[27]==1)"Gatehouse  ·  Keeper’s rates" else when(p[2]) {
                0 -> "Stone gate  ·  Half price masonry"
                1 -> "Waterside  ·  Half price balm and glass"
                2 -> "Clifftop  ·  Half price arrows"
                else -> "Cold hearth"
            }
            return WayfireKiln(p[1],p[7],if(p[26]>=2)title else "Cold hearth",p[26],copper,
                "${p[16]} HP  ·  ${p[12]} moss  ·  ${p[13]} earth  ·  ${p[14]} stone  ·  ${p[15]} Lumen  ·  ${p[17]} stone arrows",offers,p[27]==1,KeeperLetter.read(p,waybill))
        }
    }
}
