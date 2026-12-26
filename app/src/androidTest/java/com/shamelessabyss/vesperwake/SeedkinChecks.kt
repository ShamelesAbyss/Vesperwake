// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Wire validation. The native tests supply live animals, payment and replay checks. */
internal object SeedkinChecks {
    fun verify() {
        val nest=intArrayOf(0x42524431,7,4,273,2,2,26,1,5,0,169,7,167,7,174,7).copyOf(28)
        val live=checkNotNull(FieldFamily.read(nest))
        check(live.ready && live.revision==7 && "Banner deer" in live.heading)
        check("Earlier versions" in live.message)
        for((i,value) in listOf(0 to 0,1 to -1,2 to 2,3 to 274,4 to 1,5 to 3,
            6 to 5400,7 to 0,8 to 6,14 to 167,27 to 1)){
            check(FieldFamily.read(nest.clone().also{it[i]=value})==null)
        }
        check(FieldFamily.read(nest.copyOf(27))==null)
        val settled=nest.clone().apply {
            this[2]=5;this[3]=0;this[4]=0;this[9]=3;this[16]=2704;this[17]=104
        }
        val family=checkNotNull(FieldFamily.read(settled))
        check(!family.ready && "measured" in family.message && "Nearby at 169" in family.message)
        val older=settled.clone().apply { this[16]=-1;this[18]=7200 }
        check("Nearby at -1" in checkNotNull(FieldFamily.read(older)).message)
        check("2 min" in checkNotNull(FieldFamily.read(older)).message)
        check(FieldFamily.read(settled.clone().apply { this[3]=273 })==null)
        val row=intArrayOf(0x49524731,0,329,4,13,2400,2400).copyOf(28)
        for((state,due) in listOf(0 to 2400,1 to 1800,2 to 1200)){
            row[1]=state
            row[6]=due
            val plan=checkNotNull(PlantingWindow.read(row))
            check("Moon fir" in plan.heading && "${due/60} s" in plan.message)
            check(PlantingWindow.read(row.clone().also{ it[6]++ })==null)
        }
        check(PlantingWindow.read(row.copyOf(26))==null)
        val wick=intArrayOf(0x49524731,2,205,6,8,2700,1350).copyOf(28)
        check("22.5 s" in checkNotNull(PlantingWindow.read(wick)).message)
        wick[1]=1
        wick[6]=2025
        check("33.75 s" in checkNotNull(PlantingWindow.read(wick)).message)
        check(WildScene.bodySize(40f,true)==28f && WildScene.bodySize(40f,false)==40f)
        check(PlantingWindow.read(row.clone().also{ it[4]=0 })==null)
        check(PlantingWindow.read(row.clone().also{ it[27]=1 })==null)
    }
}
