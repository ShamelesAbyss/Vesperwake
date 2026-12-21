// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** Main-thread cartography from confirmed frames only. No native sampling,
 * prediction, terrain generation, or serialized world state. The sheet and
 * the mini share one bounded survey for the lifetime of this Field. */
internal class NightChart {
    companion object {
        const val LIMIT=768
        const val ROCK=2
        const val WATER=3
        const val GRASS=4
        const val TRACK=5
        const val RADIUS=14
        private const val AIR=1
        private const val VOID=0
        private fun key(x:Int,y:Int)=(x.toLong() shl 32) or (y.toLong() and 0xffffffffL)
        private fun offset(x:Int,y:Int)=(x and 15) or ((y and 15) shl 4)
        private val colors=intArrayOf(0xff110f23.toInt(),0xff302546.toInt(),0xff986c82.toInt(),
            0xff59bbef.toInt(),0xff70d5aa.toInt(),0xffffc772.toInt())
    }

    private val sheets=LinkedHashMap<Long,ByteArray>(64,.75f,true)
    private val finds=LinkedHashMap<Long,NightStores.Location>()
    private val profile=IntArray(RADIUS*2+1)
    private val trace=IntArray(profile.size)
    private var session=0L
    private var epoch=Long.MIN_VALUE
    private var tick=Long.MIN_VALUE
    private var label=""
    private var home:NightStores.Location?=null
    private var pack:NightStores.Location?=null
    private var target:Trailmark?=null
    private var pins:List<Trailmark> = emptyList()
    var x=0; private set
    var y=0; private set
    var region=""; private set
    var depth:Int?=null; private set
    var miniEnabled=true
    val ready get()=sheets.isNotEmpty()
    val sheetCount get()=sheets.size
    val landmarks get()=finds.values
    val flags get()=pins
    val destinations get()=listOfNotNull(home,pack)
    val bearing get()=target

    fun stores(stores:NightStores) {
        home=stores.home
        pack=stores.dropped
    }

    fun cell(x:Int,y:Int):Int=sheets[key(x shr 4,y shr 4)]?.get(offset(x,y))?.toInt() ?: VOID

