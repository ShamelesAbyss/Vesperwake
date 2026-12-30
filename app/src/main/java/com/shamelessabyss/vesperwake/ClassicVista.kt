// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** Distant glass escarpments and a sparse, non-interactive treeline behind Classic terrain.
 * Only the masked, already visible surface contributes anchors. No terrain probes on the UI thread. */
internal object ClassicVista {
    fun steppe(b:LumenQuadBatch,w:Int,h:Int,u:Float,cx:Double,cy:Double,datum:Int,
               seed:Long,day:Float,tick:Long,rain:Boolean,glass:Boolean=true) {
        landscape(b,w,h,u,cx,cy,datum.toDouble(),seed,day,tick,rain,if(glass) 6 else 1)
    }

    internal fun fade(value:Float):Float {
        val t=value.coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }
    internal fun tint(a:Long,b:Long,f:Float):Int {
        if(f<=0f)return a.toInt()
        if(f>=1f)return b.toInt()
        fun channel(shift:Int):Int {
            val start=a.toInt() ushr shift and 255
            val delta=(b.toInt() ushr shift and 255)-start
            return (start+(delta*f).roundToInt()) shl shift
        }
        return 0xff000000.toInt() or channel(16) or channel(8) or channel(0)
    }

    /** TRL1 region values. A sky city hangs well above the ground plane. */
    fun landscape(b:LumenQuadBatch,w:Int,h:Int,u:Float,cx:Double,cy:Double,datum:Double,
                  seed:Long,day:Float,tick:Long,rain:Boolean,region:Int,storm:Float=-1f,zenith:Int=0) {
        if(u<=0f || w<=0 || h<=0) return
        val ground=when(region) {
            in 9..15 -> h.toFloat()
            in 16..20 -> h*.75f
            7,8 -> (h*.5f+(datum-cy).toFloat()*u).coerceIn(.14f*h,.85f*h)
            else -> h*.5f+(datum-cy).toFloat()*u
        }
        if(ground<=0f) return
        // Modern weather and light never displace a geographic layer.
        // Classic calls retain their original discrete bands and fade.
        val sun=if(storm>=0f)fade((day-.24f)/.24f) else if(day<.36f)0f else 1f
        val wet=if(storm>=0f)storm else if(rain)1f else 0f
        val clear=when {
            region in 9..15 -> 0xff120e2a
            region==1 -> 0xff282048
            region==7 -> 0xff100d2b
            region==19 -> 0xff241938
            region==20 -> 0xff0a0a27
            region==2 -> 0xff473662
            region==3 -> 0xff173059
            region==4 -> 0xff195288
            region==5 -> 0xff873e60
            region==16 -> 0xff294f85
            region==17 -> 0xff5b4c99
            region==8 -> 0xff125378
            region==18 -> 0xff38205e
            else -> 0xff274977
        }
        val enclosed=region in 9..15 || region==1 || region==7 || region==19 || region==20
        val sky=if(enclosed)clear.toInt() else tint(tint(0xff090f30,clear,sun).toLong(),0xff171d3e,wet)
        val base=when {
            region in 9..15 -> 0xff403058
            region==1 -> 0xffd39386
            region==7 -> 0xff37698a
            region==19 -> 0xffab87d2
            region==20 -> 0xff432968
            region==2 -> tint(0xffb76c74,0xffffc572,sun).toLong()
            region==3 -> tint(0xff567993,0xff95d8b5,sun).toLong()
            region==4 -> tint(0xff476494,0xffadf1f3,sun).toLong()
            region==5 -> tint(0xffb75656,0xffffb757,sun).toLong()
            region==16 -> tint(0xff4888a0,0xff95fff2,sun).toLong()
            region==17 -> tint(0xff956489,0xffffc49a,sun).toLong()
            region==8 -> tint(0xff485aa2,0xff89f1e3,sun).toLong()
            region==18 -> tint(0xff8d5798,0xfff69f9b,sun).toLong()
            else -> tint(0xffa370a5,0xffa1e2dc,sun).toLong()
        }
        val glow=if(enclosed)base.toInt() else tint(base,0xff8faabb,wet)
        b.gradient(0f,0f,w.toFloat(),ground,sky,glow)
        if(region in 16..20) b.gradient(0f,ground,w.toFloat(),h.toFloat(),glow,sky)
        if(region !in 9..15) b.stars(w,h,(u/24f).coerceAtLeast(.65f),if(region==20)1f else 1f-day*.8f)
        // One private background record expanded by the Vulkan worker. No scene atlas dependency.
        val index=b.count
        b.rect(cx.toFloat(),ground,u,(tick%1440L).toFloat(),0,11)
        if(b.count==index) return
        val cut=index*16
        b.floats[cut+4]=day
        b.floats[cut+5]=if(rain) 1f else 0f
        b.floats[cut+6]=when(region) { 6 -> 1f; 1 -> 0f; else -> region.toFloat() }
        b.floats[cut+7]=((seed xor (seed ushr 32)) and 65535L).toFloat()
        b.floats[cut+8]=(cy%1024.0).toFloat()
        if(storm>=0f) {
            // Private command 11 only. Slots 9–11 are regional light,
            // 12 is cloud cover, 13 stays inverse coverage, 14 opts in.
            b.floats[cut+9]=(zenith ushr 16 and 255)/255f
            b.floats[cut+10]=(zenith ushr 8 and 255)/255f
            b.floats[cut+11]=(zenith and 255)/255f
            b.floats[cut+12]=wet
            b.floats[cut+14]=1f
        }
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
        val twilight=fade((day-.12f)/.30f)
        val bark=tint(0xff8186ae,0xffb3cae0,twilight)
        val sway=sin((tick%360)*PI/180).toFloat()
        for(i in 1 until cols-1) {
            // World-ranked anchors are at least three columns apart.
            // Never let a new anchor on the left evict a visible one on the right.
            if(!b.canFitScene(7))break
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
            if(fen && slope<=1) {
                val size=u*(5.1f+key%7*.74f)
                Lanternfen.cypress(b,seed,wx,x,y+.2f*u,size*.72f,size+.2f*u,bark)
                b.fen(FenArt.MIST,((tick/14+key)%6).toInt(),x-u*(2.6f+sway*.4f),y-u*1.9f,
                    u*5.2f,u*.95f,0x50a7c6ed)
            } else if(!fen) {
                // Low, combed glass grass on the lip, with a fan of
                // seedheads on level ground. Keep the root still as the
                // tips change. These use the background art, never a pickup.
                val flip=key and 8!=0
                val lean=if(flip)-1f else 1f
                val tint=if(day<.24f)0xff7897c9.toInt() else 0xffbde6f5.toInt()
                val rise=(if(slope==0)1.35f else .72f)+.13f*(key%6)
                val fan=u*rise
                val phase=sin(((tick%360)+key%360)*PI/180).toFloat()
                if(slope==0 && key%3!=1) {
                    val fw=fan*1.23f
                    val anchor=if(flip).55f else .45f
                    b.fen(FenArt.WILLOW,if(phase>.1f)1 else 0,x-anchor*fw,y-fan,fw,fan+.025f*u,tint,flip)
                } else {
                    // The ridged face on a steep grade sits below the
                    // flower stalks, giving exposed shelves a broken profile.
                    b.fen(FenArt.FRACTURE,key and 1,x-.57f*u,y-.6f*fan,1.14f*u,.62f*fan,tint,flip)
                }
                val w=u*(.78f+.08f*(key%5))
                b.fen(FenArt.REED,3+key%3,x-w*.5f,y-w*.77f,w,w*.78f,0xffbaf3ff.toInt(),!flip)
                val bud=x+.19f*lean*u
                val height=u*(.8f+.11f*(key%4))
                b.gradient(bud-.036f*u,y-height,bud+.036f*u,y,0xffbdd8be.toInt(),0xff403d67.toInt())
                b.rect(bud-.054f*u,y-height-.1f*u,bud+.054f*u,y-height+.1f*u,
                    if(key and 4==0)0xfff9bc70.toInt() else 0xff72e9f4.toInt())
                val offset=.095f*phase*u
                for(tine in -1..1) {
                    val tip=x+tine*.15f*u
                    val size=u*(if(tine==0) .53f else .28f+key%5*.03f)
                    b.gradient(tip+offset,y-size,tip+offset+.068f*u,y,0xb5b4eeec.toInt(),0x1355919a)
                }
            }
        }
    }
}

