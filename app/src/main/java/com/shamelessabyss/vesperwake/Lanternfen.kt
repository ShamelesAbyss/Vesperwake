// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** Scene binding 3 is independent of the native 256px glyph page. */
internal fun LumenQuadBatch.fen(art:FenArt, frame:Int, x:Float, y:Float, w:Float, h:Float,
                              tint:Int=-1, flip:Boolean=false) {
    if(!artReady || frame !in 0 until art.frames || w<=0f || h<=0f) { cull(); return }
    val l=(art.x+frame*(art.w+4))/512f
    val r=l+art.w/512f
    val top=art.y/512f
    textured(x,y,x+w,y+h,if(flip) r else l,top,if(flip) l else r,top+art.h/512f,tint,LumenQuadBatch.TEX_SCENE or
        (if(art==FenArt.CARILLON || art==FenArt.WIDOW || art==FenArt.SCRIBE || art==FenArt.MASK || art==FenArt.REGENT || art==FenArt.HERON || art==FenArt.GLASS) LumenQuadBatch.FLAG_CRITICAL else 0))
}

internal object Lanternfen {
    /** A single unscaled atlas window per tree. The foot of the baked trunk
     * sits at column 45 of 96. Keep that foot over the sampled bank even
     * when mirroring a crown. Never use camera, weather or time for shape. */
    internal fun cypress(b:LumenQuadBatch,seed:Long,col:Int,root:Float,ground:Float,
                         span:Float,rise:Float,shade:Int) {
        val stock=seed xor (col.toLong()*-7046029254386353131L)
        val z=(stock xor (stock ushr 32))*-4658895280553007687L
        val key=(z xor (z ushr 29)).toInt()
        val flip=key and 1!=0
        val h=rise*(1f-((key ushr 1) and 15)*.011f)
        val w=span*(1f-((key ushr 5) and 15)*.016f)
        val pivot=if(flip)51f/96f else 45f/96f
        // Independent cool and copper highlights. Preserve authored opacity.
        val red=(shade ushr 16 and 255)*(256-((key ushr 9) and 31)) ushr 8
        val green=(shade ushr 8 and 255)*(256-((key ushr 14) and 15)) ushr 8
        val blue=(shade and 255)*(256-((key ushr 18) and 31)) ushr 8
        val tint=(shade and -0x1000000) or (red shl 16) or (green shl 8) or blue
        b.fen(FenArt.CYPRESS,0,root-w*pivot,ground-h,w,h,tint,flip)
    }

    fun spill(seed:Long)=4+Math.floorMod(seed,4L).toInt()

    /** Stops at the first actual obstruction. Missing raster data is never assumed empty. */
    fun impact(cells:IntArray,cols:Int,top:Int,col:Int,lip:Int):Int {
        if(col !in 0 until cols || lip<top) return Int.MIN_VALUE
        val rows=cells.size/cols
        for(row in lip-top until rows) {
            if(cells[row*cols+col]!=0) return top+row
        }
        return Int.MIN_VALUE
    }

    private fun cycle(sprite:FenArt,tick:Long)=((tick/sprite.ticks)%sprite.frames).toInt()

