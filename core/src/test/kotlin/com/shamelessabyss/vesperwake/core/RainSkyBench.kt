package com.shamelessabyss.vesperwake.core

import kotlin.math.floor
import kotlin.math.hypot

private const val columns=78
private const val rows=62
private data class Scene(val world:Sandbox,val left:Int,val top:Int,val raster:IntArray,val probes:IntArray)
@Volatile private var sink=0L

/** CPU-only benchmark; world/raster construction and the independent visibility oracle are not timed. */
fun main() {
    val covered=Sandbox.begin(6L)
    repeat(25) { covered.tick() }
    val moss=ToolRay.Cell(floor(covered.x).toInt(),8)
    check(ToolRay.trace(covered.x,covered.y,0.0,1.0,1.0,covered::tile).mine==moss)
    check(covered.workMine(moss.x,moss.y)==MineResult.MINED)
    val dx=.5-covered.x
    val dy=5.5-covered.y
    val strength=(hypot(dx,dy)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
    check(ToolRay.trace(covered.x,covered.y,dx,dy,strength,covered::tile).build==ToolRay.Cell(0,5))
    check(covered.place(0,5,Tile.MOSS))
    val worlds=listOf(covered,Sandbox.begin(-117L),Sandbox.begin(8L),Sandbox.begin(-19L))
    val windows=listOf(-33 to -26,-11 to -8,-1 to 6,-1 to 18,-41 to 28,145 to 4)
    val suite=worlds.flatMap { world -> windows.map { (left,top) ->
        val raster=IntArray(columns*rows) { i->world.tile(left+i%columns,top+i/columns).ordinal }
        val probes=IntArray(48) { i ->
            when(i) { 0->(-left).coerceIn(0,columns-1); 1->(3-left).coerceIn(0,columns-1); else->(i*1217+79)%(columns*4) }
        }
        Scene(world,left,top,raster,probes)
    } }
    val old=suite.map { RasterIndex.build(it.raster,columns,rows) }
    val sky=suite.map { RasterIndex.build(it.raster,columns,rows,it.world,it.left,it.top) }
    var oldWet=0
    var skyWet=0
    var falsePositive=0
    for((i,scene) in suite.withIndex()) for(k in scene.raster.indices) {
        val c=k%columns
        val r=k/columns
        val v0=old[i].rainReaches(c,r)
        val v1=sky[i].rainReachesFromSky(c,r)
        if(v0) oldWet++
        if(v1) skyWet++
        if(v0 && !v1) falsePositive++
        val x=scene.left+c
        val y=scene.top+r
        check(v1==(scene.world.tile(x,y)==Tile.AIR && (-96 until y).all { scene.world.tile(x,it)==Tile.AIR }))
        check(!v1 || v0)
    }
    fun run(exact:Boolean,cold:Boolean,repetitions:Int):Long {
        var digest=0L
        repeat(repetitions) {
            for((i,scene) in suite.withIndex()) {
                val index=if(cold) {
                    if(exact) RasterIndex.build(scene.raster,columns,rows,scene.world,scene.left,scene.top)
                    else RasterIndex.build(scene.raster,columns,rows)
                } else if(exact) sky[i] else old[i]
                digest=digest*31+index.oreCount
                for(k in scene.probes) {
                    val c=k%columns
                    val r=k/columns
                    val visible=if(exact) index.rainReachesFromSky(c,r) else index.rainReaches(c,r)
                    digest=digest*33+if(visible) 1 else 0
                }
            }
        }
        return digest
    }
    check(run(true,true,1)==run(true,false,1) && run(false,true,1)==run(false,false,1))
    println("RAIN_SKY_BENCH sceneCount=${suite.size} grid=${columns}x$rows cells=${suite.size*columns*rows} probes=${suite.size*48} old=$oldWet exact=$skyWet falsePositive=$falsePositive oldHash=${run(false,true,1)} exactHash=${run(true,true,1)}")
    fun paired(cold:Boolean,count:Int,warm:Int,repetitions:Int) {
        fun time(exact:Boolean):Long {
            val start=System.nanoTime()
            val digest=run(exact,cold,repetitions)
            val finish=System.nanoTime()
            sink=sink xor digest
            return finish-start
        }
        repeat(warm) { if(it%2==0) { time(false); time(true) } else { time(true); time(false) } }
        val legacy=LongArray(count)
        val exact=LongArray(count)
        val delta=LongArray(count)
        repeat(count) { i->
            if(i%2==0) { legacy[i]=time(false); exact[i]=time(true) }
            else { exact[i]=time(true); legacy[i]=time(false) }
            delta[i]=exact[i]-legacy[i]
        }
        fun summary(data:LongArray)=data.sorted().let {
            "p50=${it[count/2].toDouble()/repetitions}ns p95=${it[(count*95+99)/100-1].toDouble()/repetitions}ns"
        }
        println("cold=$cold alternatingPairs=$count warmPairs=$warm suitesPerSample=$repetitions original ${summary(legacy)} sky ${summary(exact)} paired_delta ${summary(delta)} sink=$sink")
    }
    paired(true,51,40,12)
    paired(false,71,40,700)
}