/**
 * One companion per Field. Keep the two region keys on a reversible fade,
 * never the terrain, actors, lights or a retired world. Both distant layers
 * are sampled at the current camera. Classic carries bands with its layer,
 * expeditions interpolate cloud cover and regional light independently.
 */
internal class SkyTransit {
    private var seed=0L
    private var session=0L
    private var lastTime=Double.NaN
    private var lastX=0.0
    private var lastY=0.0
    private val exchange=SkyExchange()
    val starts get()=exchange.starts
    private var veil=0.0
    private var cloud=0.0
    private var datum=0.0
    private var target=0.0
    private var continental=false

    // The near bank and hero stay on the live raster. Only the distant
    // mist shares the continuously moving skyline datum and its two keys.
    val mistLine get() = datum
    fun mistTint(cy:Double): Int {
        fun cover(id:Int) = if(id in 1..8) 1.0 else 0.0
        val a=exchange.lower and 31
        val b=exchange.upper and 31
        val weight=exchange.weight
        val amount=(cover(a)*(1.0-weight)+cover(b)*weight)*
            ((datum-cy+4.0)*.5).coerceIn(0.0,1.0)
        val warmth=(if(a==5)1.0-weight else 0.0)+(if(b==5)weight else 0.0)
        return (((67+9*warmth)*amount).roundToInt() shl 24) or
            ((213+38*warmth).roundToInt() shl 16) or
            ((194-18*warmth).roundToInt() shl 8) or (229-104*warmth).roundToInt()
    }

