package com.shamelessabyss.vesperwake.core

fun main() {
    var count=0
    val geometry=RegionBlueprint(42)
    for(s in LivingWorldDescriptor.Size.entries) {
        val desc=LivingWorldDescriptor(s,42)
        val plain=LivingWorldPlan(desc)
        val merged=LivingWorldPlan(desc,RegionCaves.VERSION,RegionAnomalies.Mode.GLASSBLIGHT)
        val corners=listOf(s.left to s.top,s.right to s.top,s.left to s.bottom,s.right to s.bottom,0 to 0)
        for((x,y) in corners) {
            val chunk=merged.chunk(x,y)
            check(chunk.width==32 && chunk.height==32)
            for(i in 0 until 1024) {
                val lx=i%32; val ly=i/32
                check(merged.tile(x*32+lx,y*32+ly)==chunk[lx,ly])
                val noLayers=plain.tile(x*32+lx,y*32+ly)
                check(noLayers.stratum==geometry.stratum(x*32+lx,y*32+ly) && noLayers.signal==RegionAnomalies.NORMAL)
                count++
            }
            check(runCatching{chunk[-1,0]}.exceptionOrNull() is IllegalArgumentException)
        }
        for((x,y) in listOf(s.left-1 to 0,s.right+1 to 0,0 to s.bottom+1,0 to s.top-1))
            check(runCatching{merged.chunk(x,y)}.exceptionOrNull() is IllegalArgumentException)
        for((x,y) in listOf(s.left*32-1 to 0,(s.right+1)*32 to 0,0 to (s.bottom+1)*32,0 to s.top*32-1))
            check(runCatching{merged.tile(x,y)}.exceptionOrNull() is IllegalArgumentException)
        check(runCatching{LivingWorldPlan(desc,galleryVersion=2)}.exceptionOrNull() is IllegalArgumentException)
        check(runCatching{LivingWorldPlan(desc,anomalyVersion=2)}.exceptionOrNull() is IllegalArgumentException)
        check(runCatching{LivingWorldPlan(desc,version=2)}.exceptionOrNull() is IllegalArgumentException)
    }
    val medium=LivingWorldDescriptor(LivingWorldDescriptor.Size.MEDIUM,42)
    val plain=LivingWorldPlan(medium)
    val gallery=LivingWorldPlan(medium,RegionCaves.VERSION)
    val anomalies=LivingWorldPlan(medium,RegionCaves.VERSION,RegionAnomalies.Mode.HUSHWELL)
    val carve=(-276..-213).first{x->
        val y=RegionCaves(geometry).corridorTop(x)!!+2
        plain.tile(x,y).stratum!=RegionBlueprint.Stratum.AIR && gallery.tile(x,y).stratum==RegionBlueprint.Stratum.AIR
    }
    val y=RegionCaves(geometry).corridorTop(carve)!!+2
    check(anomalies.tile(carve,y).stratum==gallery.tile(carve,y).stratum)
    val px=267; val py=geometry.column(px).surfaceY+29
    check(anomalies.tile(px,py).signal==RegionAnomalies.Signal(0,100))
    check(plain.tile(px,py).signal==RegionAnomalies.NORMAL)
    println("LIVING_PLAN_PASS: bound-only composition, $count exact cell/chunk samples over all six footprints")
}
