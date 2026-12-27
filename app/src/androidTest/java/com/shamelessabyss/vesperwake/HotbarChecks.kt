// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object HotbarChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        println("HOTBAR_OK window, empty selection, weapon eligibility and cooldown")
    }
    fun verify() {
        val full=HotbarSettings.of()
        check(full==HotbarSettings.of(10,200,101))
        check(full.side(64,48)==64 && full.span(470,64,8)==470)
        check(full.folded(IntArray(5),4)==0)
        val small=HotbarSettings.of(-1,-1,-1,true,true)
        check(small.slots==1 && small.scale==70 && small.opacity==35)
        check(small.autoHide && small.side(56,48)==48 && small.span(340,48,8)==48)
        for(stock in 0..15)for(selection in 0..4) {
            val counts=IntArray(5) { (stock shr it) and 1 }
            val hidden=small.folded(counts,selection)
            check(hidden and (1 shl selection)==0 && hidden and 16==0)
            check(hidden and stock==0)
            val empty=counts.indices.count { it<4 && it!=selection && counts[it]==0 }
            check(Integer.bitCount(hidden)==if(empty>1)empty else 0)
        }
        for(slot in 1..8)for(scale in 70..100) {
            val prefs=HotbarSettings.of(slot,scale)
            val side=prefs.side(60,48)
            check(side in 48..60)
            check(prefs.span(1024,side,8)==side*slot)
            check(prefs.span(262,side,5)==minOf(262,side*minOf(5,slot)))
        }
        for(weapon in listOf(1,2,13,14,15,16,23,26,27,28,100)) {
            check(HotbarSettings.weapon(weapon)==weapon)
            check(HotbarSettings.recovery(weapon,24,24)==12)
            check(HotbarSettings.recovery(weapon,12,24)==6)
            check(HotbarSettings.recovery(weapon,1,24)==1)
            check(HotbarSettings.recovery(weapon,0,24)==0)
            check(HotbarSettings.recovery(weapon,10,0)==0)
        }
        for(other in listOf(-1,0,6,11,17,101,102,103,104,999))
            check(HotbarSettings.recovery(other,12,24)==0)
    }
}
