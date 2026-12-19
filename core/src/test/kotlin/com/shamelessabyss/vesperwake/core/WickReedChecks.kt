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
    for(reed in samples.take(16)) {
        val (x,y,variant)=reed
        val sway=WickReedSway.angleDegrees(19L,.4,x,y,variant,enabled=true)
        check(sway==WickReedSway.angleDegrees(19L,.4,x,y,variant,enabled=true))
        check(sway==WickReedSway.angleDegrees(19L+WickReedSway.PERIOD_TICKS,.4,x,y,variant,enabled=true))
        check(kotlin.math.abs(sway)<=WickReedSway.MAX_ANGLE_DEGREES.toFloat())
        check(WickReedSway.angleDegrees(19L,.4,x,y,variant,enabled=false)==0f)
        check(WickReedSway.angleDegrees(19L,Double.NaN,x,y,variant,enabled=true)==
            WickReedSway.angleDegrees(19L,0.0,x,y,variant,enabled=true))
        check(WickReedSway.angleDegrees(-1L,.4,x,y,variant,enabled=true)==0f)
    }
    check(before.contentEquals(world.encode()))
    println("Wick reeds PASS: 768 natural columns, 64 visible Fen candidates, deterministic bounded sway; no Steppe/control/underground and no save mutation")
}
