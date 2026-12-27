// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Sandbox
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** Paused RRT1 receipts only. A blueprint cannot create a verb, a building or a worker. */
internal class HomePlan private constructor(
    val session:Long,val pause:Long,private val camp:IntArray,private val loft:IntArray?,
    val actions:List<Work>
) {
    class Work(val revision:Int,val verb:Int,val title:String,val price:String,val detail:String,
               val success:String,val afterMask:Int?=null)
    val x=camp[15]
    val floor=camp[16]
    val timber=camp[8]
    val earth=camp[20]
    val complete=camp[27]==1
    val loftMask=loft?.get(10)
    val atHome=camp[17]==1
    val home=when(camp[17]) { 0 -> "Spawn"; 3 -> "Damaged home"; else -> "Home" }+
        "  ·  ${camp[18]}, ${camp[19]-1}"
    val position="Here  ·  $x, ${floor-1}"
    val supplies="$timber timber   ·   $earth earth   ·   ${camp[10]} moss"
    val shelter=when {
        atHome -> "Home established"
        complete -> "Shelter complete"
        camp[22]<0 -> "Choose a clear site"
        camp[17]==3 && here(camp) -> "Mend this home"
        else -> "Cabin plan"
    }
    val cost=if(!complete && camp[22]>=0) "${camp[22]} timber + ${camp[23]} earth" else null
    val shortage=if(cost==null)null else listOfNotNull(
        (camp[22]-timber).takeIf{it>0}?.let{"$it timber"},
        (camp[23]-earth).takeIf{it>0}?.let{"$it earth"}
    ).joinToString(" + ").takeIf{it.isNotEmpty()}
    val next=when {
        camp[14]!=0 -> "Open Dig and dig free before building."
        camp[13]!=1 -> "Stand on solid ground. Open the plan again after landing."
        atHome && loft?.get(13)==3 -> "Check the roof, floor and both entrances. Stand in reach of every bay."
        atHome && loft?.get(13)==1 -> when {
            loft[9]==6 -> "Loft full. Open Shop for local commissions."
            loft[19]==0 -> "No free loft slots. Use Camp to reclaim spare panels outside the cabin."
            timber==0 -> "Cut a tree in Grove. Bring back timber for the loft."
            else -> LanternHouse.next(loft[9])+"."
        }
        atHome -> "Protect the roof and keep both doors clear. Visit Camp for shelter work."
        actions.any { it.verb==218 } -> "Make this surface cabin your return point."
        complete -> "A shelter can become home only where Camp offers Set home. Try the surface away from spawn."
        camp[22]<0 -> "Find three level, dry blocks away from spawn. Leave two empty rows inside, clear nearby trees and allow space for a roof."
        shortage!=null -> "Missing $shortage. "+listOfNotNull(
            "Cut trees in Grove.".takeIf { timber<camp[22] },
            "Mine soil with the pick.".takeIf { earth<camp[23] }).joinToString(" ")
        actions.any { it.verb==215 } -> "Ready here. Existing panels and solid roof tiles count toward the build."
        else -> "Supplies ready. Camp cannot fit this work here. Try another clear site."
    }
    val returnHint=if(!here(camp) && camp[17]!=0) {
        val dx=camp[18]-x
        val dy=camp[19]-floor
        listOfNotNull(if(dx==0)null else "${abs(dx)} "+if(dx<0)"west" else "east",
            if(dy==0)null else "${abs(dy)} "+if(dy<0)"up" else "down").joinToString(" · ")
    } else null

    fun accepts(job:Work)=actions.any { it===job }

    companion object {
        private fun here(p:IntArray)=p[15]==p[18] && p[16]==p[19]
        private fun receipt(p:IntArray)=p.size==28 && p[0]==RootsPanel.QUERY && p[1]>=0 &&
            p[2] in 0..1 && p[7] in 1..100 && p[8] in 0..999
        private fun offered(p:IntArray,v:Int)=(3..6).any{p[it]==v}

        /** A loft is a separate six-bit ledger at the active home. Never substitute
         * the floor or wall count of a different location for its actual boards. */
        private fun validLoft(c:IntArray,p:IntArray):Boolean {
            if(!receipt(p) || c[17]==0 || p[15]!=c[18] || p[16]!=c[19] ||
                p[2]!=c[2] || p[7]!=c[7] || p[8]!=c[8] || p[13] !in 1..4 ||
                p[10] !in 0..63 || p[19] !in 0..63 || (p[10] and p[19])!=0 ||
                p[9]!=Integer.bitCount(p[10]))return false
            if(p[13]!=1)return (3..6).all{p[it]==0}
            return c[17]==1 && here(c) && p[17]==minOf(p[8],Integer.bitCount(p[19])) &&
                p[18]==minOf(p[9],999-p[8]) &&
                p[3]==(if(p[17]>0)132 else 0) && p[4]==(if(p[18]>0)133 else 0) &&
                p[5]==(if(p[17]>1)134 else 0) && p[6]==(if(p[18]>1)135 else 0)
        }

        private fun boardWork(p:IntArray,verb:Int):Work {
            val put=verb==132 || verb==134
            val count=when(verb){134->p[17];135->p[18];else->1}
            // Loft fills the first available bay, recovers the last occupied bay.
            var mask=p[10]
            var available=p[19]
            repeat(count) {
                if(put) {
                    val bit=Integer.lowestOneBit(available)
                    mask=mask or bit
                    available=available xor bit
                } else mask=mask xor Integer.highestOneBit(mask)
            }
            val n=Integer.bitCount(mask)
            val services=NightStores.Trader.entries.map { it.boards to it.label } + (6 to "Deliveries")
            val changed=services.filter { (it.first<=p[9])!=(it.first<=n) }.joinToString(", ") { it.second }
            val detail=when {
                changed.isEmpty() -> "No service changes."
                put -> "New at home · $changed"
                else -> "No longer available here · $changed"
            }
            val boards=if(count==1)"1 board" else "$count boards"
            return Work(p[1],verb,if(put)"Stow $boards" else "Recover $boards",
                if(put)"Spend $count timber" else "Return $count timber",
                "$n of 6 boards. $detail","Loft · $n of 6 boards",mask)
        }

        fun read(session:Long,pause:Long,c:IntArray?,attic:IntArray?,dig:IntArray?):HomePlan? {
            if(session<=0 || pause<0 || c==null || !receipt(c) ||
                c[9] !in 0..2 || c[10] !in 0..Sandbox.MAX_EDITS || c[20] !in 0..Sandbox.MAX_EDITS ||
                c[13] !in 0..1 || c[14] !in 0..1 || c[17] !in 0..3 || c[21] !in 0..1 || c[27] !in 0..1 ||
                c[22] !in -1..6 || c[23] !in -1..3 || (c[22]<0)!=(c[23]<0) ||
                c[17]==1 && (!here(c) || c[27]!=1))return null
            val loft=attic?.takeIf { validLoft(c,it) }
            val work=mutableListOf<Work>()
            val here=here(c)
            if(c[13]==1 && c[14]==0) {
                if(offered(c,215) && c[27]==0 && c[22] in 0..c[8] && c[23] in 0..c[20] && c[22]+c[23]>0) {
                    val repair=c[17]==3 && here
                    work+=Work(c[1],215,if(repair)"Repair home" else "Build cabin",
                        "${c[22]} timber + ${c[23]} earth","Complete three bays at ${c[15]}, ${c[16]-1}. Leave both sides open.",
                        if(repair)"Home repaired" else "Cabin built · Check Camp to set home")
                }
                if(offered(c,218) && c[27]==1 && !here)work+=Work(c[1],218,"Set home","No materials",
                    "Move your return point to ${c[15]}, ${c[16]-1}."+
                        if(c[17]==0)"" else " Any boards at your previous home stay behind.","Home set")
                if(loft!=null && loft[13]==1)for(i in intArrayOf(3,5,4,6)) {
                    if(loft[i]!=0)work+=boardWork(loft,loft[i])
                }
                val food=if(c[10]>0)220 else 221
                if(offered(c,food) && c[7]<100 && c[8]>0 && c[21]==1 && c[9]>0) {
                    val heal=minOf(100-c[7],if(food==220)40 else 15)
                    work+=Work(c[1],food,if(food==220)"Cook stew" else "Rest by the fire",
                        if(food==220)"1 timber + 1 moss" else "1 timber",
                        "Life ${c[7]} → ${c[7]+heal} of 100.","Restored $heal life")
                }
                if(offered(c,216) && c[8]>0 && c[9]==0)work+=Work(c[1],216,"Fit rear panel","1 timber",
                    "Fasten one back panel behind your feet. It counts toward a cabin.","Rear panel fitted")
                if(offered(c,265) && c[8]>=3)work+=Work(c[1],265,"Build platform","3 timber",
                    "A three-tile platform overhead. Jump up through it or push down to drop.","Platform built")
                if(offered(c,266) && c[8]<=996)work+=Work(c[1],266,"Recover platform","Return 3 timber",
                    "Remove the three-tile walkway overhead.","Platform recovered")
                // A shelf lamp is a solid tile. Never suggest it inside a room
                // or on a ledge that could obstruct the active home.
                if(dig!=null && receipt(dig) && dig[2]==c[2] && dig[7]==c[7] && dig[8]==c[8] &&
                    offered(dig,154) && c[27]==0 && c[22]<0 &&
                    (abs(c[15].toLong()-c[18])>2 || abs(c[16].toLong()-c[19])>2))
                    work+=Work(dig[1],154,"Fit shelf lamp","1 Lumen",
                        "Fills one supported tile beside you. Mine the lamp to recover it.","Shelf lamp fitted")
            }
            return HomePlan(session,pause,c.copyOf(),loft?.copyOf(),work.toList())
        }
    }
}

/** One reviewed order, scoped to the paused menu and its immediately following resume. */
internal class HomeOrders {
    private class Request(val plan:HomePlan,val work:HomePlan.Work)
    private val pending=AtomicReference<Request?>()
    fun cancel()=pending.set(null)
    fun queue(plan:HomePlan,work:HomePlan.Work,session:Long,pause:Long)=
        plan.session==session && plan.pause==pause && plan.accepts(work) &&
            pending.compareAndSet(null,Request(plan,work))
    fun take(session:Long,resume:Long):HomePlan.Work? {
        if(pending.get()==null)return null
        val req=pending.getAndSet(null) ?: return null
        return req.work.takeIf { req.plan.session==session && req.plan.pause+1==resume }
    }
}
