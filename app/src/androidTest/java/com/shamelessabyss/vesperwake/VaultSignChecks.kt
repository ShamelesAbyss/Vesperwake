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
        for(family in 1..3)for(stage in 1..8){
            val words=page(stage,family)
            val s=VaultSign.read(words)
            if(family==1 && stage==7) { check(s==null);continue }
            check(s!=null && s.art.family==family && s.art.stage==stage && (s.verb==272)==(stage==4))
            words.fill(-1)
            check(s.art.x == -41 && s.art.y==4 && s.hint.isNotBlank())
        }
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
        reader.invalidate()
        check(reader.sample(2,5,2,8,1){false}==null)
    }
}
