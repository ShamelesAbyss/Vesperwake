// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** Distant glass escarpments and a sparse, non-interactive treeline behind Classic terrain.
 * Only the masked, already visible surface contributes anchors. No terrain probes on the UI thread. */
internal object ClassicVista {
    fun steppe(b:LumenQuadBatch,w:Int,h:Int,u:Float,cx:Double,cy:Double,datum:Int,
               seed:Long,day:Float,tick:Long,rain:Boolean) {
        if(u<=0f || w<=0 || h<=0) return
        val ground=h*.5f+(datum-cy).toFloat()*u
        if(ground<=0f) return
        val dusk=day<.36f
        val sky=when { rain -> 0xff192343; dusk -> 0xff0d1638; else -> 0xff314f7c }.toInt()
        val glow=when { rain -> 0xff698793; dusk -> 0xff764e83; else -> 0xffa3dccf }.toInt()
        b.gradient(0f,0f,w.toFloat(),ground,sky,glow)
        b.stars(w,h,(u/24f).coerceAtLeast(.65f),1f-day*.8f)
        val diam=min(u*7f,h*.29f)
        b.fen(FenArt.MOON,0,w*.72f-diam*.5f,ground-diam*1.56f,diam,diam,
            if(rain) 0x99bcf6ff.toInt() else 0xe2b3faff.toInt())
        val breeze=sin((tick%840)*PI/420).toFloat()
        val phase=Math.floorMod(seed,503L).toFloat()
        for(i in 0..1) {
            val layer=if(i==0) FenArt.RANGE else FenArt.WOOD
            val unit=u/(if(i==0) 11.5f else 24f)
            val span=layer.w*unit
            val offset=w*.5f-(cx*(if(i==0) .063 else .21)*u).toFloat()+phase*unit
            var x=offset-floor(offset/span)*span-span
            repeat(12) {
                if(x<w) b.fen(layer,0,x,ground-layer.h*unit,span+1f,layer.h*unit,
                    if(i==0) 0xc493d5ff.toInt() else 0xc769adc9.toInt(),i==0)
                x+=span
            }
            if(i==0) {
                // Broken spines lean into the prevailing wind above the lower mist.
                val start=floor((cx*.14-w*.5/u)/14).toInt()
                for(j in start..start+9) {
                    val key=rank(j,seed)
                    val foot=w*.5f+((j*14.0-cx*.14)*u).toFloat()
                    if(foot< -6*u || foot>w+5*u) continue
                    val size=(3.1f+key%8*.67f)*u
                    b.fen(FenArt.SPIRE,0,foot-size*.25f,ground-size,size*.5f,size,0xb789cddd.toInt(),key%2==0)
                    b.fen(FenArt.SPIRE,0,foot+u*.65f,ground-size*.69f,size*.34f,size*.69f,0x9474b6d4.toInt(),true)
                    b.fen(FenArt.MIST,((tick/16+j.toLong()).mod(6)),foot-u*(4f+breeze),ground-u*3.7f,10*u,u*1.32f,0x606fdffb)
                }
                b.gradient(0f,ground-u*(5.6f+breeze*.35f),w.toFloat(),ground,0x0065aece,0x9c7fc1cf.toInt())
            }
        }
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
            if(slope<=1 && (fen || key%3!=1)) {
                val size=u*(if(fen) 5.1f+key%7*.74f else 3.6f+key%5*.73f)
                val shade=when { day<.24f -> 0xc88186ae; fen -> 0xe2b3cae0; else -> 0xcd83c3d2 }.toInt()
                b.fen(FenArt.CYPRESS,0,x-size*.36f,y-size,size*.72f,size+.2f*u,shade,key%2==0)
                if(fen) b.fen(FenArt.MIST,((tick/14+key)%6).toInt(),x-u*(2.6f+sway*.4f),y-u*1.9f,
                    u*5.2f,u*.95f,0x50a7c6ed)
            } else if(!fen) {
                val size=(1.25f+key%6*.45f)*u
                b.fen(FenArt.SPIRE,0,x-size*.23f,y-size,size*.46f,size,0xc993deea.toInt(),key%2==1)
            }
        }
    }
}