    fun vista(b:LumenQuadBatch,width:Int,height:Int,u:Float,cx:Double,cy:Double,
              left:Int,top:Int,cols:Int,cells:IntArray,seed:Long,datum:Int,
              day:Float,tick:Long,animate:Boolean,rain:Boolean) {
        val mid=width*.5f
        val ground=height*.5f+(datum-cy).toFloat()*u
        if(ground<=0) return
        val time=if(animate) tick else 0L
        val sky=if(rain) 0xff494676.toInt() else if(day>.68f) 0xff555fa0.toInt() else 0xff171943.toInt()
        val glow=if(rain) 0xffab8190.toInt() else if(day<.24f) 0xff855787.toInt() else 0xffffa681.toInt()
        b.gradient(0f,0f,width.toFloat(),ground,sky,glow)
        b.stars(width,height,(u/24f).coerceAtLeast(.65f),1f-day)
        val moon=min(u*5.6f,height*.49f)
        val skyY=ground-u*3.3f
        b.fen(FenArt.MOON,0,mid+width*.073f-moon*.5f,skyY-moon*.73f,moon,moon,
            (if(rain) 0xafffffff.toInt() else 0xeaffffff.toInt()))
        val shade=if(rain) 0xffa0abc8.toInt() else if(day<.24f) 0xff8886ad.toInt() else -1
        for(i in 0..1) {
            val art=if(i==0) FenArt.RANGE else FenArt.WOOD
            val px=u/18f
            val span=art.w*px
            val offset=mid-(cx*(if(i==0) .09 else .24)*u).toFloat()+Math.floorMod(seed,257L)*px
            var x=offset-floor(offset/span)*span-span
            while(x<width) {
                b.fen(art,0,x,ground-art.h*px,span,art.h*px,shade)
                x+=span
            }
            if(i==0) {
                val mist=(sin((time%480L)*PI/240)*.13).toFloat()*u
                b.gradient(0f,ground-u*3+mist,width.toFloat(),ground,0x00c699d0,0x97c699d0.toInt())
            }
        }
        val spring=spill(seed)
        val sx=mid+(spring-cx).toFloat()*u
        // The ruined road is in the middle distance. Deck and piers are scenery,
        // and the player crosses in front of them on the actual terrain.
        val deck=ground-5*u
        for(k in -2..2) {
            val x=sx+(k*5-4)*u
            if(x+u*5<0 || x>width) { b.cull(); continue }
            b.fen(FenArt.SPAN,if(k==0 || k==2) 1 else 0,x,deck,5*u,5*u,
                if(day<.24f) 0xff9282ab.toInt() else 0xffd8c6de.toInt(),k==2)
        }
        for(k in -1..1 step 2) {
            val x=sx+(if(k<0) -13 else 6)*u
            if(x+u*6<0 || x>width) { b.cull(); continue }
            cypress(b,seed,spring+(if(k<0)-10 else 9),x+3*u,ground,5.55f*u,7.875f*u,shade)
        }
        val lip=datum-4
        val impact=impact(cells,cols,top,spring-left,lip)
        if(impact<=lip) return
        val y=ground+(impact-datum)*u
        fun supported(col:Int):Boolean {
            if(col !in 0 until cols) return false
            val i=(impact-top)*cols+col
            return i>=cols && cells[i]!=0 && cells[i-cols]==0
        }
        val center=spring-left
        val pool=impact==datum && supported(center-2) && supported(center-1) &&
            supported(center+1) && supported(center+2)
        val base=y-if(pool) .48f*u else 0f
        val fallTop=ground-4*u
        b.fen(FenArt.SPOUT,0,sx-.25f*u,fallTop-.31f*u,1.5f*u,.54f*u)
        b.fen(FenArt.FALL,cycle(FenArt.FALL,time),sx,fallTop,u,base-fallTop)
        if(pool) b.fen(FenArt.BASIN,cycle(FenArt.BASIN,time),sx-1.6f*u,base,4.2f*u,.48f*u)
        b.fen(FenArt.MIST,cycle(FenArt.MIST,time),sx-.34f*u,base-.64f*u,1.68f*u,.75f*u)
        if(impact==datum && supported(center-5) && supported(center-4))
            b.fen(FenArt.SHOAL,((time/10)%3).toInt(),sx-5*u,y-.34f*u,1.65f*u,.34f*u)
    }

    fun animal(b:LumenQuadBatch,a:Sighting,motion:MosskipperMotion.Frame,warning:StrikeWarning?,
               playerX:Double,x:Float,y:Float,u:Float,tick:Long,t:Double,animate:Boolean) {
        val glass=a.species==Species.GLASSBACK
        // An unavailable scene asset must never make a hostile body or tell invisible.
        if(!b.artReady) {
            val warn=glass && GlassbackTelegraph.warningVisible(a.intent==Intent.WARN,warning,a.id,tick)
            val half=if(glass) .42f*u else .26f*u
            val high=y-if(glass) .48f*u else .30f*u
            b.rect(x-half,high,x+half,y,when {
                warn -> 0xfff08a72.toInt()
                glass -> 0xff8a7ba8.toInt()
                else -> 0xff74b889.toInt()
            })
            if(glass) b.rect(x-.28f*u,high-.16f*u,x+.28f*u,high,0xffc9e4f2.toInt())
            if(warn) b.strokeRect(x-half,high-.35f*u,x+half,y,2f,0xffffe789.toInt())
            return
        }
        val pos=if(animate) motion.visualX(a,tick,t) else a.x.toDouble()
        val left=if(pos!=a.x.toDouble()) pos>a.x else if(glass)
            a.intent==Intent.WARN && a.x+.5>playerX else a.intent==Intent.FLEE && a.x+.5<playerX
        if(glass) {
            val warn=GlassbackTelegraph.warningVisible(a.intent==Intent.WARN,warning,a.id,tick)
            val lift=GlassbackTelegraph.extension(warning,a.id,tick,t,animate)
            b.fen(FenArt.GLASS,if(warn) 1+(2*lift).roundToInt() else 0,x-.65f*u,y-1.1f*u,1.3f*u,1.1f*u,flip=left)
            if(GlassbackTelegraph.warningVisible(false,warning,a.id,tick)) {
                b.rect(x-.06f*u,y-2*u,x+.06f*u,y-1.75f*u,0xffffe789.toInt())
                b.rect(x-.06f*u,y-1.68f*u,x+.06f*u,y-1.56f*u,0xffffe789.toInt())
            }
        } else {
            val phase=if(animate) cycle(FenArt.SKIPPER,tick+(a.id and 7)) else 0
            b.fen(FenArt.SKIPPER,phase,x-.5f*u,y-.73f*u,u,.73f*u,flip=left)
        }
    }

