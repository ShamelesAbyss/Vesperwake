package com.shamelessabyss.vesperwake.core
fun checkWickReeds() {
    val world=Sandbox.begin(0)
    val before=world.encode()
    val samples=mutableListOf<Triple<Int,Int,Int>>()
    for(x in -384..383) {
        val y=world.groundDatum(x)
        val moss=world.tile(x,y)==Tile.MOSS
        val above=world.tile(x,y-1)==Tile.AIR
        val variant=FenSurface.reed(x,y,y,moss,above)
        check(FenSurface.reed(x,y+1,y,moss,above)==-1)
        check(FenSurface.reed(x,y,y,moss,false)==-1)
        check(FenSurface.reed(x,y,y,false,above)==-1)
        if(RegionClimate.at(x)==Biome.VITRIAL_STEPPE) check(variant==-1)
        if(variant>=0) samples+=Triple(x,y,variant)
    }
    check(samples.size==64 && samples.map{it.third}.distinct().size==2)
    check(samples.groupBy { Math.floorDiv(it.first,6) }.values.all { it.size==1 })
    check(before.contentEquals(world.encode()))
    println("Wick reeds PASS: 768 natural columns, 64 visible Fen candidates, both reflected forms; no Steppe/control/underground and no save mutation")
}
