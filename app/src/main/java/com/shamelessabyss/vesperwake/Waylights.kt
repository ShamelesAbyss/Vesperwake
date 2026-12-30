// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.LightField
import com.shamelessabyss.vesperwake.core.StrataSlice
import kotlin.math.abs
import kotlin.math.floor

/** The soil and shadow passes receive two different halves of the same
 * published frame. Join them only within this batch. No world reads, chart
 * predictions, stored addresses, or persistent world effects. */
internal class Waylights {
    companion object {
        // At most five flint faces (6 each) or four and one bank vignette
        // (up to 38). Live blight signs spend from this same limit first.
        const val LIMIT=64
        private const val WATER=1 shl 3
        private const val MOSS=(3 shl 3) or 1
    }
    private var raster:IntArray?=null
    private var tags:ByteArray?=null
    private var colony:IntArray?=null
    private var hasWax=false
    private var onlyFlowers=false
    // Retain only the accepted cells until the following reed pass in
    // this batch. A dark, culled or refused bloom cannot leave a hole.
    private var painted:IntArray?=null
    private var occupiedMask=0
    val bloomCount get()=Integer.bitCount(occupiedMask)
    fun covers(x:Int,y:Int)=occupiedMask!=0 && BlightFlora.occupied(painted,occupiedMask,x,y)
    private var x=0
    private var y=0
    private var left=0
    private var top=0
    private var columns=0
    private var tick=0L

    fun clear() {
        raster=null
        tags=null
        colony=null
        hasWax=false
        onlyFlowers=false
        painted=null
        occupiedMask=0
    }

    /** Only attach the immutable observation after this frame's soil. */
    fun blight(page:IntArray?,wild:IntArray?=null) {
        colony=if(raster!=null) page else null
        hasWax=colony!=null && BlightFlora.wax(wild)
    }

    fun stage(tiles:IntArray,natural:ByteArray?,cols:Int,rows:Int,ox:Int,oy:Int,
              px:Double,py:Double,time:Long,flowersOnly:Boolean=false) {
        clear()
        if(cols !in 2..96 || rows !in 2..64 || tiles.size!=cols*rows ||
            natural?.size!=2*tiles.size || !px.isFinite() || !py.isFinite()) return
        x=floor(px).toInt()-ox
        y=floor(py).toInt()-oy
        if(x !in 0 until cols || y !in 0 until rows || tiles[y*cols+x]!=0) return
        onlyFlowers=flowersOnly
        raster=tiles
        tags=natural
        left=ox
        top=oy
        columns=cols
        tick=time.coerceAtLeast(0L)
    }

    /** The cap and its light source have to be directly visible. The
     * surface is solid, so as with cave shadows we sample the air on that
     * face. A diagonal or horizontal two-tile sightline has one midpoint. */
    private fun visible(tiles:IntArray,field:ByteArray,light:LightField,c:Int,r:Int):Boolean {
        if(c !in 0 until columns || abs(c-x)>2 || r<1 || r-y !in 1..2 ||
            r>=light.height || light.at(c+left,r+top-1)<=0) return false
        val air=(r-1)*columns+c
        if(tiles[air]!=0 || field[air].toInt()!=0) return false
        val dx=c-x
        if(abs(dx)==2 || r-y==2) {
            val mid=(y+1)*columns+x+dx.compareTo(0)
            if(tiles[mid]!=0) return false
            if(abs(dx)==2 && tiles[(r-1)*columns+x+dx.compareTo(0)]!=0) return false
        }
        return true
    }

