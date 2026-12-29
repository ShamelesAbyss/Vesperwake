// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Immutable projection of an intact, registered surface cabin. Never a map
 * pin or a recipe. Its lifetime ends with the world session. */
internal class Homestead(val x:Int,val y:Int,val boards:Int,val region:Int,
                         val roof:IntArray,val lamps:IntArray,
                         val bankOffset:Int=0,val bankStage:Int=0,
                         val roost:Int=0)

internal class HomesteadWindow {
    companion object {
        const val PAGE=120
        const val MAGIC=0x484f4d31
        const val BANK=0x42414e31
        const val ROOST=0x4c465431
    }
    private val words=IntArray(28)
    private val last=IntArray(28)
    private var session=0L
    private var tick=-1L
    private var epoch=0L
    private var house:Homestead?=null
    // Loft panels and home registration need not advance terrainEpoch.
    // Market can cast or reel while the clock stands still. Read HOM1 on
    // the very next sample after a confirmed change, even on a paused tick.
    fun accepted(verb:Int) {
        if(verb in 132..135 || verb in 169..175 || verb==218 || verb==219)tick=-1L
    }

    // World lane only. Never key residency to camera pans. Re-read paid edits
    // immediately. Recheck passive changes at most 12 ticks later.
    inline fun sample(sid:Long,time:Long,revision:Long,read:(IntArray)->Boolean):Homestead? {
        if(sid<=0L || time<0L || session!=sid || time<tick) {
            house=null
            session=sid
            tick=-1L
            if(sid<=0L || time<0L)return null
        }
        // While fishing or close to a roost, follow the flag and wing
        // signal. Keep the slower skyline cadence everywhere else.
        val interval=if((house?.bankStage ?: 0)>0 || (house?.roost ?: 0)>0)3 else 12
        if(tick>=0 && revision==epoch && time-tick<interval)return house
        tick=time
        epoch=revision
        words.fill(0)
        if(!read(words) || words[0]!=MAGIC)house=null
        else if(house==null || !words.contentEquals(last))house=decode()
        return house
    }

    private fun decode():Homestead? {
        if(!NightHeading.inBounds(words[1],words[2]) || words[3] !in 1..8 || words[4] !in 0..6)return null
        for(i in 5..17) {
            val height=words[i] and 15
            if(height>12 || (words[i] ushr 4)>12 || i in 10..12 && height<3)return null
        }
        when(words[18]) {
            0 -> if(words[19]!=0 || words[20]!=0)return null
            BANK -> if(words[4]<1 || (words[19] !in -6..-2 && words[19] !in 2..6) ||
                words[20] !in 0..2 || !NightHeading.inBounds(words[1]+words[19],words[2]))return null
            else -> return null
        }
        val roost=when(words[21]) {
            0 -> if(words[22]==0)0 else return null
            ROOST -> if(words[4]>=3 && words[22] in 0..1)1+words[22] else return null
            else -> return null
        }
        for(i in 23..27)if(words[i]!=0)return null
        words.copyInto(last)
        return Homestead(words[1],words[2],words[4],words[3],
            IntArray(13){words[it+5] and 15},IntArray(13){words[it+5] ushr 4},words[19],words[20],roost)
    }
}
