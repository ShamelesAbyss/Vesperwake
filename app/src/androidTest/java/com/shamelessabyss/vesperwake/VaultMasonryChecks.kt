// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.floor

/** Verify the accents independently of the existing VLT1 coffer and HUD. */
internal object VaultMasonryChecks {
    @JvmStatic fun main(args:Array<String>)=verify()

    fun verify() {
        val w=Sandbox.begin(101L)
        val x=floor(w.x).toInt()
        val y=floor(w.y).toInt()
        val cols=9
        val rows=9
        val left=x-4
        val top=y-4
        val at=4*cols+4
        val tiles=IntArray(cols*rows){3}
        val field=ByteArray(tiles.size*2)
        val faces=IntArray(112)
        fun set(i:Int,raw:Int,masked:Int=raw and 7) {
            tiles[i]=masked
            field[i]=raw.toByte()
        }
        for(i in tiles.indices)set(i,if(i%cols==4 && i<=at)0 else 139)
        fun light():LightField {
            val raster=FrameTerrainRaster(w,w.terrainEpoch,left,top,cols,rows,tiles)
            return CaveLightWindow(true).sampleWithRaster(w,left,top,cols,rows,raster)
        }
        val lit=light()
        val ready=Drystone(x,y,1,4)
        val hud=320
        val keep=384
        fun paint(v:Drystone=ready,budget:Int=1600,u:Float=32f,l:LightField?=lit,
                  f:ByteArray?=field,g:IntArray?=faces,px:Double=w.x,
                  b:LumenQuadBatch=LumenQuadBatch(keep+hud+64,hud)):LumenQuadBatch {
            VaultMasonry.draw(b,v,tiles,f,l,g,left,top,cols,px,w.y,0f,0f,u,budget)
            check(b.dropped==0 && b.attempted==b.count && b.canFitScene(keep))
            for(i in 0 until b.count) {
                val a=i*16
                val q=b.floats
                val west=q[a]>=3*u && q[a+2]<=4*u
                val east=q[a]>=5*u && q[a+2]<=6*u
                check((west || east) && q[a]<q[a+2] && q[a+1]<q[a+3])
                check(q[a+1]>=3*u && q[a+3]<=5*u && b.flags[i]==0)
            }
            return b
        }
        val small=mutableSetOf<Int>()
        val full=mutableSetOf<Int>()
        for(family in 1..3) {
            val art=Drystone(x,y,family,4)
            val fine=paint(art)
            val low=paint(art,800)
            check(fine.count==VaultMasonry.DETAIL && low.count==VaultMasonry.SIMPLE)
            check(full.add(fine.floats.contentHashCode()) && small.add(low.floats.contentHashCode()))
            for(stage in 5..8)check(paint(Drystone(x,y,family,stage)).floats.contentEquals(fine.floats))
            check(paint(art,u=12.25f).count==low.count)
        }
        for(stage in -1..3)check(paint(Drystone(x,y,1,stage)).count==0)
        check(paint(Drystone(x,y,4,4)).count==0 && paint(Drystone(x,y,2,9)).count==0)
        check(paint(px=w.x+9).count==0 && paint(px=Double.NaN).count==0)
        check(paint(u=11f).count==0 && paint(u=Float.NaN).count==0)
        check(paint(f=null).count==0 && paint(f=ByteArray(tiles.size)).count==0)
        check(paint(g=null).count==0 && paint(g=IntArray(111)).count==0)
        check(paint(l=null).count==0)
        check(paint(b=LumenQuadBatch(keep+hud+31,hud)).count==0)
        check(paint(b=LumenQuadBatch(keep+hud+32,hud)).count==32)
        check(paint(b=LumenQuadBatch(keep+hud+64,hud).apply{artReady=false}).count==0)
        // An opaque corner blocks a displaced observer even if both ends
        // are independently lit. A stale light field cannot reopen a seal.
        set(at-1,0)
        set(at-2,0)
        val bright=light()
        set(at-1,139)
        check(paint(l=bright,px=w.x-2).count==0)
        set(at-2,139)
        set(at-cols,139)
        val dark=light()
        check(paint().count==0)
        set(at-cols,0)
        check(dark.at(x,y-1)==0 && paint(l=dark).count==0)
        set(at,8)
        check(paint().count==0)
        set(at,0)
        for(code in listOf(14,18,19,20,21,22,23)) {
            faces[8*7+2]=code shl 24
            check(paint().count==0)
            faces[8*7+2]=0
            faces[7*7+3]=code
            check(paint().count==32)
            faces[7*7+3]=0
        }
        // Hidden veins match plain chalk. A revealed vein remains entirely
        // visible, including both upper faces on Tiny -716092311.
        val ref=paint()
        for(code in listOf(35,139,147,155,163,140)) {
            set(at-1,code,3)
            check(paint().floats.contentEquals(ref.floats))
        }
        for(code in listOf(0,3,4,8,140)) {
            set(at-1,code)
            check(paint().count==32)
        }
        set(at-1,139)
        set(at-cols-1,140)
        set(at-cols+1,140)
        val iron=paint(Drystone(x,y,3,4))
        check(iron.count==36 && (0 until iron.count).all {iron.floats[it*16+1]>=128f})
        println("VAULT_MASONRY_PASS modes 32/64, three guilds, lighting, LOS, paid faces, revealed ore, HUD")
    }
}
