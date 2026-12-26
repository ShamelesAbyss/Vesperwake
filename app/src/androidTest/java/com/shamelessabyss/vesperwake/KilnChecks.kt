// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object KilnChecks {
    // Native Small Unified 106 at the western cliff after mining both shoulders.
    fun frame()=intArrayOf(0x4b494c31,825590237,2,268,0,270,0,1,33,-31,45,0,4,5,3,0,98,0,
        16912650,17049094,17183240,33633308,0,4,0,2,3,0)
    fun verify() {
        val p=frame()
        val q=checkNotNull(WayfireKiln.read(p))
        check(q.offers[0].result=="Restored 2 HP")
        check(q.offers[1].reason=="Gather more earth")
        check(q.offers[2].price=="2 stone  +  8 copper")
        check(q.offers[3].reason=="Light 2 wayfires to unlock")
        check(q.offers.filter{it.verb!=0}.map{it.verb}==listOf(268,270))
        p[10]=-1;p[11]=1
        check(WayfireKiln.read(p)?.coins==8589934591L && q.coins==45L)
        check(WayfireKiln.read(p.copyOf(27))==null)
        for((i,v) in listOf(0 to 0,1 to -1,2 to -1,3 to 269,4 to 269,5 to 0,7 to 0,11 to -1,
                12 to -1,16 to 0,17 to 61,19 to 0,23 to 0,26 to 4)) {
            check(WayfireKiln.read(p.copyOf().apply {this[i]=v})==null)
        }
    }
}