    fun draw(b:LumenQuadBatch,tiles:IntArray,cols:Int,baseX:Int,baseY:Int,light:LightField?,
             surface:StrataSlice?,ox:Float,oy:Float,u:Float,width:Int,height:Int) {
        val field=tags
        val page=colony
        val wax=hasWax
        val isolated=onlyFlowers
        val matching=raster===tiles
        clear()
        if(!matching || field==null || light==null || surface==null ||
            columns!=cols || left!=baseX || top!=baseY || surface.first!=left || surface.columns!=cols ||
            light.left!=left || light.top!=top || light.width!=cols || light.height!=tiles.size/cols ||
            !u.isFinite() || u<12f || !ox.isFinite() || !oy.isFinite() || width<1 || height<1 ||
            light.at(x+left,y+top)<=0 || !b.canFitScene(LIMIT) || b.count+LIMIT>b.maxQuads/3) return

        val stop=b.count+LIMIT
        val blooms=BlightFlora.paint(b,page,tiles,field,light,x,y,ox,oy,u,width,height,tick,wax)
        occupiedMask=blooms
        if(blooms!=0)painted=page
        if(isolated)return
        var nearest=3
        var bank=0
        var shore=0
        var edge=0
        var face=0
        var side=0
        for(c in maxOf(0,x-2)..minOf(cols-1,x+2)) {
            val r=surface.elevation(c)-top
            if(!visible(tiles,field,light,c,r)) continue
            val index=r*cols+c
            val material=field[index].toInt() and 255
            // A masked ore cell, a player block and a mined hole never
            // become flint because of their displayed rock sprite.
            if((material and 7)!=tiles[index]) continue
            val sx=ox+c*u
            val sy=oy+r*u
            if(sx<0f || sy<u || sx+u>width || sy+u>height) continue
            if(BlightFlora.occupied(page,blooms,c+left,r+top)) continue
            if(material==FieldSigns.STONE) {
                if(b.count+6<=stop) flint(b,sx,sy,u,c+left)
                continue
            }
            if((material!=FieldSigns.SAND && material!=MOSS) || abs(c-x)>=nearest) continue
            for(dir in -1..1 step 2) {
                val other=c+dir
                if(!visible(tiles,field,light,other,r) || sx+dir*u<0f || sx+(dir+1)*u>width) continue
                if(BlightFlora.occupied(page,blooms,other+left,r+top)) continue
                val adjacent=field[index+dir].toInt() and 255
                if((adjacent and 7)!=tiles[index+dir]) continue
                if(adjacent==FieldSigns.STONE && material==FieldSigns.SAND) {
                    if(surface.elevation(other)!=r+top) continue
                } else if(adjacent==WATER) {
                    // A natural bank leading to deeper water, not a puddle
                    // on a foundation or a flooded excavation.
                    if(surface.elevation(other)<=r+top || field[tiles.size+index+dir].toInt() and 120!=0) continue
                } else continue
                nearest=abs(c-x)
                bank=c
                shore=r
                edge=adjacent
                face=material
                side=dir
                break
            }
        }
        if(side==0 || b.count+38>stop) return
        val sx=ox+(bank+.5f)*u
        val sy=oy+shore*u
        val phase=((tick/10+(bank+left).toLong()) and 7L).toInt()
        if(edge==FieldSigns.STONE) moth(b,sx,sy,u,side,phase)
        else if(face==MOSS) lotus(b,sx,sy,u,side,phase)
        else shoal(b,sx,sy,u,side,phase)
    }

    // A crossing gleam set into the rock. No free-standing loot icon.
    private fun flint(b:LumenQuadBatch,x:Float,y:Float,u:Float,col:Int) {
        val p=u/16
        val hit=((tick/7-col) and 7L)==0L
        b.gradient(x+p,y+p,x+15*p,y+4*p,0xb3313e69.toInt(),0x1721153a)
        b.rect(x+2*p,y+3*p,x+8*p,y+5*p,0xff4e7794.toInt())
        b.rect(x+6*p,y+5*p,x+11*p,y+7*p,0xff80cbc8.toInt())
        b.rect(x+10*p,y+2*p,x+13*p,y+6*p,0xff4184a0.toInt())
        b.rect(x+11*p,y+p,x+14*p,y+3*p,if(hit)-1 else 0xff98e5dc.toInt())
        b.rect(x+4*p,y+2*p,x+6*p,y+4*p,if(hit)0xffffc477.toInt() else 0xffc9f7f6.toInt())
    }

    /** A saffron silk moth rests on the sand looking into the blue
     * flint. Two folded hindwings and eyespots frame a wax-gold abdomen. */
    private fun moth(b:LumenQuadBatch,x:Float,y:Float,u:Float,dir:Int,phase:Int) {
        val p=u/20
        val fold=if(phase in 3..4) 2 else if(phase in 2..5) 1 else 0
        val ink=0xff351e45.toInt()
        val red=0xffaa3e47.toInt()
        val amber=0xffff9e47.toInt()
        val silk=0xffffedab.toInt()
        fun mark(l:Int,t:Int,w:Int,h:Int,c:Int) {
            val sx=x+p*if(dir==1)l else -l-w
            b.rect(sx,y+t*p,sx+w*p,y+(t+h)*p,c)
        }
        mark(-6,0,13,2,0x61412244)
        mark(-3,-3,5,3,0xff8f7249.toInt())
        mark(-1,-5,2,3,0xffeecd84.toInt())
        for(d in -1..1 step 2) {
            fun wing(l:Int,t:Int,w:Int,h:Int,c:Int)=mark(if(d==1)l else -l-w,t,w,h,c)
            wing(2,-10,5,5,ink)
            wing(4,-6,2,2,ink)
            wing(2,-8,4,2,red)
            wing(3,-7,2,2,amber)
            wing(1,-13,7-fold,5,ink)
            wing(4-fold,-15,5,5,ink)
            wing(6-fold,-16,3,2,ink)
            wing(2,-12,5-fold,3,red)
            wing(4-fold,-14,4,4,amber)
            wing(6-fold,-15,2,2,silk)
            wing(5-fold,-12,2,2,ink)
            wing(5-fold,-12,1,1,0xff7be2de.toInt())
            wing(2,-16,1,3,ink)
            wing(3,-17,1,1,silk)
        }
        mark(-2,-13,4,6,ink)
        mark(-1,-11,2,5,amber)
        mark(-1,-12,3,2,silk)
        mark(-1,-9,2,1,red)
        mark(2,-12,1,1,ink)
    }