    // Grove pages arrive on a different cadence from display frames. Keep
    // only the last presentation words through a short missing-page gap,
    // never an old road, forest, actor, or save. Three 6-tick observations.
    private var observedAt=Double.NaN
    private var observedRegion=0
    private var observedNeighbor=0
    private var observedShare=0
    private var observedShade=0
    private var observedZenith=0
    private var localCandidate=0
    private var localTicks=0.0
    private var fromLight=0
    private var toLight=0
    private var zenith=0
    private var lightAge=0.0

    // BW in private command 11, word 14. Exact integers fit in the
    // mantissa. 0/1 keep the old sky and regional lighting contracts.
    // Never retain the survey. A missing, retired or airborne seam has
    // no architecture, even if this world has permanent blight.
    private var seamSince=Double.NaN
    private var seamForm=0
    private fun seamWord(b:LumenQuadBatch,road:WaterRoad?,region:Int,
                         now:Double,reset:Boolean,animate:Boolean):Int {
        val w=road?.wild
        if(w==null || !road.expedition || region !in 1..15 || !SeamGarden.present(w) ||
            !b.artReady || b.count==0 || b.flags[0]!=12 || b.floats[3] !in 1600f..8192f) {
            seamSince=Double.NaN
            return 0
        }
        val gold=if(SeamGarden.echo(w))0 else 1
        val both=if(SeamGarden.contested(w))2 else 0
        // A different ruin starts its own reveal. The contested gate
        // keeps its silhouette when the local keeper or ward changes.
        val form=if(both!=0)both else gold
        if(reset || !seamSince.isFinite() || seamForm!=form)seamSince=now
        seamForm=form
        val blend=if(animate)(3+(now-seamSince)*3).toInt().coerceIn(1,15) else 15
        val ward=if(SeamGarden.restored(w))12 else if(SeamGarden.sheltered(w))4 else 0
        return 0x425700 or (blend shl 4) or gold or both or ward
    }

    private fun markSeam(b:LumenQuadBatch,start:Int,id:Int,word:Int,ground:Float,
                         x:Double,y:Double,u:Float,time:Long,world:Long,day:Float,wet:Boolean) {
        if(start==b.count)return
        var j=(b.count-1)*16
        if(b.flags[b.count-1]!=11) {
            // Lanternfen's resident page replaces command 11 with atlas
            // cuts. Its one unused sky slot may carry a decor-only pass.
            if(id!=1 || ground<=0f || !b.canFitScene(32))return
            j=b.count*16
            b.rect(x.toFloat(),ground,u,(time%1440L).toFloat(),0,11)
            b.floats[j+4]=day
            b.floats[j+5]=if(wet)1f else 0f
            b.floats[j+7]=((world xor (world ushr 32)) and 65535L).toFloat()
            b.floats[j+8]=(y%1024.0).toFloat()
            b.floats[j+12]=ClassicVista.fade(cloud.toFloat())
            b.floats[j+15]=1f
        } else if(b.floats[j+14]!=1f)return
        b.floats[j+14]=word.toFloat()
    }

