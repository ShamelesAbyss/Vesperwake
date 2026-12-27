// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Biome
import com.shamelessabyss.vesperwake.core.RainWindow
import com.shamelessabyss.vesperwake.core.RasterIndex
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile

/** Inspect the same foreground and background batches that feed LUMEN. */
internal object SurfaceAtmosphereChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        println("SURFACE_ATMOSPHERE_OK rain, roof, motion, mist, vegetation")
    }

    fun verify() {
        check(SurfaceAtmosphere.rainLabels.size==3 && SurfaceAtmosphere.mistLabels.size==3)
        for(i in listOf(Int.MIN_VALUE,-1,2,3,Int.MAX_VALUE)) {
            check(SurfaceAtmosphere.rainTint(i)==0x668cbbde)
            check(SurfaceAtmosphere.mistTint(0x4cfbb07d,i)==0x4cfbb07d)
        }
        for(alpha in 0..255) {
            val rgb=0xabcdef
            val full=(alpha shl 24) or rgb
            check(SurfaceAtmosphere.mistTint(full,0)==rgb)
            check(SurfaceAtmosphere.mistTint(full,1)==((alpha/2 shl 24) or rgb))
            check(SurfaceAtmosphere.mistTint(full,2)==full)
        }
        rain()
        mist()
    }

    private fun rain() {
        val w=Sandbox.begin(0)
        val front=RainWindow.sample(w,-386,4)
        check(front.mixed)
        val open=RasterIndex.build(IntArray(48),4,12,w,-386,-50)
        val roof=RasterIndex.build(IntArray(48){if(it<4)Tile.STONE.ordinal else 0},4,12,w,-386,-50)
        val b=LumenQuadBatch(300)
        fun emit(ink:Int?,limit:Int=96,sky:RasterIndex=open):FloatArray {
            b.clear()
            if(ink==null)Lanternfen.rain(b,front,sky,limit,96,240,1f,13,-384.0,-45.0,24f,-386,-50)
            else Lanternfen.rain(b,front,sky,limit,96,240,1f,13,-384.0,-45.0,24f,-386,-50,ink)
            check(b.count<=288 && b.dropped==0)
            return b.floats.copyOf(b.count*16)
        }
        val standard=emit(null)
        check(standard.isNotEmpty() && standard.contentEquals(emit(2)))
        for(ink in 0..2) {
            check(emit(ink,0).isEmpty() && emit(ink,sky=roof).isEmpty())
            val f=emit(ink,Int.MAX_VALUE)
            check(f.size==standard.size)
            val alpha=intArrayOf(41,71,102)[ink]/255f
            for(j in f.indices)check(f[j]==if(j%16==11 || j%16==15)alpha else standard[j])
        }
    }

    private fun mist() {
        val p=RootsPanel(1,IntArray(28),intArrayOf(2,20,0,3,8,0,0x56524731),IntArray(0),horizon=5)
        val road=WaterRoad(IntArray(28).apply {
            this[10]=5;this[16]=20;this[27]=0x54524c31
        },1,IntArray(28),p)
        val b=LumenQuadBatch(256)
        val sky=SkyTransit()
        val cells=IntArray(16*12){if(it/16>=8)1 else 0}
        sky.draw(b,720,1420,28f,6.0,20.0,0,12,16,cells,road,100,20,
            Biome.VITRIAL_STEPPE,true,.7f,600,0.0,true,false)
        fun draw(veil:Int?):FloatArray {
            b.clear()
            if(veil==null)road.verge(b,sky,360f,720f,6.0,20.0,28f,0,12,16,12,cells,100,600)
            else road.verge(b,sky,360f,720f,6.0,20.0,28f,0,12,16,12,cells,100,600,veil)
            check(b.dropped==0 && b.count in 1..7)
            return b.floats.copyOf(b.count*16)
        }
        val standard=draw(null)
        check(standard.contentEquals(draw(2)))
        // The final cypress keeps every position, texture and alpha word.
        val off=draw(0)
        check(off.size==16 && off[11]==1f && standard.size>16)
        check(standard.copyOfRange(standard.size-16,standard.size).contentEquals(off))
        val half=draw(1)
        check(half.size==standard.size)
        for(i in half.indices) {
            if(i<half.size-16 && (i%16==11 || i%16==15)) {
                check(standard[i]==76f/255 && half[i]==38f/255)
            } else check(half[i]==standard[i])
        }
    }
}
