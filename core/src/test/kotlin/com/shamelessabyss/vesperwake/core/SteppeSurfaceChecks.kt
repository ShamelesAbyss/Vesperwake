package com.shamelessabyss.vesperwake.core
fun main() {
    val world=Sandbox.begin(0)
    val variants=HashSet<Int>()
    var count=0
    for(x in -384..383 step 4) {
        var marks=0
        for(c in x..x+3) {
            val row=world.groundDatum(c)
            val moss=world.tile(c,row)==Tile.MOSS
            val open=world.tile(c,row-1)==Tile.AIR
            val result=SteppeSurface.variant(c,row,row,moss,open)
            check(SteppeSurface.variant(c,row+1,row,moss,open)==-1)
            check(SteppeSurface.variant(c,row,row,moss,false)==-1)
            check(SteppeSurface.variant(c,row,row,false,open)==-1)
            if(RegionClimate.at(c)==Biome.LANTERNFEN) check(result==-1)
            if(result>=0) { marks++; count++; variants+=result }
        }
        check(marks==(if(RegionClimate.at(x)==Biome.VITRIAL_STEPPE) 1 else 0))
    }
    check(variants.size==4 && count==96)
    println("Steppe Surface PASS: ${count} ground-bound marks across 768 actual seed-0 columns, all four variants, no Fen or subsurface marks")
}
