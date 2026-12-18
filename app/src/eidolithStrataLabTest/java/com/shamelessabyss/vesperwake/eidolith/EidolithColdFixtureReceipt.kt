// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Host bridge grammar: fixed-size identities and numeric synthetic fixture coordinates only. */
internal data class EidolithColdFixtureReceipt(
    val priorPid:Int,val tick:Long,val x:Int,val y:Int,val stock:List<Int>,val sha:String,
) {
    init {
        require(priorPid in 1..4_194_304 && tick in 1..9_007_199_254_740_991L)
        require(x in 0..65536 && y in 0..65536 && stock.size==4 && stock[0]==1 && stock.all { it in 0..1024 })
        require(sha.matches(Regex("[0-9a-f]{64}")))
    }
    fun encode()=listOf(priorPid,tick,x,y,stock.joinToString(","),sha).joinToString(":")
    companion object {
        private val format=Regex("([1-9][0-9]{0,6}):([1-9][0-9]{0,15}):([0-9]{1,5}):([0-9]{1,5}):([0-9]{1,4}(?:,[0-9]{1,4}){3}):([0-9a-f]{64})")
        fun decode(v:String):EidolithColdFixtureReceipt {
            require(v.length<=128)
            val (p,t,x,y,s,h)=requireNotNull(format.matchEntire(v)).destructured
            return EidolithColdFixtureReceipt(p.toInt(),t.toLong(),x.toInt(),y.toInt(),s.split(',').map(String::toInt),h)
                .also { require(it.encode()==v) }
        }
    }
}
