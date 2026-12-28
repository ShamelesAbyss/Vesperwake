// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A lit, fully excavated cache can point at a recipe. Carry no vault
 * address, claim revision or authorization into the paused Workshop. */
internal class VaultTool(val goal:MineralTool,private val tier:Int) {
    fun target(stock:MineralStock):MineralTool? {
        if(stock.tier!=tier || stock.owned(goal))return null
        // The knife lets us mine the missing copper. It is never a cost
        // of the pick, and someone already carrying the ore can skip it.
        if(goal==MineralTool.PICK && tier==0 && stock.copper<goal.cost)return MineralTool.KNIFE
        return goal
    }
}

/** One exposed anchor. The native page never describes a buried coordinate. */
internal class VaultSign private constructor(
    val art:Drystone,val revision:Int,val verb:Int,val hint:String,val reward:String,val tool:VaultTool?
) {
    companion object {
        const val PAGE=104
        const val TAKE=272
        private val materials=listOf("flint","copper ore","iron ore")
        fun read(p:IntArray):VaultSign? {
            if(p.size!=28 || p[0]!=0x564c5431 || p[1]<0 || p[2] !in 1..3 ||
                p[7] !in 1..9 || p[8] !in -65536..65535 || p[9] !in -4096..4096 ||
                p[10]!=p[2]-1 || p[11]!=2 || p[12] !in 0..3 ||
                p[3]!=(if(p[7]==4) TAKE else 0) ||
                (4..6).any { p[it]!=0 } || p[14] !in 0..25 || p[14]>0 && p[7]!=1 || (15..27).any { p[it]!=0 })return null
            val stage=p[7]
            if(when(stage){
                1 -> p[13] !in 1..2
                2 -> p[13]!=2
                3 -> p[13]!=1
                else -> p[13]!=0
            })return null
            if(stage==4 && p[12]<p[10] || stage==7 && p[12]>=p[10])return null
            val name=materials[p[2]-1]
            val reward="+${p[11]} $name"
            val tool=if(stage==7)VaultTool(MineralTool.entries[p[10]-1],p[12]) else null
            val hint=when(stage) {
                1 -> if(p[14]==0)"Cairn   /   Dig beneath it for $name"
                    else Plumbline.hint(p[2],p[14])
                2 -> "Vault   /   Mine both seal stones"
                3 -> "Vault   /   Cut the last seal"
                4 -> "Interact   /   Collect $reward"
                5 -> "Pouch full   /   Make room for $name"
                6 -> "Vault emptied   /   Check Build → Plans"
                7 -> "Vault   /   Workshop → ${checkNotNull(tool).goal.title} · Tier ${p[10]}"
                9 -> "Guild lamp   /   Down to follow the steps"
                else -> "Vault   /   Stand on dry ground on foot"
            }
            return VaultSign(Drystone(p[8],p[9],p[2],stage,p[14]),p[1],p[3],hint,if(stage==9)"" else reward,tool)
        }
    }
}

/** Game lane only. Changes to terrain immediately invalidate an old seal. */
internal class VaultReader {
    private val words=IntArray(28)
    private val prior=IntArray(28)
    private var sign:VaultSign?=null
    private var session=0L
    private var tick=-1L
    private var epoch=-1L
    private var col=Int.MIN_VALUE
    private var row=Int.MIN_VALUE
    fun sample(sid:Long,now:Long,revision:Long,x:Int,y:Int,read:(IntArray)->Boolean):VaultSign? {
        if(sid<=0)return null
        if(sid==session && x==col && y==row && revision==epoch && now>=tick && now-tick<6)return sign
        val fresh=sid!=session || now<tick
        session=sid
        epoch=revision
        tick=now
        col=x
        row=y
        if(!read(words)){
            prior.fill(0)
            sign=null
        }else if(fresh || !prior.contentEquals(words)) {
            words.copyInto(prior)
            sign=VaultSign.read(words)
        }
        return sign
    }
    fun invalidate(){ session=0L;sign=null }
}
