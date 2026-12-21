// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** Distant glass escarpments and a sparse, non-interactive treeline behind Classic terrain.
 * Only the masked, already visible surface contributes anchors. No terrain probes on the UI thread. */
internal object ClassicVista {
    fun steppe(b:LumenQuadBatch,w:Int,h:Int,u:Float,cx:Double,cy:Double,datum:Int,
               seed:Long,day:Float,tick:Long,rain:Boolean,glass:Boolean=true) {
        if(u<=0f || w<=0 || h<=0) return
        val ground=h*.5f+(datum-cy).toFloat()*u
        if(ground<=0f) return
        val sky=when {
            !glass -> 0xff282048
            rain -> 0xff171d3e
            day<.36f -> 0xff090f30
            else -> 0xff274977
        }.toInt()
        val glow=when {
            !glass -> 0xffd39386
            rain -> 0xff8faabb
            day<.36f -> 0xffa370a5
            else -> 0xffa1e2dc
        }.toInt()
        b.gradient(0f,0f,w.toFloat(),ground,sky,glow)
        b.stars(w,h,(u/24f).coerceAtLeast(.65f),1f-day*.8f)
        // One private background record expanded by the Vulkan worker. No scene atlas dependency.
        val index=b.count
        b.rect(cx.toFloat(),ground,u,(tick%1440L).toFloat(),0,11)
        if(b.count==index) return
        val cut=index*16
        b.floats[cut+4]=day
        b.floats[cut+5]=if(rain) 1f else 0f
        b.floats[cut+6]=if(glass) 1f else 0f
        b.floats[cut+7]=((seed xor (seed ushr 32)) and 65535L).toFloat()
        b.floats[cut+15]=1f
    }

    private fun rank(x:Int,seed:Long):Int {
        val key=(x*0x1e35a7bd) xor seed.toInt() xor (seed ushr 32).toInt()
        val mix=(key xor (key ushr 16))*0x45d9f3b
        return (mix xor (mix ushr 16)) and Int.MAX_VALUE
    }

    fun fringe(b:LumenQuadBatch,w:Int,h:Int,u:Float,ox:Float,oy:Float,left:Int,top:Int,
               cols:Int,cells:IntArray,strata:StrataSlice,seed:Long,day:Float,tick:Long) {
        if(u<10f || cols<3) return
        val spring=Lanternfen.spill(seed)
        val sway=sin((tick%360)*PI/180).toFloat()
        var used=0
        for(i in 1 until cols-1) {
            if(used>=16 || b.count>b.maxQuads-24) break
            val wx=left+i
            if(wx in spring-15..spring+10) continue
            val fen=RegionClimate.at(wx)==Biome.LANTERNFEN
            val key=rank(wx,seed)
            val spacing=if(fen)2 else 3
            var first=true
            for(dx in -spacing..spacing) if(dx!=0 && rank(wx+dx,seed)<key) { first=false; break }
            if(!first) continue
            val floor=strata.elevation(i)
            val row=floor-top
            if(row !in 3 until cells.size/cols) continue
            val index=row*cols+i
            if(cells[index]!=Tile.MOSS.ordinal || cells[index-cols]!=0 ||
                cells[index-2*cols]!=0 || cells[index-3*cols]!=0) continue
            val slope=max(abs(floor-strata.elevation(i-1)),abs(floor-strata.elevation(i+1)))
            val x=ox+(i+.5f)*u
            val y=oy+row*u
            if(y<0f || y>h+u*10 || x< -5*u || x>w+5*u) continue
            used++
            if(fen && slope<=1) {
                val size=u*(5.1f+key%7*.74f)
                val shade=if(day<.24f) 0xc88186ae.toInt() else 0xe2b3cae0.toInt()
                b.fen(FenArt.CYPRESS,0,x-size*.36f,y-size,size*.72f,size+.2f*u,shade,key%2==0)
                b.fen(FenArt.MIST,((tick/14+key)%6).toInt(),x-u*(2.6f+sway*.4f),y-u*1.9f,
                    u*5.2f,u*.95f,0x50a7c6ed)
            } else if(!fen) {
                // Fine wind-bent tines behind a genuine open lip. No collectible or tree hitbox.
                val offset=.095f*sway*u
                for(tine in -1..1) {
                    val tip=x+tine*.15f*u
                    val size=u*(if(tine==0) .53f else .28f+key%5*.03f)
                    b.gradient(tip+offset,y-size,tip+offset+.068f*u,y,0xb5b4eeec.toInt(),0x1355919a)
                }
            }
        }
    }
}
