// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/**
 * The reader's illustrated notes. A union of facts already shown by the
 * paused report. No individual, Hero, slot, timestamp, seed or world state
 * goes into the album. A prior sighting cannot become a live interaction.
 *
 * Each WLD1 species uses one v1 word. Bits 0..22 record the regions of
 * Trail observations, 23 a guided planting site, 26..35 poses and 36..43 special encounters.
 */
internal object StudyAlbum {
    const val STUMP=1L shl 23
    const val REEDS=1L shl 36
    const val FORAGE=1L shl 37
    const val PAIR=1L shl 38
    const val NEST=1L shl 39
    const val COMPANION=1L shl 40
    const val FLIGHT=1L shl 41
    const val SHELTERED=1L shl 42
    const val SEEN=1L shl 43
    private const val VALID=(SEEN shl 1)-1L

    fun place(region:Int)=if(region in 1..23)1L shl (region-1) else 0L
    fun pose(action:Int,detail:Int=0):Long=when {
        action==7 && detail==1 -> SHELTERED
        action in 3..12 -> 1L shl (23+action)
        else -> 0L
    }
    private fun safe(value:Any?)=if(value is Long && value and SEEN!=0L && value and VALID==value)value else 0L

    class Book(val pages:List<FieldStudy>,val added:Map<String,Long>)

    fun open(previous:Map<String,*>,current:List<FieldStudy>):Book {
        val words=LongArray(40) { safe(previous[(it+4).toString()]) }
        val added=mutableMapOf<String,Long>()
        for(study in current) {
            val i=study.kind-4
            if(i !in words.indices)continue
            val merged=words[i] or safe(study.marks)
            if(merged==words[i])continue
            words[i]=merged
            added[study.kind.toString()]=merged
        }
        val pages=words.asList().mapIndexedNotNull { index,bits ->
            if(bits==0L)return@mapIndexedNotNull null
            val kind=index+4
            val name=localSpecies(kind) ?: return@mapIndexedNotNull null
            FieldStudy(kind,name,describe(kind,bits),bits)
        }.sortedBy { it.name }
        return Book(pages,added)
    }

    private fun describe(kind:Int,bits:Long)=buildList {
        fun has(flag:Long)=bits and flag!=0L
        val places=(1..23).filter {has(place(it))}.map {trailRegionName(it)}
        if(places.isNotEmpty())add("Seen from   ·   "+places.joinToString("   /   "))
        if(has(REEDS))when(kind) {
            18 -> add("At the bank, a heron watched the frog. Check the reeds before moving closer.")
            19 -> add("Watched a candle frog at the reed bank.")
        }
        if(has(pose(11)))add("Food   ·   Ate a sprig.")
        else if(has(FORAGE))add("Foraging   ·   Weighed nearby sprigs.")
        if(has(SHELTERED))add("Found shelter under cover.")
        else if(has(pose(7)))add("Went looking for shelter.")
        // WLD1 records the retreat, not which ward was present.
        if(has(pose(12)))add("It kept its distance. A lamp nearby can turn a hunter away.")
        if(has(pose(8)) || has(pose(9))) {
            val attack=when {
                has(pose(8)) && has(pose(9)) -> "Seen warning and lunging."
                has(pose(8)) -> "Seen in a warning stance."
                else -> "Seen lunging."
            }
            add("$attack Step off its line.")
        }
        val actions=listOf(3 to "moving away",4 to "resting",5 to "stalking",6 to "following",10 to "withdrawing")
            .filter {has(pose(it.first))}.map {it.second}
        if(actions.isNotEmpty())add("Observed   ·   "+actions.joinToString(", "))
        if(has(STUMP) && has(COMPANION))add("Led the way to a stump. Bring a seed and plant when your companion arrives.")
        if(has(FLIGHT))add("Recorded in a flight survey.")
        when {
            has(COMPANION) -> add("Trail companion   ·   Two quiet visits to a nest.")
            has(NEST) -> add("A family settled at a nest.")
            has(PAIR) -> add("Found a pair. Check the current report for a nest offer.")
        }
        if(isEmpty())add("First sighting   ·   Look for feeding, shelter or a warning stance.")
    }
}