    fun pick(b:LumenQuadBatch,x:Float,y:Float,u:Float,left:Boolean,upgraded:Boolean,
             stride:SurveyorStride.Pose,progress:Float,animate:Boolean) {
        val phase=if(animate && progress>0) (progress*3).toInt().coerceIn(0,2) else 0
        val offset=SurveyorGearMotion.verticalOffset(stride.swing,stride.tuck,
            stride.swing!=0f,progress>0,animate)
        b.fen(FenArt.PICK,phase+if(upgraded) 3 else 0,
            x+(if(left) -.91f else .12f)*u,y+(-.52f+offset)*u,.79f*u,.79f*u,flip=left)
    }

    // Horizontal runs avoid spending an entire foreground pool on cave interiors.
    // Only decoration is budgeted here. Actor, reticle and HUD slots remain available.
    fun shadow(b:LumenQuadBatch,cells:IntArray,cols:Int,left:Int,top:Int,light:LightField?,
               strata:StrataSlice?,ox:Float,oy:Float,u:Float,width:Int,height:Int) {
        b.waylights.draw(b,cells,cols,left,top,light,strata,ox,oy,u,width,height)
        val rows=cells.size/cols
        val stop=min(b.maxQuads/3,b.count+480)
        for(row in 0 until rows) {
            val y=floor(oy+row*u)
            if(y>=height || y+u<0) continue
            val wy=top+row
            var previous=0
            var start=0
            for(col in 0..cols) {
                val x=floor(ox+col*u)
                var alpha=0
                if(col<cols && x<width && x+u>=0) {
                    val depth=wy-(strata?.elevation(col) ?: 10)
                    val i=row*cols+col
                    if(depth>0) {
                        val wx=left+col
                        val exposed=cells[i]==0 || PrismaAtlas.hasAirNeighbor(cells,cols,rows,col,row)
                        val level=if(!exposed || light==null) 0 else maxOf(light.at(wx,wy),
                            maxOf(light.at(wx-1,wy),light.at(wx+1,wy)),
                            maxOf(light.at(wx,wy-1),light.at(wx,wy+1)))
                        // Native lighting already shades each face, even beyond the
                        // lantern. Leave the texture visible under a light depth tint.
                        alpha=((if(exposed) 18 else 32)*(depth/7f).coerceAtMost(1f)*
                            (1-level/8f).coerceAtLeast(0f)).toInt()
                        if(row>0 && cells[i]==0 && cells[i-cols] in 1..2 && level>0 && b.count<stop)
                            b.fen(FenArt.ROOTS,Math.floorMod(wx*47+wy,5),x,y,u,u)
                    }
                }
                if(alpha!=previous) {
                    if(previous>0) {
                        if(b.count>=stop) { b.cull(); return }
                        b.rect(floor(ox+start*u),y,x,floor(oy+(row+1)*u),(previous shl 24) or 0x0b0918)
                    }
                    previous=alpha
                    start=col
                }
            }
        }
    }

    fun rain(vkFgBatch:LumenQuadBatch,rainWindow:RainWindow,index:RasterIndex,rainStreaks:Int,
             width:Int,height:Int,scale:Float,tick:Long,cx:Double,cy:Double,u:Float,left:Int,top:Int,rainInk:Int=2) {
        val mx=width*.5f
        val my=height*.5f
        if(rainWindow.any && rainStreaks>0) {
            val w=max(1,width); val h=max(1,height)
            val shift=(tick%1800).toInt()
            val cap=min(rainStreaks,96)
            val tint=SurfaceAtmosphere.rainTint(rainInk)
            for(i in 0 until cap) {
                val rx=((i*109+shift*2)%w).toFloat()
                val ry=((i*173+shift*11)%h).toFloat()
                val ex=rx-3*scale; val ey=ry+12*scale
                val ix=floor(cx+(rx-mx)/u).toInt()-left; val iy=floor(cy+(ry-my)/u).toInt()-top
                val jx=floor(cx+(ex-mx)/u).toInt()-left; val jy=floor(cy+(ey-my)/u).toInt()-top
                if(rainWindow.streakVisible(index,ix,iy,jx,jy)) {
                    vkFgBatch.rainStreak(rx,ry,-3*scale,12*scale,scale.coerceAtLeast(1f),tint)
                }
            }
        }
    }
}
