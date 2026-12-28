// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The cut is already paid. The old strip records where the light
 * came from. The new one may select a completely different tree. */
internal class Shearlight private constructor(
    val x:Int,val y:Int,private val species:Int,private val lean:Int,private val key:Int,
    val start:Long,private val session:Long,private val input:Long,private val mode:Long,
    private val epoch:Long,private val heroX:Double,private val heroY:Double
) {
    val relay get()=key and (1 shl 22)!=0
    val side get()=if(key and (1 shl 20)!=0)-1 else 1
    val zone get()=key ushr 16 and 3
    val shelf get()=1.84f+.027f*((key ushr 1 and 32767)%3)
    val left get()=x+.5+side*.7<heroX

    fun live(sid:Long,generation:Long,revision:Long,terrain:Long,tick:Long,hx:Double,hy:Double)=
        sid==session && generation==input && revision==mode && terrain==epoch &&
            tick>=start && tick-start<32 && hx==heroX && hy==heroY

    fun spent(trees:IntArray):Boolean {
        if(trees.size !in 28..1792 || trees.size%28!=0)return false
        for(i in trees.indices step 7)if(trees[i]==x && trees[i+1]==y)
            return trees[i+2]==1 && trees[i+3]==species && trees[i+4]==0 && trees[i+5]==lean &&
                trees[i+6]==((key and 0x3ffff) or (1 shl 19))
        return false
    }

    fun pose(tick:Long):TrailPose {
        if(tick<start || tick-start>=32)return TrailPose.NORMAL
        val step=when((tick-start).toInt()) {
            in 0..2 -> 0
            in 3..6 -> 1
            in 7..10 -> 2
            in 11..14 -> 3
            in 15..17 -> 4
            in 18..21 -> 5
            in 22..25 -> 6
            else -> 7
        }
        return TrailPose.entries[TrailPose.SHEAR_0.ordinal+step]
    }

    companion object {
        fun paid(before:RootsPanel,after:IntArray,moss:Int,lumen:Int,newMoss:Int,newLumen:Int,
            sid:Long,generation:Long,revision:Long,terrain:Long,tick:Long,hx:Double,hy:Double):Shearlight? {
            val p=before.p
            val key=before.spore
            if(sid<=0 || tick<0 || before.page!=1 || !Sporelight.lit(key) ||
                key!=Sporelight.host(1,p,before.forest) || (3..6).none { p[it]==131 } ||
                p[9] !in 1..2 || p[24]<1 || after.size!=28 || after[0]!=RootsPanel.QUERY ||
                after[7]<=0 || after[8]!=p[8] || after[9]!=p[9] || after[24]!=p[24]-1 ||
                after[25]!=p[25] || moss !in 0..8190 || lumen !in 0..8191 ||
                newMoss!=moss+2 || newLumen!=lumen+1)return null
            return Shearlight(p[15],p[16],p[18],p[21],key,tick,sid,generation,revision,terrain,hx,hy)
        }
    }
}
