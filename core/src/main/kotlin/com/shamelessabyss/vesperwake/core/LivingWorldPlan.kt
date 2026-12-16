package com.shamelessabyss.vesperwake.core

/** Composition of preview layers; samples only on demand inside an explicit footprint. */
class LivingWorldPlan(
    val descriptor:LivingWorldDescriptor,
    val galleryVersion:Int?=null,
    val anomalyMode:RegionAnomalies.Mode=RegionAnomalies.Mode.NONE,
    val anomalyVersion:Int=RegionAnomalies.VERSION,
    val version:Int=VERSION
) {
    companion object { const val VERSION=1 }

    init { require(version==VERSION){ "Unsupported Living World plan: $version" } }

    private val base=RegionBlueprint(descriptor.seed,descriptor.blueprintVersion)
    private val galleries=galleryVersion?.let{RegionCaves(base,it)}
    private val anomalies=RegionAnomalies(base,anomalyMode,anomalyVersion)

    data class Cell(val stratum:RegionBlueprint.Stratum,val signal:RegionAnomalies.Signal)

    class Chunk internal constructor(val idX:Int,val idY:Int,
                                     private val strata:List<RegionBlueprint.Stratum>,
                                     private val signals:List<RegionAnomalies.Signal>) {
        val width:Int get()=RegionBlueprint.CHUNK_COLUMNS
        val height:Int get()=width
        operator fun get(localX:Int,localY:Int):Cell {
            require(localX in 0 until width && localY in 0 until height)
            val index=localY*width+localX
            return Cell(strata[index],signals[index])
        }
    }

    /** Surface metadata on the horizontal projection of the selected footprint. */
    fun surveyColumn(x:Int):RegionBlueprint.Column {
        require(descriptor.size.containsCell(x,0))
        return base.column(x)
    }

    /** Developer-only, bounded geometric evidence: never a player route or traversability guarantee. */
    fun surveyGallery(requestedX:Int):GalleryEntranceSurvey.Preview =
        GalleryEntranceSurvey.inspectPreview(galleries,descriptor.size,requestedX){x,y->tile(x,y).stratum}

    fun tile(x:Int,y:Int):Cell {
        require(descriptor.size.containsCell(x,y)){ "Tile is outside the selected footprint" }
        return Cell(galleries?.stratum(x,y)?:base.stratum(x,y),anomalies.signal(x,y))
    }

    fun chunk(idX:Int,idY:Int):Chunk {
        require(descriptor.size.containsChunk(idX,idY)){ "Chunk is outside the selected footprint" }
        val strata=galleries?.depthChunk(idX,idY)?:base.depthChunk(idX,idY)
        return Chunk(idX,idY,strata,anomalies.chunk(idX,idY))
    }
}
