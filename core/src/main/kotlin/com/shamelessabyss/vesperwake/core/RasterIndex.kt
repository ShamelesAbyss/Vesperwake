package com.shamelessabyss.vesperwake.core

/** Small immutable index over the same tile raster the Canvas already draws. */
class RasterIndex private constructor(private val firstSolid:IntArray,private val ore:IntArray,private val rows:Int,private val skyAbove:BooleanArray?) {
    val oreCount get()=ore.size
    fun oreIndex(i:Int)=ore[i]
    fun rainReaches(column:Int,row:Int):Boolean =
        column in firstSolid.indices && row in 0 until rows && row<firstSolid[column]

    val hasSkyEvidence:Boolean get()=skyAbove!=null
    fun skyDepth(column:Int):Int =
        if(column in firstSolid.indices && skyAbove?.get(column)==true) firstSolid[column] else 0
    fun rainReachesFromSky(column:Int,row:Int):Boolean =
        rainReaches(column,row) && skyAbove?.get(column)==true

    /** The unknown row outside the raster is not evidence of exposed terrain. */
    fun exposedTop(cells:IntArray,index:Int):Boolean =
        index in firstSolid.size until cells.size && cells[index-firstSolid.size]==Tile.AIR.ordinal

    companion object {
        fun build(cells:IntArray,cols:Int,rows:Int):RasterIndex=build(cells,cols,rows,null)

        fun build(cells:IntArray,cols:Int,rows:Int,world:Sandbox,left:Int,top:Int):RasterIndex {
            require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
            return build(cells,cols,rows,world.openSkyAbove(left,top,cols))
        }

        private fun build(cells:IntArray,cols:Int,rows:Int,skyAbove:BooleanArray?):RasterIndex {
            require(cols in 1..128 && rows in 1..128 && cells.size==cols*rows)
            val air=Tile.AIR.ordinal; val lumen=Tile.LUMEN.ordinal
            val roof=IntArray(cols){rows}
            var count=0; var at=0
            for(row in 0 until rows) for(col in 0 until cols) {
                val cell=cells[at++]
                if(cell!=air && roof[col]==rows) roof[col]=row
                if(cell==lumen) count++
            }
            val ores=IntArray(count)
            if(count!=0) {
                var j=0
                for(i in cells.indices) if(cells[i]==lumen) ores[j++]=i
            }
            return RasterIndex(roof,ores,rows,skyAbove)
        }
    }
}
