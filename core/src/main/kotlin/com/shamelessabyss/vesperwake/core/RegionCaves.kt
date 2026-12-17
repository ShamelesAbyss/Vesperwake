package com.shamelessabyss.vesperwake.core

/** Sparse gallery preview. Underlying terrain sampling and all live saves remain unchanged. */
class RegionCaves(private val world:RegionBlueprint,val version:Int=VERSION) {
    init { require(version==VERSION) }

    fun stratum(x:Int,y:Int):RegionBlueprint.Stratum {
        require(x in RegionBlueprint.MIN_X..RegionBlueprint.MAX_X && y in RegionBlueprint.MIN_Y..RegionBlueprint.MAX_Y)
        return if(inCorridor(y,corridorTop(x))) RegionBlueprint.Stratum.AIR else world.stratum(x,y)
    }

    fun depthChunk(idX:Int,idY:Int):List<RegionBlueprint.Stratum> {
        val base=world.depthChunk(idX,idY)
        val size=RegionBlueprint.CHUNK_COLUMNS
        val firstX=idX*size; val firstY=idY*size
        val ceilings=Array<Int?>(size){corridorTop(firstX+it)}
        if(ceilings.all{it==null}) return base
        return List(base.size){i->
            if(inCorridor(firstY+i/size,ceilings[i%size])) RegionBlueprint.Stratum.AIR else base[i]
        }
    }

    private fun inCorridor(y:Int,top:Int?)=top!=null && y>=top && y<top+HEIGHT

    data class Mouth(val x:Int,val direction:Int) {
        init { require(direction==1 || direction==-1) }
    }

    /** Intended portal metadata, not a traversability or safety assertion. */
    fun mouthAt(x:Int):Mouth? = withMouth(x) { m,d -> Mouth(m,d) }

    internal fun originalSurfaceY(x:Int)=world.column(x).surfaceY

    internal fun corridorTop(x:Int):Int? = withMouth(x) { mouth,direction ->
        val along=(x-mouth)*direction
        if(along !in 0 until LENGTH) null else originalSurfaceY(mouth)-2+along/2
    }

    private inline fun <T> withMouth(x:Int, use:(Int,Int)->T?):T? {
        if(x !in RegionBlueprint.MIN_X..RegionBlueprint.MAX_X) return null
        val district=Math.floorDiv(x,DISTRICT)
        val layout=layout(district)
        if(layout%3L==0L) return null
        val direction=if((layout and 4L)==0L) 1 else -1
        val mouth=district*DISTRICT+(if(direction==1)12 else 83)
        if(mouth !in RegionBlueprint.MIN_X..RegionBlueprint.MAX_X) return null
        return use(mouth,direction)
    }

    private fun layout(district:Int):Long {
        var a=world.seed xor 191L xor (district.toLong()*-7046029254386353131L)
        a=(a xor (a ushr 30))*-4658895280553007687L
        a=(a xor (a ushr 27))*-7723592293110705685L
        return (a xor (a ushr 31)) ushr 1
    }

    companion object {
        const val VERSION=1
        private const val DISTRICT=96
        private const val LENGTH=64
        private const val HEIGHT=3
    }
}
