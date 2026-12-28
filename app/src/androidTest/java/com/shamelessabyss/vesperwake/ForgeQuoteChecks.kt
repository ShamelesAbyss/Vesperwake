// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A shortage can also report 12. Only a live, ready quote is a bonus. */
internal object ForgeQuoteChecks {
    fun verify() {
        val ready=IntArray(28).apply {
            this[0]=RootsPanel.QUERY
            this[5]=212
            this[13]=12
            this[15]=5
            this[20]=48
        }
        fun quote(vararg changes:Pair<Int,Int>,page:Int=5):RootsPanel {
            val p=ready.copyOf()
            for((i,v) in changes)p[i]=v
            return RootsPanel(page,p,IntArray(28),IntArray(28))
        }
        val live=quote()
        check(live.kitLabel(212)=="Make 12" && "12 shots" in live.kitDetail())
        check("Double" in live.kitStatus() && live.kitLabel(213)=="Load")
        for(cold in listOf(quote(13 to 0),quote(5 to 0),quote(25 to 1),quote(25 to 8),
            quote(15 to 3),quote(15 to 4),quote(20 to 49),quote(20 to -1),
            quote(0 to 0),quote(page=7))) {
            check(cold.kitLabel(212)=="Make 6")
            check("Cindercomb" !in cold.kitDetail() && "Double" !in cold.kitStatus())
        }
        check("12/" in quote(25 to 1,14 to 15).kitStatus())
        check(quote(5 to 226,15 to 2,22 to 5).kitLabel(226)=="Make 12")
        check("2 iron" in quote(5 to 226,15 to 2,22 to 5).kitDetail())
    }
}
