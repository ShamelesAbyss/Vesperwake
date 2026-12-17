package com.shamelessabyss.vesperwake.core

/** Immutable weather cells sampled on the worker, not recalculated for every drawn rain streak. */
class RainWindow private constructor(private val world:Sandbox,private val first:Int,private val columns:Int,
                                     private val episode:Long,private val wet:BooleanArray,val any:Boolean,val mixed:Boolean) {
    val width:Int get()=columns
    fun matches(world:Sandbox,left:Int,width:Int):Boolean=
        this.world===world && first==left && columns==width && episode==world.clockTicks/Sandbox.WEATHER_TICKS

    fun raining(column:Int):Boolean=column in wet.indices && wet[column]

    enum class Direction(val label:String) { WEST("west"), EAST("east") }
    data class Front(val direction:Direction,val distance:Int,val outsideWeather:Weather)

    /** Observes the closest different region within this sampled window, not a forecast. */
    fun nearestFront(observerColumn:Int):Front? {
        val local=observerColumn.toLong()-first
        if(!mixed || local !in 0L until columns.toLong()) return null
        val at=local.toInt()
        val across=if(wet[at]) Weather.CLEAR else Weather.RAIN
        for(distance in 1 until columns) {
            val west=at-distance
            val east=at+distance
            if(west>=0 && wet[west]!=wet[at]) return Front(Direction.WEST,distance,across)
            if(east<columns && wet[east]!=wet[at]) return Front(Direction.EAST,distance,across)
        }
        return null
    }

    /** Current short, slanted streaks cross at most one tile per axis. Never paint through cover. */
    fun streakVisible(index:RasterIndex,fromColumn:Int,fromRow:Int,toColumn:Int,toRow:Int):Boolean {
        val left=minOf(fromColumn,toColumn)
        val right=maxOf(fromColumn,toColumn)
        val top=minOf(fromRow,toRow)
        val bottom=maxOf(fromRow,toRow)
        if(right.toLong()-left>1L || bottom.toLong()-top>1L || !raining(left) || !raining(right)) return false
        return index.rainReachesFromSky(left,top) && index.rainReachesFromSky(right,top) &&
            index.rainReachesFromSky(left,bottom) && index.rainReachesFromSky(right,bottom)
    }

    companion object {
        fun sample(world:Sandbox,left:Int,columns:Int):RainWindow {
            require(columns in 1..128 && left<=Int.MAX_VALUE-columns+1)
            val wet=BooleanArray(columns) { world.weatherAt(left+it)==Weather.RAIN }
            val count=wet.count { it }
            return RainWindow(world,left,columns,world.clockTicks/Sandbox.WEATHER_TICKS,wet,count>0,count in 1 until columns)
        }
    }
}