    /** Omit the padding outside the display, looking no further than ten
     * columns. Stop at the first solid face and collapse ore into rock. */
    fun observe(sid:Long,time:Long,px:Double,py:Double,revision:Long,
                left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,geology:ByteArray?,
                light:PrismaVisibilityMask?,strata:StrataSlice?,landmark:FieldLandmark?,
                marks:List<Trailmark>,focused:Int?,road:WaterRoad?,biome:Biome,
                spanX:Float,spanY:Float) {
        if(cols !in 1..16384 || rows !in 1..16384 || cols*rows !in 1..16384 ||
            cells.size<cols*rows || !px.isFinite() || !py.isFinite() ||
            px !in -1_000_096.0..1_000_096.0 || py !in -1024.0..1024.0 ||
            !spanX.isFinite() || !spanY.isFinite() || spanX<2f || spanY<2f) return
        val cx=floor(px).toInt()
        val cy=floor(py).toInt()
        if(cx-left !in 0 until cols || cy-top !in 0 until rows) return
        if(sid!=session || time<tick) {
            sheets.clear(); finds.clear()
            home=null; pack=null
            session=sid
        }
        if(ready && cx==x && cy==y && focused==target?.id && marks===pins &&
            time>=tick && time-tick<if(revision==epoch)24L else 5L) return
        x=cx; y=cy
        tick=time
        epoch=revision
        region=if(road?.expedition==true) road.region else
            if(biome==Biome.LANTERNFEN) "Lanternfen" else "Vitrial Steppe"
        val column=if(strata==null) -1 else x-strata.first
        depth=if(strata!=null && column in 0 until strata.columns)
            (y-strata.elevation(column)+1).coerceAtLeast(0) else null
        pins=marks
        target=marks.firstOrNull { it.id==focused }
        val mark=target
        label=if(mark==null) "X $x" else {
            val d=mark.x-x
            "M${mark.id} "+when { d<0 -> "W ${-d}"; d>0 -> "E $d"; else -> "X 0" }
        }
        // Values from pages already published to the HUD take precedence.
        road?.roots?.let { panel ->
            if(panel.page==6) home=NightStores.from(null,panel.p,null,null).home
            if(panel.page==3) pack=NightStores.from(panel.p,null,null,null).dropped
        }
        val rx=min(10,(spanX/2-1).toInt())
        val ry=min(6,(spanY/2-1).toInt())
        val minX=max(x-rx,left); val maxX=min(x+rx,left+cols-1)
        val minY=max(y-ry,top); val maxY=min(y+ry,top+rows-1)
        val start=(y-top)*cols+x-left
        fun clear(dx:Int,dy:Int):Boolean {
            val steps=max(abs(dx),abs(dy))
            for(i in 1 until steps) {
                val mx=(dx*i+if(dx<0) -steps/2 else steps/2)/steps
                val my=(dy*i+if(dy<0) -steps/2 else steps/2)/steps
                if(cells[start+my*cols+mx]!=Tile.AIR.ordinal) return false
            }
            return true
        }
        for(v in (minY shr 4)..(maxY shr 4)) for(u in (minX shr 4)..(maxX shr 4)) {
            val k=key(u,v)
            var bytes=sheets[k]
            val baseX=u*16; val baseY=v*16
            for(j in max(minY,baseY)..min(maxY,baseY+15)) {
                for(i in max(minX,baseX)..min(maxX,baseX+15)) {
                    val idx=(j-top)*cols+i-left
                    val distance=max(abs(i-x),abs(j-y))
                    if(distance>2 && light!=null && (idx>=light.size || !light.isLit(idx))) continue
                    if(!clear(i-x,j-y)) continue
                    if(bytes==null) {
                        if(sheets.size>=LIMIT) sheets.remove(sheets.keys.first())
                        bytes=ByteArray(256)
                        sheets[k]=bytes
                    }
                    val off=offset(i,j)
                    val tile=cells[idx]
                    val value=when {
                        i==x && j==y -> TRACK
                        tile==Tile.MOSS.ordinal -> GRASS
                        tile!=Tile.AIR.ordinal -> ROCK
                        bytes[off].toInt()==TRACK -> TRACK
                        geology?.getOrNull(idx)?.toInt()==8 -> WATER
                        else -> AIR
                    }
                    bytes[off]=value.toByte()
                }
            }
        }
        if(landmark!=null && abs(landmark.x-x)<=1 && abs(landmark.y-y)<=1 &&
            cell(landmark.x,landmark.y)!=VOID && (light==null ||
                ((landmark.y-top)*cols+landmark.x-left).let { it in 0 until light.size && light.isLit(it) })) {
            val k=key(landmark.x,landmark.y)
            if(k !in finds && finds.size>=32) finds.remove(finds.keys.first())
            finds[k]=NightStores.Location(landmark.kind.title,landmark.x,landmark.y)
        }
        // Cache a profile so idle frames are allocation free.
        for(n in profile.indices) {
            profile[n]=0; trace[n]=0
            for(r in 0..12) {
                val dy=if(r%2==0) -(r/2) else (r+1)/2
                val tile=cell(x+n-RADIUS,y+dy)
                if(tile==TRACK && trace[n]==0) trace[n]=dy+7
                if(tile in ROCK..GRASS && profile[n]==0) profile[n]=(tile shl 8) or (dy+7)
            }
        }
    }

