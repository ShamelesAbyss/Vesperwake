package com.shamelessabyss.vesperwake.core

fun checkMothHabitatPriority() {
    val lamps=setOf(0 to 0,2 to 0,-2 to 0,6 to 0)
    val fixture:(Int,Int)->Tile={x,y ->
        when { (x to y) in lamps -> Tile.LUMEN; x in 5..7 && y==-1 -> Tile.AIR; else -> Tile.STONE }
    }
    for(weather in Weather.entries) {
        var scanned=0
        var terrainRead=0
        val found=MirrorMoths.sample(17L,12L,.5,0,0,{weather},
            {x,y -> scanned++; (x to y) in lamps},
            {x,y -> terrainRead++; fixture(x,y)})
        check(found.singleOrNull()?.let { it.lanternX==6 && it.lanternY==0 &&
            it.behavior==(if(weather==Weather.RAIN) MothBehavior.SHELTER else MothBehavior.ORBIT) }==true)
        check(scanned==17*13 && terrainRead<=lamps.size*(1+8+24))
        check(MirrorMoths.sample(17L,12L,.5,0,0,{weather},
            {x,y -> (x to y) in lamps && x!=6},fixture).isEmpty()) // the exposed natural crystal is not a lamp
    }
    val tied=setOf(0 to -3,-3 to 0,3 to 0,0 to 3)
    val order=MirrorMoths.sample(17L,12L,.5,0,0,{Weather.CLEAR},
        {x,y->(x to y) in tied},{x,y->if((x to y) in tied) Tile.LUMEN else Tile.AIR})
    check(order.map { it.lanternX to it.lanternY }==listOf(0 to -3,-3 to 0,3 to 0))
    println("Mirror Moth habitat priority: sealed lamps excluded, installed-only, stable ties and bounded reads")
}
