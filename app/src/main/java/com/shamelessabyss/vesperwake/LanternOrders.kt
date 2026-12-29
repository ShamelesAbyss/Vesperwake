// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A short-lived HSE1 receipt. Never keep a price or a verb across pauses.
 * Rust creates each quote and verifies the same revision again on resume. */
internal class LanternOrders private constructor(
    val revision:Int, val boards:Int, val copper:Long, val worker:NightStores.Trader,
    val offers:List<Offer>, val treeOffset:Int
) {
    class Offer(val person:NightStores.Trader,val verb:Int,val deal:String,val advice:String,val success:String) {
        val ready get()=verb!=0
    }

    val announcement get()=if(worker.boards<=boards)
        worker.label+" is on shift   ·   Special rate"
    else "Set "+worker.boards+" board"+(if(worker.boards==1)"" else "s")+" in Loft for "+worker.label+"’s shift"

    fun accepts(item:Offer)=item.ready && offers.any { it===item }

    companion object {
        const val PAGE=110
        private const val TAG=0x48534531
        private const val MAX_COINS=2147483647999999L

        fun read(p:IntArray):LanternOrders? {
            if(p.size!=28 || p[0]!=TAG || p[1]<0 || p[2] !in 0..6 || p[6] !in 1..3 ||
                p[7] !in 1..100 || p[8] !in 0..999 || (9..11).any { p[it] !in 0..8192 } ||
                p[12] !in 0..32 || p[21] !in -12..12 || (22..27).any {p[it]!=0})return null
            // The extra word names a tree in this quote only. Never infer
            // a discount from artwork, species, or a tree on a previous page.
            val bower=p[21]!=0
            if(bower && (p[2]<2 || p[14]!=0 ||
                p[19]!=when { p[7]==100 -> 4; p[10]==0 -> 2; else -> 0 }))return null
            val coins=(p[17].toLong() shl 32) or (p[16].toLong() and 0xffffffffL)
            if(coins !in 0..MAX_COINS)return null
            val shift=NightStores.Trader.entries[p[6]-1]
            val offers=NightStores.Trader.entries.mapIndexed { i,trader ->
                val verb=p[3+i]
                val price=p[13+i]
                val reason=p[18+i]
                if(reason !in 0..6 || reason==3 && coins>=price || (reason==1)!=(p[2]<trader.boards) ||
                    verb!=(if(reason==0)275+i else 0))return null
                if(!(bower && trader==NightStores.Trader.IVY) && price !in 1..999)return null
                val deal:String
                val receipt:String
                val shortage:String
                val capacity:String
                when(trader) {
                    NightStores.Trader.WICK -> {
                        if(reason==0 && (coins<price || p[11]>8189 || p[2]<6 && p[12]<3))return null
                        if(reason==2 || reason==6)return null
                        deal="Buy 3 Lumen for $price copper"
                        receipt="Wick   ·   3 Lumen packed"
                        shortage=if(p[2]==6)"Arrives by supply boat" else "Uses 3 of the bank’s ${p[12]} lamps"
                        capacity="Make room for 3 Lumen"
                    }
                    NightStores.Trader.IVY -> {
                        if(reason==0 && (coins<price || p[10]<1 || p[7]>=100))return null
                        if(reason==5 || reason==6)return null
                        val heal=minOf(90,100-p[7])
                        deal=when {
                            heal==0 -> "Herbal care"
                            bower -> "Restore $heal life for 1 moss"
                            else -> "Restore $heal life for 1 moss and $price copper"
                        }
                        receipt="Ivy   ·   Restored $heal life"
                        shortage="Moss   ·   ${p[10]} of 1"
                        capacity="Already at full life"
                    }
                    NightStores.Trader.BRAN -> {
                        if(reason==0 && (coins>MAX_COINS-price || p[8]<2 || p[9]<2))return null
                        if(reason in 3..5)return null
                        deal="Sell 2 timber and 2 earth for $price copper"
                        receipt="Bran   ·   Received $price copper"
                        shortage="Timber   ${p[8]} / 2     Earth   ${p[9]} / 2"
                        capacity=""
                    }
                }
                val advice=when(reason) {
                    1 -> "Stow ${trader.boards} boards in Loft"
                    3 -> "Short by ${price-coins} copper"
                    4 -> capacity
                    5 -> "Bank stock low   ·   Fill all six loft bays for deliveries"
                    6 -> "Spend some copper to make room"
                    else -> shortage
                }
                val note=when {
                    trader!=NightStores.Trader.IVY || p[2]<2 -> advice
                    bower -> {
                        val distance=kotlin.math.abs(p[21])
                        val side=if(p[21]<0)"west" else "east"
                        val tree=if(distance==1)"1 tile" else "$distance tiles"
                        val condition=when(reason) {
                            4 -> "Already at full life."
                            2 -> "Bring 1 moss."
                            else -> "No copper needed."
                        }
                        "Your tree · $tree $side\n$condition"
                    }
                    else -> "$advice. Grow a tree nearby and I’ll take just moss."
                }
                Offer(trader,verb,deal,note,receipt)
            }
            return LanternOrders(p[1],p[2],coins,shift,offers,p[21])
        }
    }
}