    /** Moss-side water. An opening pale lotus over a dark pad and a
     * small lantern reed. Ripple segments never leave the wet column. */
    private fun lotus(b:LumenQuadBatch,x:Float,y:Float,u:Float,dir:Int,phase:Int) {
        val p=u/20
        fun mark(l:Int,t:Int,w:Int,h:Int,c:Int) {
            val sx=x+p*if(dir==1)l else -l-w
            b.rect(sx,y+t*p,sx+w*p,y+(t+h)*p,c)
        }
        val leaf=0xff34887b.toInt()
        val dark=0xff143d50.toInt()
        val light=0xff8aefbd.toInt()
        val bloom=0xffffbdd6.toInt()
        val tip=0xfffff1cd.toInt()
        val spread=if(phase in 2..5)1 else 0
        mark(-3,-9,2,9,dark)
        mark(-2,-10,1,10,leaf)
        mark(-6,-6,2,3,leaf)
        mark(-5,-4,3,2,leaf)
        mark(-2,-5,3,2,dark)
        mark(0,-7,3,3,leaf)
        mark(1,-7,2,1,light)
        mark(-4,-14,5,5,0xff82374c.toInt())
        mark(-3,-15,3,6,0xffff9d52.toInt())
        mark(-3,-14,2,3,tip)
        mark(3,-15-spread,1,1,tip)
        mark(12,0,15,1,0x9ce6ffff.toInt())
        mark(13+spread,2,6,1,0x9c9ffff3.toInt())
        mark(22-spread,3,5,1,0x759ae6ea)
        mark(13,-2,13,2,dark)
        mark(15,-3,9,2,leaf)
        mark(14,-2,4,1,light)
        mark(19,-8-spread,2,5,tip)
        mark(18,-6-spread,4,4,bloom)
        for(d in -1..1 step 2) {
            val a=20+d*(4+spread)
            mark(a-2,-6,4,3,0xffa65083.toInt())
            mark(a-1,-7,2,3,bloom)
            mark(a-1,-7,2,1,tip)
        }
        mark(17,-4,6,2,0xffff89a7.toInt())
        mark(19,-5,2,2,tip)
    }

    /** Sand-side water. A silver flying fish breaks the surface next to
     * a ridged pearl shell. The moving tail keeps its root on the water. */
    private fun shoal(b:LumenQuadBatch,x:Float,y:Float,u:Float,dir:Int,phase:Int) {
        val p=u/20
        fun mark(l:Int,t:Int,w:Int,h:Int,c:Int) {
            val sx=x+p*if(dir==1)l else -l-w
            b.rect(sx,y+t*p,sx+w*p,y+(t+h)*p,c)
        }
        val ink=0xff23244a.toInt()
        val pearl=0xffffe9c9.toInt()
        val coral=0xffe17b7d.toInt()
        val teal=0xff40c8d7.toInt()
        val silver=0xffd6fff9.toInt()
        val arc=3-abs(3-phase)
        mark(-5,0,12,2,0x7d683647)
        mark(-4,-4,11,4,ink)
        mark(-2,-6,7,5,coral)
        mark(-3,-4,9,3,coral)
        mark(-1,-7,5,2,pearl)
        mark(0,-6,1,4,pearl)
        mark(3,-5,1,3,pearl)
        mark(-3,-4,1,2,pearl)
        mark(5,-4,1,2,pearl)
        mark(-2,-1,7,1,0xff973d65.toInt())
        mark(11,0,16,1,0x95a8ecff.toInt())
        mark(13,2,8+arc,1,0xa2d4fffb.toInt())
        mark(25,2,4,1,0x89a5e6fa.toInt())
        mark(12,-8-arc,2,1,silver)
        mark(26,-6-arc,1,2,silver)
        mark(13,-2,3,2,teal)
        mark(14,-4,3,2,teal)
        mark(15,-3,3,1,silver)
        mark(17,-4-arc,2,4+arc,ink)
        mark(15,-4-arc,5,2,teal)
        mark(17,-6-arc,8,4,ink)
        mark(19,-7-arc,5,2,ink)
        mark(20,-9-arc,2,3,ink)
        mark(24,-5-arc,3,2,ink)
        mark(18,-5-arc,7,2,teal)
        mark(19,-6-arc,5,2,silver)
        mark(20,-3-arc,4,2,silver)
        mark(23,-5-arc,1,1,ink)
        mark(20,-4-arc,2,2,0xff6072ab.toInt())
    }
}
