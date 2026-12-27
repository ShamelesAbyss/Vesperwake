// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Wire validation. The native tests supply live animals, payment and replay checks. */
internal object SeedkinChecks {
    fun verify() {
        FieldBestiaryChecks.verify()
        val flight=intArrayOf(0x464c5431,1,20,8,9,-8,12,8,12,8,144,100,60,6).copyOf(28)
        val moth=checkNotNull(FlightReading.read(flight))
        check("Mirror moth" in moth.heading && "Dreadtide" in moth.detail)
        check(!moth.owl && !moth.west && moth.progress==.5f)
        for((i,v) in listOf(0 to 0,1 to 4,2 to 28,3 to 12,4 to 8,4 to 6,5 to 8,
            6 to 4096,7 to Int.MAX_VALUE,8 to -4097,9 to Int.MIN_VALUE,10 to 65536,
            11 to 99,12 to 1800,13 to 13,27 to 1))
            check(FlightReading.read(flight.clone().also { it[i]=v })==null)
        check(FlightReading.read(IntArray(28))==null && FlightReading.read(flight.copyOf(27))==null)
        val owl=checkNotNull(FlightReading.read(flight.clone().apply {
            this[1]=3;this[2]=28;this[3]=12;this[9]=-56;this[11]=1;this[13]=9
        }))
        check(owl.owl && owl.west && owl.progress==.75f && "west to Cloudpine" in owl.detail)
        val nest=intArrayOf(0x42524431,7,4,273,2,2,26,1,5,0,169,7,167,7,174,7).copyOf(28)
        val live=checkNotNull(FieldFamily.read(nest))
        check(live.ready && live.revision==7 && "Banner deer" in live.heading)
        check("Earlier versions" in live.message && live.nest==null)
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
        val home=checkNotNull(family.nest)
        check(home.x==169 && home.y==6 && NightHeading.location(home)?.code=='N')
        val chart=NightChart()
        fun see(sid:Long)=chart.observe(sid,30L,.1,20.1,1,-13,12,27,17,IntArray(27*17),
            null,null,null,null,emptyList(),null,null,
            com.shamelessabyss.vesperwake.core.Biome.LANTERNFEN,24f,16f)
        see(41)
        chart.nestLocation(42,home)
        check(!chart.guideTo(home))
        chart.nestLocation(41,home)
        check(!chart.guideTo(home.copy()) && chart.guideTo(home))
        check(chart.following==null && chart.guidance?.code=='N')
        see(42)
        check(chart.guidance==null && !chart.guideTo(home))
        val b=intArrayOf(0x424e4431,118,5,274,0,2,26,0,164,-15,0,0,0,0,0,0).copyOf(28)
        val start=checkNotNull(QuietVisit.read(b))
        check(start.ready && start.first)
        for((i,value) in listOf(0 to 1,1 to -1,2 to 2,3 to 273,4 to 2,5 to 3,
            6 to 70,7 to 121,8 to Int.MAX_VALUE,10 to 15,15 to 20,27 to 1))
            check(QuietVisit.read(b.clone().also { it[i]=value })==null)
        val cooldown=b.clone().apply {
            this[2]=4;this[3]=0;this[4]=1;this[7]=120;this[15]=10
        }
        check("2 s" in checkNotNull(QuietVisit.read(cooldown)).detail)
        val newborn=cooldown.clone().apply { this[4]=0;this[7]=30;this[15]=0 }
        check(!checkNotNull(QuietVisit.read(newborn)).ready)
        val lead=b.clone().apply {
            this[2]=7;this[3]=0;this[4]=2;this[10]=163;this[11]=-14
            this[12]=111;this[13]=4;this[15]=20
        }
        val sign=checkNotNull(QuietVisit.read(lead))
        check("4 east" in sign.detail && !sign.ready)
        check(QuietVisit.read(lead.clone().also { it[12]=1 })==null)
        val guide=lead.clone().apply {this[2]=9;this[12]=126}
        check(checkNotNull(QuietVisit.read(guide)).run { guidingRoot && !atRoot && !ready && "Follow" in detail })
        guide[14]=1
        check(checkNotNull(QuietVisit.read(guide)).run { atRoot && !ready && "Grove" in detail })
        for((index,value) in listOf(2 to 8,3 to 274,10 to Int.MAX_VALUE,12 to 125,13 to 129,14 to 2))
            check(QuietVisit.read(guide.clone().also{it[index]=value})==null)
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
        wick[1]=3
        check(PlantingWindow.read(wick)==null)
        wick[6]=1800
        check(checkNotNull(PlantingWindow.read(wick)).message.let { "Companion" in it && "30 s" in it && "45 s" in it })
        wick[1]=1
        wick[6]=2025
        check("33.75 s" in checkNotNull(PlantingWindow.read(wick)).message)
        check(WildScene.bodySize(40f,true)==28f && WildScene.bodySize(40f,false)==40f)
        check(PlantingWindow.read(row.clone().also{ it[4]=0 })==null)
        check(PlantingWindow.read(row.clone().also{ it[27]=1 })==null)
    }
}