    /** Local relief and breadcrumb trail. Never borrow the HUD reserve.
     * 5 border quads + 58 samples + 3 markers + <=13 glyphs. */
    fun mini(batch:LumenQuadBatch,atlas:LumenUiAtlas?,right:Float,top:Float,scale:Float,
             room:Float,height:Float) {
        if(!miniEnabled || !ready || room<110*scale || height<top+235*scale ||
            batch.maxQuads-batch.count<400 || scale<=0f) return
        val left=right-103f*scale
        val s=3.25f*scale
        val midX=(left+right)*.5f
        val midY=top+25f*scale
        batch.panel(left,top,right,top+61f*scale,0xbf141126.toInt(),0xaa68567c.toInt(),scale)
        for(n in profile.indices) {
            val xx=midX+(n-RADIUS)*s
            val v=profile[n]
            if(v!=0) {
                val yy=midY+((v and 255)-7)*s
                batch.rect(xx-s*.5f,yy,xx+s*.5f,yy+s,colors[v ushr 8])
            }
            if(trace[n]!=0) {
                val yy=midY+(trace[n]-7)*s
                batch.rect(xx-scale,yy-scale,xx+scale,yy+scale,colors[TRACK])
            }
        }
        val pin=target
        if(pin!=null) {
            val xx=midX+(pin.x-x).coerceIn(-RADIUS,RADIUS)*s
            val yy=midY+(pin.y-y).coerceIn(-6,6)*s
            batch.rect(xx-scale,yy-4*scale,xx+scale,yy+3*scale,0xffd892fc.toInt())
        }
        batch.rect(midX-s,midY-scale,midX+s,midY+scale,-1)
        batch.rect(midX-scale,midY-s,midX+scale,midY+s,-1)
        if(atlas!=null) batch.text(atlas,label, left+5*scale,top+47*scale,11*scale,0xffffdda8.toInt())
    }

    data class Viewport(val x:Int,val y:Int,val step:Float)
    fun fit(width:Int,height:Int):Viewport {
        var a=x; var b=x; var c=y; var d=y
        fun add(i:Int,j:Int) { a=min(a,i); b=max(b,i); c=min(c,j); d=max(d,j) }
        for(k in sheets.keys) {
            val tx=(k shr 32).toInt()*16; val ty=k.toInt()*16
            add(tx,ty); add(tx+15,ty+15)
        }
        for(pin in pins) add(pin.x,pin.y)
        for(pos in destinations) add(pos.x,pos.y)
        for(pos in landmarks) add(pos.x,pos.y)
        return Viewport((a+b)/2,(c+d)/2,max(.125f,max((b-a+2f)/(width-20),(d-c+2f)/(height-20))))
    }

    /** Small pixel map for the paused Android dialog. At overview scale,
     * select the most useful sample per pixel regardless of traversal order. */
    fun pixels(width:Int,height:Int,view:Viewport):IntArray {
        require(width in 32..512 && height in 32..320 && view.step>=.0625f)
        val values=ByteArray(width*height)
        val result=IntArray(width*height)
        val size=max(1,ceil(1f/view.step).toInt())
        fun sx(i:Int)=width/2+((i-view.x)/view.step).roundToInt()
        fun sy(j:Int)=height/2+((j-view.y)/view.step).roundToInt()
        for((k,page) in sheets) {
            val tx=(k shr 32).toInt()*16; val ty=k.toInt()*16
            if(sx(tx)>=width+size || sx(tx+15)<-size || sy(ty)>=height+size || sy(ty+15)<-size) continue
            for(i in page.indices) {
                val v=page[i]
                if(v.toInt()==VOID) continue
                val l=sx(tx+(i and 15))-size/2
                val t=sy(ty+(i shr 4))-size/2
                for(row in max(0,t) until min(height,t+size)) {
                    for(col in max(0,l) until min(width,l+size)) {
                        val off=row*width+col
                        if(v>values[off]) values[off]=v
                    }
                }
            }
        }
        for(i in values.indices) {
            val v=values[i].toInt()
            result[i]=if(v==VOID && i%width%16==0 && i/width%16==0) 0xff473957.toInt() else colors[v]
        }
        fun dot(i:Int,j:Int,color:Int) {
            if(i in 0 until width && j in 0 until height) result[j*width+i]=color
        }
        fun marker(i:Int,j:Int,r:Int,color:Int,cross:Boolean=false) {
            val xx=sx(i); val yy=sy(j)
            for(dx in -r..r) for(dy in -r..r) {
                val n=abs(dx)+abs(dy)
                if(n<=r) dot(xx+dx,yy+dy,if(n==r || cross && dx*dy!=0) colors[0] else color)
            }
        }
        for(loc in landmarks) marker(loc.x,loc.y,3,0xff8fead9.toInt())
        home?.let { marker(it.x,it.y,5,0xffffd373.toInt()) }
        pack?.let { marker(it.x,it.y,5,0xffff8f92.toInt()) }
        for(pin in pins) marker(pin.x,pin.y,if(pin==target) 5 else 3,0xffd898ff.toInt())
        if(ready) marker(x,y,4,-1,true)
        return result
    }
}
