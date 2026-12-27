// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal class ForgeColumn(val surface:Int,val water:Int,val habitat:Int,val canopy:Int,
                           val sky:Int,val caves:Int,val moisture:Int,val heat:Int)
internal class ForgePreview(val seed:Long,val width:Int,val height:Int,val sea:Int,val columns:List<ForgeColumn>)
internal class ForgeCode(val seed:Long,val size:Int,val difficulty:Int,val settings:IntArray,val affliction:Int=0)
internal class ForgePreset(val name:String,val detail:String,initial:IntArray) {
    private val stored=initial.copyOf()
    val values get()=stored.copyOf()
}

/** The share code includes terrain, difficulty and affliction, never the slot, Hero or oath.
 * Values are signed deviations. Only the Rust builder interprets their effects. */
internal object ForgeSpec {
    const val COUNT=24
    val sizes=listOf("1,024 × 512","2,048 × 768","4,096 × 1,024","8,192 × 1,536",
        "16,384 × 2,048","32,768 × 3,072","131,072 × 4,096")
    val names=listOf("Terrain elevation","Mountain intensity","Surface ruggedness","Ocean coverage",
        "Islands and shoals","Valley carving","Reservoir abundance","Forest coverage","Desert coverage",
        "Wetlands","Snow and highlands","Cave density","Cavern size","Underground links",
        "Floating islands","Ore frequency","Crystal abundance","Geological faults","Climate variation",
        "River channels","Coastal complexity","Rock layers","Ore depth","Wayfire frequency")
    val sections=List(COUNT){ when(it) {
        in 7..10,18 -> "Biomes"
        in 11..13,15,16,17,21,22 -> "Geology"
        23 -> "Discoveries"
        else -> "Geography"
    }}
    private fun style(name:String,detail:String,vararg edits:Pair<Int,Int>)=
        ForgePreset(name,detail,IntArray(COUNT).apply { for((i,v) in edits)this[i]=v })
    val presets=listOf(
        style("Continental","A balanced Nightfall journey from shore to summit."),
        style("Watershed","Follow green banks past reservoirs and wet lowlands.",0 to -1,6 to 3,9 to 2,19 to 3,7 to 1),
        style("Overdrive","Broken ridges, hard faults and deep fissures.",1 to 2,2 to 3,5 to 2,11 to 1,17 to 3,21 to 2),
        style("Archipelago","Longer sea crossings and scattered island landings.",3 to 3,4 to 3,20 to 2,9 to 1),
        style("Highlands","Snow peaks and steep, forested approaches.",0 to 2,1 to 3,2 to 1,7 to 2,10 to 3),
        style("Deep Country","Linked caverns and richer seams far below the trail.",11 to 3,12 to 2,13 to 3,16 to 2,22 to 1),
        style("Celestial Frontier","Higher routes beneath a chain of floating islands.",0 to 1,1 to 1,14 to 3,18 to 1),
        style("Masons' Road","Frequent kilns, accessible deposits and wooded slopes.",7 to 2,15 to 1,22 to -2,23 to 3),
        style("Cold Expanse","Sparse watchfires, deep ore and cold desert winds.",8 to 2,10 to 1,15 to -2,18 to 3,22 to 2,23 to -2))
    fun valid(settings:IntArray)=settings.size==COUNT && settings.all { it in -3..3 }
    // An unmodified VWF1 is a seed-led world. Keep those codes, cached
    // surveys, favorites and pins byte-identical. Older builds must reject
    // an explicit choice rather than silently create a different world.
    fun share(seed:Long,size:Int,difficulty:Int,settings:IntArray,affliction:Int=0):String {
        require(size in 0..6 && difficulty in 0..2 && valid(settings) && affliction in 0..3)
        val payload="$seed/$size/$difficulty/"+settings.joinToString(""){(it+3).toString()}
        return if(affliction==0)"VWF1/$payload" else "VWF2/$payload/$affliction"
    }
    fun parse(text:String):ForgeCode? {
        if(text.length !in 1..80)return null
        val parts=text.trim().split('/')
        val affliction=when {
            parts.size==5 && parts[0]=="VWF1" -> 0
            parts.size==6 && parts[0]=="VWF2" && parts[5].length==1 && parts[5][0] in '1'..'3' -> parts[5][0]-'0'
            else -> return null
        }
        val seed=parts[1].toLongOrNull() ?: return null
        val size=parts[2].toIntOrNull() ?: return null
        val difficulty=parts[3].toIntOrNull() ?: return null
        if(size !in 0..6 || difficulty !in 0..2 || parts[4].length!=COUNT || parts[4].any { it !in '0'..'6' })return null
        return ForgeCode(seed,size,difficulty,IntArray(COUNT){parts[4][it]-'3'},affliction)
    }
}
