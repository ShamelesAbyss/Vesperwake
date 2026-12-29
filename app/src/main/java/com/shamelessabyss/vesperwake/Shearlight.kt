// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The cut is already paid. The old strip records where the light
 * came from. The new one may select a completely different tree. */
internal class Shearlight private constructor(
    val x:Int,val y:Int,private val species:Int,private val lean:Int,private val key:Int,
    val start:Long,private val session:Long,private val input:Long,private val mode:Long,
    private val epoch:Long,private val heroX:Double,private val heroY:Double,
    val windfall:Boolean=false
) {
    val relay get()=key and (1 shl 22)!=0
    val side get()=if(windfall)lean else if(key and (1 shl 20)!=0)-1 else 1
    val zone get()=key ushr 16 and 3
    val shelf get()=1.84f+.027f*((key ushr 1 and 32767)%3)
    val left get()=if(windfall)x+.5<heroX || (x+.5==heroX && lean<0) else x+.5+side*.7<heroX

    fun live(sid:Long,generation:Long,revision:Long,terrain:Long,tick:Long,hx:Double,hy:Double)=
        sid==session && generation==input && revision==mode && terrain==epoch &&
            tick>=start && tick-start<32 && hx==heroX && hy==heroY

    // Surface shoots keep the exact low ID. Only a deep ledge can carry
    // the exhausted bracket and zone bits. Check this again on every frame.
    fun spent(trees:IntArray)=visible(trees,1,0,if(windfall)key else (key and 0x3ffff) or (1 shl 19))

    private fun visible(trees:IntArray,stage:Int,hp:Int,word:Int):Boolean {
        if(trees.size !in 28..1792 || trees.size%28!=0)return false
        for(i in trees.indices step 7)if(trees[i+2]!=0 && trees[i]==x && trees[i+1]==y)
            return trees[i+2]==stage && trees[i+3]==species && trees[i+4]==hp &&
                trees[i+5]==lean && trees[i+6]==word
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
            // Palm the seed at the coat. The final lit lamp belongs to spores.
            else -> if(windfall)6 else 7
        }
        return TrailPose.entries[TrailPose.SHEAR_0.ordinal+step]
    }

    companion object {
        fun windfall(before:RootsPanel,after:IntArray,moss:Int,lumen:Int,newMoss:Int,newLumen:Int,
            sid:Long,generation:Long,revision:Long,terrain:Long,tick:Long,hx:Double,hy:Double):Shearlight? {
            val p=before.p
            if(sid<=0 || tick<0 || !hx.isFinite() || !hy.isFinite() ||
                lumen !in 0..8192 || newLumen!=lumen || !before.windfall ||
                RootsPanel.windfallReceipt(p,after,moss,newMoss)==null ||
                (p[21]!=-1 && p[21]!=1) || p[22] !in 0..65535)return null
            val cut=Shearlight(p[15],p[16],p[18],p[21],p[22],tick,sid,generation,revision,terrain,hx,hy,true)
            return cut.takeIf { it.visible(before.forest,p[17],p[19],p[22]) }
        }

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
