// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object VaultSignChecks {
    fun verify() {
        fun page(stage:Int=4,family:Int=2) = IntArray(28).apply {
            this[0]=0x564c5431
            this[1]=43
            this[2]=family
            this[3]=if(stage==4)272 else 0
            this[7]=stage
            this[8]=-41
            this[9]=4
            this[10]=family-1
            this[11]=2
            this[12]=if(stage==7)0 else 2
            this[13]=when(stage){1,2->2;3->1;else->0}
        }
        for(family in 1..3)for(stage in 1..9){
            val words=page(stage,family)
            val s=VaultSign.read(words)
            if(family==1 && stage==7) { check(s==null);continue }
            check(s!=null && s.art.family==family && s.art.stage==stage && (s.verb==272)==(stage==4))
            words.fill(-1)
            check(s.art.x == -41 && s.art.y==4 && s.hint.isNotBlank())
            check((s.tool!=null)==(stage==7))
            if(stage==9)check(s.verb==0 && s.reward.isEmpty() && s.hint.contains("Down"))
            if(stage==7) {
                val title=if(family==2)"Flint Knife" else "Copper Pick"
                check(s.hint.contains("Workshop → $title") && s.hint.contains("Tier ${family-1}"))
                check(!s.hint.contains("-41") && s.hint.length<=62)
            }
        }
        for(family in 1..3) {
            val lines=mutableSetOf<String>()
            for(depth in 1..25) {
                val p=page(1,family).apply { this[14]=depth }
                val a=checkNotNull(VaultSign.read(p))
                p.fill(0)
                check(a.art.depth==depth && a.art.y==4 && a.hint.startsWith("$depth down"))
                check(a.verb==0 && a.hint.length<=48 && a.tool==null)
                lines+=a.hint.substringAfter('/')
                for(stage in 2..9)check(VaultSign.read(page(stage,family).apply {this[14]=depth})==null)
            }
            check(lines.size==3)
        }
        for(n in listOf(-1,26,Int.MAX_VALUE))check(VaultSign.read(page(1).apply {this[14]=n})==null)
        check(VaultSign.read(page(1).apply {this[15]=1})==null)
        fun stock(tier:Int,copper:Int,stone:Int=0)=checkNotNull(
            MineralStock.read(intArrayOf(tier,0,copper,0),stone))
        val copper=checkNotNull(VaultSign.read(page(7,2))?.tool)
        val iron=checkNotNull(VaultSign.read(page(7,3))?.tool)
        val flintHeld=checkNotNull(VaultSign.read(page(7,3).apply { this[12]=1 })?.tool)
        check(copper.target(stock(0,0))==MineralTool.KNIFE && copper.target(stock(1,0))==null)
        check(iron.target(stock(0,2))==MineralTool.KNIFE && iron.target(stock(0,3))==MineralTool.PICK)
        check(iron.target(stock(1,3))==null && flintHeld.target(stock(2,3))==null)
        check(flintHeld.target(stock(1,0))==MineralTool.PICK)
        check(flintHeld.target(stock(1,2))!!.missing(stock(1,2))=="1 copper + 2 stone")
        check(flintHeld.target(stock(1,3,2))!!.missing(stock(1,3,2)).isEmpty())
        check(VaultSign.read(page(7,3).apply { this[12]=2 })==null)
        for((i,v) in listOf(0 to -1,1 to -1,2 to 4,3 to 271,7 to 0,7 to 5,8 to 65536,
            9 to 4097,10 to 0,11 to 3,12 to 0,13 to 1,14 to 7,27 to 1))
            check(VaultSign.read(page().also { it[i]=v })==null)
        val reader=VaultReader()
        var reads=0
        var stage=4
        fun sample(tick:Long,x:Int=9,epoch:Long=1,sid:Long=1)=reader.sample(sid,tick,epoch,x,1) {
            reads++
            page(stage).copyInto(it)
            true
        }
        val first=sample(5)
        check(first!=null && sample(10)===first && reads==1)
        stage=6
        check(sample(10,epoch=2)?.art?.stage==6 && reads==2)
        check(sample(11,x=8,epoch=2)?.verb==0 && reads==3)
        stage=1
        check(sample(17,x=8,epoch=2)?.art?.stage==1 && reads==4)
        check(sample(3,x=8,epoch=2)!=null && reads==5)
        check(sample(4,x=8,epoch=2,sid=2)!=null && reads==6)
        stage=7
        check(sample(5,x=8,epoch=3,sid=2)?.tool?.goal==MineralTool.KNIFE)
        stage=9
        reader.invalidate()
        check(sample(5,x=8,epoch=3,sid=2)?.art?.stage==9)
        reader.invalidate()
        check(reader.sample(2,5,2,8,1){false}==null)
    }
}