    fun draw(b:LumenQuadBatch,w:Int,h:Int,u:Float,cx:Double,cy:Double,
             left:Int,top:Int,cols:Int,tiles:IntArray,road:WaterRoad?,world:Long,
             flume:Int,biome:Biome,classicVisible:Boolean,day:Float,
             tick:Long,fraction:Double,animate:Boolean,rain:Boolean) {
        val visit=road?.session ?: 0L
        val continent=road?.expedition==true
        val row=if(continent)road!!.surfaceRow.toDouble() else flume.toDouble()
        val now=tick.toDouble()+fraction.coerceIn(0.0,1.0)
        val elapsed=now-lastTime
        val reset=!elapsed.isFinite() || elapsed< -1.01 || elapsed>90 || seed!=world || session!=visit ||
            continent!=continental || abs(cx-lastX)>30 || abs(cy-lastY)>12
        if(reset) observedAt=Double.NaN
        val sky=if(continent)road?.scenery else null
        if(sky!=null && sky.horizon in 1..23) {
            observedAt=now
            observedRegion=sky.horizon
            observedNeighbor=sky.neighbor
            observedShare=sky.approach
            observedShade=sky.shade
            observedZenith=sky.zenith
        }
        val age=now-observedAt
        val recent=continent && age>= -1.01 && age<=18.0
        val region=when {
            recent -> observedRegion
            continent -> road!!.skyRegion(cy)
            biome==Biome.VITRIAL_STEPPE -> 6
            classicVisible && b.artReady && biome==Biome.LANTERNFEN -> 1
            else -> 0
        }
        fun style(id:Int):Int {
            if(continent)return id
            val band=when {
                id==1 -> if(day<.24f)0 else if(day>.68f)2 else 1
                else -> if(day<.36f)0 else 1
            }
            return id+(if(rain)32 else 0)+64*band
        }
        val key=style(region)
        val adjacent=if(recent && observedNeighbor in 1..23)observedNeighbor else region
        val shade=if(recent)observedShade.coerceIn(0,100)*.01 else 0.0
        val storm=if(rain)1.0 else 0.0
        val light=if(recent)observedZenith else 0
        if(reset) {
            localCandidate=0
            localTicks=0.0
            zenith=light
            toLight=light
            fromLight=light
            cloud=storm
            exchange.reset(key)
            veil=shade
            datum=row
            target=row
            seed=world
            session=visit
            continental=continent
        } else {
            val dt=elapsed.coerceIn(0.0,3.0)
            // The TRL1 datum is a terrain sample at one column. Slew the
            // distant vanishing line at most 1/8 tile per simulation tick.
            // The live actor, slopes, and shoreline stay tied to their cells.
            val delta=(target-datum).coerceIn(-1.0,1.0)
            datum+=delta*(.125*dt)
            target=row
            // Give large surface silhouettes twice the travel time of a
            // shaft or weather cue. The same clock runs backwards on a
            // reversal and is independent of 30/60/120 Hz presentation.
            val lower=exchange.lower and 31
            val upper=exchange.upper and 31
            val surface=continent && region in 1..8 && lower in 1..8 && upper in 1..8 &&
                (lower!=upper || region!=lower || adjacent!=region)
            // Without a regional page TRL1 only describes the local column.
            // Before spending a panorama on a new key, require one ordinary
            // survey interval of continuous evidence. Same-tick redraws and
            // folds earn no time. Native regional samples bypass this gate.
            var travel=dt
            if(continent && !recent && region!=lower && region!=upper) {
                if(localCandidate!=region) {
                    localCandidate=region
                    localTicks=0.0
                }
                val held=minOf(dt,6.0-localTicks)
                localTicks+=held
                travel-=held
            } else {
                localCandidate=0
                localTicks=0.0
            }
            // At A/B -> C/B, B may be a minority on both sides. The route
            // through B travels (1-oldB)+(1-newB) in layer weights, while
            // going via A then C costs oldB+1+newB. Keep B when shorter.
            // A faint shared edge must never become a full-screen detour.
            val oldShare=when(adjacent) {
                lower -> 1.0-exchange.weight
                upper -> exchange.weight
                else -> 0.0
            }
            val shared=recent && observedShare in 1..48 && lower!=upper &&
                region!=lower && region!=upper && oldShare+observedShare*.01>.5
            exchange.advance(if(shared)adjacent else key,style(adjacent),
                if(recent)observedShare else 0,if(surface)travel*.5 else travel)
            veil+=(shade-veil).coerceIn(-.04*dt,.04*dt)
            cloud+=(storm-cloud).coerceIn(-dt/24,dt/24)
            // RRT1 updates every six ticks. Interpolate the final RGB
            // between observations, starting each reversal at the displayed
            // light. Zero means no page and must never become black haze.
            if(toLight!=light) {
                fromLight=zenith
                toLight=light
                lightAge=0.0
            }
            if(zenith!=toLight) {
                lightAge+=dt
                zenith=if(lightAge>=6.0 || toLight==0 || fromLight==0) toLight else
                    ClassicVista.tint(fromLight.toLong(),toLight.toLong(),(lightAge/6).toFloat()) and 0xffffff
            }
        }
        val weight=exchange.weight
        lastTime=now
        lastX=cx
        lastY=cy
        val time=if(animate)tick else 0L
        val seam=seamWord(b,road,region,now,reset,animate)
        for(layer in 0..1) {
            if(layer==1 && weight<=0.0) break
            val layerKey=if(layer==0)exchange.lower else exchange.upper
            val id=layerKey and 31
            val wet=if(continent)rain else layerKey and 32!=0
            val sun=if(layerKey/64==style(id)/64) day else when {
                id==1 -> when(layerKey/64) {
                    0 -> day.coerceAtMost(.239f)
                    1 -> day.coerceIn(.24f,.68f)
                    else -> day.coerceAtLeast(.681f)
                }
                else -> if(layerKey<64)day.coerceAtMost(.359f) else day.coerceAtLeast(.36f)
            }
            val start=b.count
            if(continent) {
                road!!.distant(b,w,h,cx,cy,u,sun,world,time,wet,id,datum,cols,
                    ClassicVista.fade(cloud.toFloat()),zenith)
                if(id in 21..23)road.deepSky(b,h*.5f,cx,cy,u,time,id,datum)
                if(seam!=0 && id in 1..15 && (id<=8)==(region<=8))
                    markSeam(b,start,id,seam,h*.5f+(datum-cy).toFloat()*u,cx,cy,u,time,world,sun,wet)
            } else if(id==1) {
                Lanternfen.vista(b,w,h,u,cx,cy,left,top,cols,tiles,world,flume,sun,tick,animate,wet)
            } else {
                ClassicVista.steppe(b,w,h,u,cx,cy,flume,world,sun,time,wet,id==6)
            }
            if(layer==1 || weight>.5) {
                // Taper the old layer where the new sky has transparent
                // openings, notably at the lip of a vertical shaft. Start
                // only after the incoming light has half covered it.
                val f=if(layer==1)weight else (1-weight)*2
                val cover=(f*f*(3-2*f)).toFloat()
                for(i in start until b.count) {
                    val j=i*16
                    // Native command alpha is a validity sentinel. Reserved
                    // word 13 is inverse opacity only for these two commands.
                    if(b.flags[i]==11 || b.flags[i]==7) b.floats[j+13]=1f-cover
                    else {
                        b.floats[j+11]*=cover
                        b.floats[j+15]*=cover
                    }
                }
            }
        }
        // Paint behind all interactive layers. Lamps, minerals and actors
        // stay legible. No terrain read or extra texture is needed here.
        // One gradient in the existing Vulkan batch. The foreground, HUD
        // and light mask keep their unmodified contrast.
        if(zenith!=0) b.gradient(0f,0f,w.toFloat(),h.toFloat(),0x29000000 or zenith,0x08000000 or zenith)
        if(veil>0.004) {
            val dusk=(veil*135).toInt() shl 24
            val haze=(veil*66).toInt() shl 24
            b.gradient(0f,0f,w.toFloat(),h.toFloat(),dusk or 0x0c0e28,haze or 0x332457)
        }
    }
}
