package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** The policy is versioned independently from the unchanged V1 gallery geometry. */
object GalleryEntranceSurvey {
    const val VERSION=1
    const val MAX_TARGETS=8
    enum class Status { NO_MOUTH, NO_FOOTING, NO_EXPOSED_ORE, NO_RETURN_AMONG_ASSESSED, GEOMETRIC_RETURN }
    data class Report(val status:Status,val start:TrailAccessWitness.Cell?=null,
                      val box:TrailAccessWitness.Box?=null,val exposed:Int=0,val assessed:Int=0,
                      val ore:TrailAccessWitness.Cell?=null,val witness:TrailAccessWitness.Evidence?=null)
    sealed interface Preview {
        data object Disabled:Preview
        data object OutsideFootprint:Preview
        data class Surveyed(val report:Report):Preview
    }
    private val neighbors=listOf(1 to 0,-1 to 0,0 to 1,0 to -1)

    internal fun orientedBox(foot:TrailAccessWitness.Cell,direction:Int):TrailAccessWitness.Box {
        require(direction==1 || direction==-1)
        require(foot.x in RegionBlueprint.MIN_X..RegionBlueprint.MAX_X && foot.y in RegionBlueprint.MIN_Y..RegionBlueprint.MAX_Y)
        return TrailAccessWitness.Box(
            (foot.x-if(direction==1)2 else 38).coerceIn(RegionBlueprint.MIN_X,RegionBlueprint.MAX_X-40),
            (foot.y-4).coerceIn(RegionBlueprint.MIN_Y,RegionBlueprint.MAX_Y-32),41,33)
    }

    fun inspect(gallery:RegionCaves,requestedX:Int):Report {
        require(requestedX in RegionBlueprint.MIN_X..RegionBlueprint.MAX_X)
        val mouth=gallery.mouthAt(requestedX)?:return Report(Status.NO_MOUTH)
        val foot=candidates(gallery,mouth).firstOrNull{ supported(it,gallery::stratum) }
            ?:return Report(Status.NO_FOOTING)
        return scan(foot,orientedBox(foot,mouth.direction),gallery::stratum)
    }

    internal fun inspectPreview(gallery:RegionCaves?,size:LivingWorldDescriptor.Size,requestedX:Int,
                                stratum:(Int,Int)->RegionBlueprint.Stratum):Preview {
        if(!size.containsCell(requestedX,0)) return Preview.OutsideFootprint
        if(gallery==null) return Preview.Disabled
        val mouth=gallery.mouthAt(requestedX) ?:return Preview.Surveyed(Report(Status.NO_MOUTH))
        if(!size.containsCell(mouth.x,0)) return Preview.OutsideFootprint
        val ranked=candidates(gallery,mouth)
        val planned=ranked.map{it to orientedBox(it,mouth.direction)}
        // No terrain or crop reads until all possible anchor windows have passed the footprint gate.
        if(planned.any{(foot,box)->
            !size.containsCell(foot.x,foot.y-1) || !size.containsCell(foot.x,foot.y+1) ||
                !size.containsCell(box.left,box.top) ||
                !size.containsCell(box.left+box.width-1,box.top+box.height-1)
        }) return Preview.OutsideFootprint
        val chosen=planned.firstOrNull{ supported(it.first,stratum) }
            ?:return Preview.Surveyed(Report(Status.NO_FOOTING))
        return Preview.Surveyed(scan(chosen.first,chosen.second,stratum))
    }

    private fun candidates(gallery:RegionCaves,mouth:RegionCaves.Mouth)=
        (1..3).mapNotNull { k->
            val x=mouth.x-k*mouth.direction
            if(x !in RegionBlueprint.MIN_X..RegionBlueprint.MAX_X) null
            else TrailAccessWitness.Cell(x,gallery.originalSurfaceY(x)-1)
        }

    private fun supported(foot:TrailAccessWitness.Cell,stratum:(Int,Int)->RegionBlueprint.Stratum):Boolean {
        val (x,y)=foot
        val air=RegionBlueprint.Stratum.AIR
        return stratum(x,y)==air && stratum(x,y-1)==air && stratum(x,y+1)==RegionBlueprint.Stratum.SILT
    }

    private fun scan(foot:TrailAccessWitness.Cell,box:TrailAccessWitness.Box,
                     stratum:(Int,Int)->RegionBlueprint.Stratum):Report {
        val air=RegionBlueprint.Stratum.AIR
        val cells=Array(box.width*box.height){stratum(box.left+it%box.width,box.top+it/box.width)}
        fun inside(x:Int,y:Int)=x in box.left until box.left+box.width && y in box.top until box.top+box.height
        fun tile(x:Int,y:Int):RegionBlueprint.Stratum {
            check(inside(x,y)); return cells[(y-box.top)*box.width+x-box.left]
        }
        val exposed=cells.indices.asSequence().filter{cells[it]==RegionBlueprint.Stratum.LUMEN_POCKET}
            .map{TrailAccessWitness.Cell(box.left+it%box.width,box.top+it/box.width)}
            .filter{(x,y)->neighbors.any{(dx,dy)->inside(x+dx,y+dy)&&tile(x+dx,y+dy)==air}}
            .sortedWith(compareBy<TrailAccessWitness.Cell>{abs(it.x-foot.x)+abs(it.y-foot.y)}.thenBy{it.y}.thenBy{it.x}).toList()
        if(exposed.isEmpty()) return Report(Status.NO_EXPOSED_ORE,foot,box)
        var tested=0
        for(ore in exposed.take(MAX_TARGETS)) {
            tested++
            val result=TrailAccessWitness.assess(box,foot,ore,TrailAccessWitness.Profile.SHORT_STEP,::tile)
            if(result.verdict==TrailAccessWitness.Verdict.GEOMETRIC_ROUND_TRIP)
                return Report(Status.GEOMETRIC_RETURN,foot,box,exposed.size,tested,ore,result)
        }
        return Report(Status.NO_RETURN_AMONG_ASSESSED,foot,box,exposed.size,tested)
    }
}
