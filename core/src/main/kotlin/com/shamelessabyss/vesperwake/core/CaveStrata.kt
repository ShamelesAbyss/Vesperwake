package com.shamelessabyss.vesperwake.core

/** Stylized geology keyed to generated elevation, not a material map. */
object CaveStrata {
    const val MAX_COLUMNS = 96
    private val depths = intArrayOf(0, 7, 16, 32, 132)
    private val color = intArrayOf(
        0xff281c32.toInt(),0xff241a31.toInt(),0xff1c172a.toInt(),0xff141322.toInt(),
        0xff172a38.toInt(),0xff162432.toInt(),0xff152031.toInt(),0xff111827.toInt()
    )
    const val BANDS = 4
    fun depth(edge:Int):Int = depths[edge]
    fun color(biome:Biome,band:Int):Int = color[biome.ordinal * BANDS + band]
}

/** Read-only columns from the simulation lane; the renderer never sees the mutable world. */
class StrataSlice internal constructor(val first:Int,private val heights:IntArray) {
    val columns=heights.size
    fun elevation(index:Int)=heights[index]
}
class StrataWindow {
    private var seed:Long?=null
    private var slice:StrataSlice?=null
    fun sample(world:Sandbox,first:Int,columns:Int):StrataSlice? {
        if(columns !in 1..CaveStrata.MAX_COLUMNS || first !in -1_000_096..1_000_096) return null
        val old=slice
        if(old!=null && old.first==first && old.columns==columns && seed==world.seed) return old
        return StrataSlice(first,IntArray(columns){ world.groundDatum(first+it) }).also {
            seed=world.seed; slice=it
        }
    }
}
