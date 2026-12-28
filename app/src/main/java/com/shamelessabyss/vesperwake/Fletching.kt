// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Snapshot of an accepted primary shot. The direction and fletching are
 * captured before the last arrow leaves the loadout. Rust supplies every
 * remaining recovery tick and remains free to interrupt it. */
internal class Fletching private constructor(
    private val session:Long,private val fired:Long,
    val weapon:Int,val arrow:Int,val tilt:Int,val left:Boolean?,val burst:Sunshot?,
) {
    private val span=if(weapon==26)18 else 11

    fun pose(sid:Long,tick:Long,worn:Int,recovery:Int):TrailPose? {
        if(session!=sid || tick<fired || tick-fired>=span || recovery !in 1..span ||
            tick-fired!= (span-recovery).toLong() || !worn.hasKit(weapon))return null
        val step=(span-recovery)*6/span
        return TrailPose.entries[TrailPose.LOOSE_HIGH_0.ordinal+(tilt+1)*6+step]
    }

    companion object {
        // This is an equipment hint only. Rust resolves footing, the
        // shot's path, the first contact and the expiry of the opening.
        fun backdraw(worn:Int):Boolean {
            val bow=worn and ((1 shl 1) or (1 shl 22) or (1 shl 25))
            val arrow=worn and 28
            return (bow==2 || bow==(1 shl 22)) && (arrow==4 || arrow==8 || arrow==16)
        }

        fun accepted(sid:Long,tick:Long,worn:Int,vector:Int,burst:Sunshot?=null):Fletching? {
            val dx=vector shr 16
            val dy=vector.toShort().toInt()
            if(sid<=0 || tick<0 || vector==0 || dx !in -100..100 || dy !in -100..100)return null
            val weapon=when(worn and ((1 shl 1) or (1 shl 22) or (1 shl 25))) {
                1 shl 1 -> 2
                1 shl 22 -> 23
                1 shl 25 -> 26
                else -> return null
            }
            val arrow=when(worn and 28) {
                4 -> 3
                8 -> 4
                16 -> 5
                else -> return null
            }
            val tilt=when {
                abs(dy)*2<abs(dx) -> 0
                dy<0 -> -1
                else -> 1
            }
            return Fletching(sid,tick,weapon,arrow,tilt,if(dx==0)null else dx<0,burst)
        }
    }
}
