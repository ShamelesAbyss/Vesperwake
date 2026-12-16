package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Bounded developer transect survey. Results are not a probability or controller proof. */
fun main() {
    val seeds=listOf(0L,42L,-7L,Long.MIN_VALUE)
    val probes=listOf(-264,0,83,247)
    val air=RegionBlueprint.Stratum.AIR
    val lumen=RegionBlueprint.Stratum.LUMEN_POCKET
    val probeBudget=8
    var unsupported=0; var empty=0; var samples=0
    var noOut=0; var oneWay=0; var roundTrip=0; var unassessed=0; var exposures=0
    for(seed in seeds) for(gallery in listOf(false,true)) {
        val base=RegionBlueprint(seed)
        val mode=LivingWorldPlan(LivingWorldDescriptor(LivingWorldDescriptor.Size.MEDIUM,seed),
            galleryVersion=if(gallery)RegionCaves.VERSION else null)
        fun at(x:Int,y:Int)=mode.tile(x,y).stratum
        for(probe in probes) {
            val start=(probe-12..probe+12).sortedWith(compareBy({abs(it-probe)},{it})).firstNotNullOfOrNull{x->
                val y=base.column(x).surfaceY-1
                if(at(x,y)==air && at(x,y-1)==air && at(x,y+1)==RegionBlueprint.Stratum.SILT)
                    TrailAccessWitness.Cell(x,y) else null
            }
            if(start==null) {
                unsupported++
                println("seed=$seed probe=$probe gallery=$gallery NO_SUPPORTED_ANCHOR")
                continue
            }
            val box=TrailAccessWitness.Box(start.x-12,start.y-4,41,33)
            val grid=Array(box.width*box.height){i->at(box.left+i%box.width,box.top+i/box.width)}
            samples+=grid.size
            fun inside(x:Int,y:Int)=x in box.left until box.left+box.width && y in box.top until box.top+box.height
            fun sampled(x:Int,y:Int)=grid[(y-box.top)*box.width+x-box.left]
            val found=grid.indices.asSequence().filter{grid[it]==lumen}.map{i->
                TrailAccessWitness.Cell(box.left+i%box.width,box.top+i/box.width)
            }.filter{p->
                listOf(p.x+1 to p.y,p.x-1 to p.y,p.x to p.y+1,p.x to p.y-1).any{(x,y)->inside(x,y)&&sampled(x,y)==air}
            }.sortedWith(compareBy({abs(it.x-start.x)+abs(it.y-start.y)},{it.y},{it.x})).toList()
            if(found.isEmpty()) { empty++; continue }
            val local=mutableMapOf<TrailAccessWitness.Verdict,Int>()
            for(target in found.take(probeBudget)) {
                val result=TrailAccessWitness.assess(box,start,target,TrailAccessWitness.Profile.SHORT_STEP,::sampled)
                local[result.verdict]=(local[result.verdict]?:0)+1
                when(result.verdict) {
                    TrailAccessWitness.Verdict.NO_OUTBOUND -> noOut++
                    TrailAccessWitness.Verdict.OUTBOUND_ONLY -> oneWay++
                    TrailAccessWitness.Verdict.GEOMETRIC_ROUND_TRIP -> roundTrip++
                    else -> error("Unexpected preview target or anchored footing: $result")
                }
            }
            exposures+=found.size
            unassessed+=maxOf(found.size-probeBudget,0)
            println("seed=$seed probe=$probe gallery=$gallery exposed=${found.size} budgeted=${minOf(found.size,probeBudget)} outcomes=$local")
        }
    }
    println("BOUNDED_SURVEY: windows=32 cells=$samples missing-anchor=$unsupported no-exposed=$empty exposed=$exposures no-outbound=$noOut outbound-only=$oneWay round-trip=$roundTrip unassessed=$unassessed")
    check(samples==43_296 && unsupported==0 && empty==28 && exposures==31 &&
        noOut==17 && oneWay==5 && roundTrip==0 && unassessed==9) { "Pinned preview outcomes moved" }
}
