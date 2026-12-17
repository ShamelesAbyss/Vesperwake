package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Seeded preview predictions only, not a terrain mutator or measured simulation. */
class RegionAnomalies(private val base:RegionBlueprint,val mode:Mode,val version:Int=VERSION) {
    enum class Mode(val storageKey:String) {
        NONE("none"), GLASSBLIGHT("glassblight"), HUSHWELL("hushwell")
    }
    data class Signal(val crustPotential:Int,val dampingPotential:Int)
    private data class Band(val centerX:Int,val width:Int,val centerDepth:Int,val depthRadius:Int)
    companion object {
        const val VERSION=1
        val NORMAL=Signal(0,0)
    }
    init { require(version==VERSION) }

    fun signal(x:Int,y:Int):Signal {
        require(x in RegionBlueprint.MIN_X..RegionBlueprint.MAX_X && y in RegionBlueprint.MIN_Y..RegionBlueprint.MAX_Y)
        val band=profile(x)?:return NORMAL
        return evaluate(x,y,base.column(x).surfaceY,band)
    }

    fun chunk(idX:Int,idY:Int):List<Signal> {
        require(idX in RegionBlueprint.MIN_CHUNK..RegionBlueprint.MAX_CHUNK &&
            idY in RegionBlueprint.MIN_DEPTH_CHUNK..RegionBlueprint.MAX_DEPTH_CHUNK)
        val n=RegionBlueprint.CHUNK_COLUMNS
        if(mode==Mode.NONE) return List(n*n){NORMAL}
        val x0=idX*n; val y0=idY*n
        val bands=Array<Band?>(n){profile(x0+it)}
        if(bands.all{it==null}) return List(n*n){NORMAL}
        val columns=base.chunk(idX)
        return List(n*n){i->
            val j=i%n; val b=bands[j]
            if(b==null) NORMAL else evaluate(x0+j,y0+i/n,columns[j].surfaceY,b)
        }
    }

    private fun profile(x:Int):Band? {
        if(mode==Mode.NONE) return null
        val glass=mode==Mode.GLASSBLIGHT
        val pitch=if(glass)173 else 211
        val district=Math.floorDiv(x,pitch)
        var z=base.seed xor (if(glass)211L else 911L) xor (district.toLong()*-7046029254386353131L)
        z=(z xor (z ushr 30))*-4658895280553007687L
        z=(z xor (z ushr 27))*-7723592293110705685L
        val m=(z xor (z ushr 31)) ushr 1
        if(m%4L==0L) return null
        val center=district*pitch+if(glass)42+((m ushr 5)%89L).toInt() else 54+((m ushr 5)%104L).toInt()
        val width=(if(glass)14 else 24)+((m ushr 13)%8L).toInt()
        if(abs(x-center)>=width) return null
        return if(glass) Band(center,width,4,7) else Band(center,width,22+((m ushr 21)%14L).toInt(),13)
    }

    private fun evaluate(x:Int,y:Int,surface:Int,b:Band):Signal {
        val depth=y-surface
        if(depth<0) return NORMAL
        val rx=b.width-abs(x-b.centerX); val ry=b.depthRadius-abs(depth-b.centerDepth)
        if(rx<=0 || ry<=0) return NORMAL
        val score=(100*rx*ry)/(b.width*b.depthRadius)
        if(score==0) return NORMAL
        return if(mode==Mode.GLASSBLIGHT) Signal(score,0) else Signal(0,score)
    }
}
