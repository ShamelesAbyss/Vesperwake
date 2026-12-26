// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Tile

/** Sample the same unfiltered stamps at compact and expanded sizes. */
internal object NightActionChecks {
    private fun sample(src:IntArray,n:Int)=IntArray(n*n) { i ->
        fun at(x:Int)=(2*x+1)*AureliaActionArt.SIZE/(2*n)
        src[at(i/n)*AureliaActionArt.SIZE+at(i%n)]
    }

    fun verify() {
        val labels=listOf("Hook","Guard","Ward","Interact","Jump","Mount","Use","Attack","Sword",
            "Smart Cursor","Aim mode","Target lock","Auto select","Cycle profile",
            "Pause","Survey","Pack","Craft","Journal")
        val icons=labels.map { checkNotNull(AureliaActionArt.pixels(it)) }
        for((i,pixels) in icons.withIndex()) {
            check(pixels.size==36*36 && pixels.count { it!=0 } in 240..960) { labels[i] }
            check(pixels.all { it==0 || it ushr 24==255 } && pixels.distinct().size>=8) { labels[i] }
            check(pixels.indices.all { pixels[it]==0 || (it%36 in 1..34 && it/36 in 1..34) }) { labels[i] }
        }
        for(n in listOf(16,22,30,36,54)) {
            val seen=mutableSetOf<Int>()
            for((i,pixels) in icons.withIndex()) {
                val icon=sample(pixels,n)
                val light=icon.count { maxOf(it ushr 16 and 255,it ushr 8 and 255,it and 255)>175 }
                check(light>=n*n/20 && seen.add(icon.contentHashCode())) { labels[i]+" at "+n }
            }
        }
        val sweep=checkNotNull(AureliaActionArt.pixels("Attack"))
        for(y in 12..23) for(x in 12..23) check(sweep[y*36+x]==0)
        for(id in listOf(1,13,15,28)) {
            val badge=checkNotNull(ArsenalFrames.forItem(id)).badge()
            val lit=AureliaActionArt.backlit(badge)
            check(lit.indices.all { badge[it]==0 || badge[it]==lit[it] })
            check(lit.count { it!=0 }>badge.count { it!=0 }+32)
            val under=sample(sweep,32)
            check(under.indices.count { under[it]!=0 && lit[it]==0 }>=75)
        }
        val edge=IntArray(1024).apply { this[31]=-1;this[96]=-1;this[1023]=-1 }
        val lit=AureliaActionArt.backlit(edge)
        check(lit[30]!=0 && lit[63]!=0 && lit[64]!=0 && lit[97]!=0)
        check(lit[32]==0 && lit[95]==0 && lit[1022]!=0 && lit[991]!=0)
        check((101..104).map { nightToolArt(Tile.entries[it-100]) }==listOf(-2,-1,-3,-4))
        for(skill in listOf("Hunt axe","Hunt blade","Ember","Frost","Storm","Bell pulse",
            "Briar bloom","Stillwater","Fault line","Riptide","Nova")) {
            check(AureliaActionArt.pixels(skill)==null && nightButtonPixels(skill)?.size==256)
        }
        check(AureliaActionArt.pixels("unknown")==null)
        println("NIGHT_ACTIONS_PASS 19 stamps, 5 sizes, clean borders, weapon sweep, build badges and Hunt")
    }
}
