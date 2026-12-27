// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object VellumInkChecks {
    fun verify() {
        val ink=LandmarkInk()
        val sketches=HashSet<Int>()
        for(slot in 0..8)for(v in 0..7) {
            val live=HorizonMark(slot,-384,8,v,true,false,0)
            val mark=live.copy(archived=true)
            val print=ink.impress(mark)
            val w=LandmarkInk.W
            val h=LandmarkInk.H
            check(print.size==w*h && print[0]==0 && print.last()==0)
            check(sketches.add(print.contentHashCode()))
            for(x in intArrayOf(5,w-6))for(y in intArrayOf(5,h-6))
                check(print[y*w+x]==0xffffefae.toInt())
            // The sketch never inherits the two field pennant stripes or a lit finial.
            check(print.none { it==0xffff7151.toInt() || it==0xff81ffe4.toInt() || it==0xff95ffe1.toInt() })
            val stale=mark.copy(x=4096,y=-73,socket=-1,bearing=1,home=true,
                restored=true,guarded=true,linked=true)
            check(print.contentEquals(ink.impress(stale)))
            val clue=ink.impress(live.copy(known=false))
            check(clue.contentEquals(ink.impress(stale.forPage(false))))
            check(clue.contentEquals(ink.impress(stale.copy(known=false))))
            check(!print.contentEquals(clue))
            check(!print.contentEquals(ink.impress(live)))
            check(!print.contentEquals(ink.impress(live.copy(restored=true,socket=1))))
            // Returning to the archived page after other draws cannot change the ink.
            check(print.contentEquals(ink.impress(mark)))
        }
    }
}
