// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/** Run LastwickGallery with the output PNG path. Static scenery frames the
 * actual surveyor and outfit batches. This is a host study of the poses. */
internal object LastwickGallery {
    private const val span=92
    private const val foot=57
    private const val lane=64
    private const val width=span*6
    private const val height=352
    private val pixels=IntArray(width*height)
    private val letters by lazy {
        File("app/src/main/cpp/eidolith_lumen_font.hpp").readLines().mapNotNull { s ->
            if(!s.trimStart().startsWith("{{0x"))null
            else s.substringAfter("{{").substringBefore("}}").split(',').map { it.trim().removePrefix("0x").toInt(16) }
        }
    }

    private fun page(dyes:String):IntArray {
        val tex=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.SURVEYOR_ASSET))
        val hero=checkNotNull(HeroIdentity.decode(UUID(0,106).toString(),"1|"+dyes+"Surveyor"))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        for(id in 0 until PrismaAtlas.SURVEYOR_COUNT) {
            val r=PrismaAtlas.surveyor(id)
            val argb=tex.getRGB(r.left,r.top,32,48,null,0,32)
            HeroPixels.tailor(argb,id,hero)
            for(y in 0..47)argb.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,y*32,y*32+32)
        }
        for(y in 0 until BlightSheet.HEIGHT)BlightSheet.pixels.copyInto(page,
            (y+BlightSheet.Y)*TrailSheet.WIDTH+BlightSheet.X,y*BlightSheet.WIDTH,(y+1)*BlightSheet.WIDTH)
        TrailSheet.rgba(page)
        return page
    }

    private fun sprite(page:IntArray,p:TrailPose,left:Boolean,worn:Int,foundry:Boolean):IntArray {
        val b=LumenQuadBatch(64,64)
        b.artReady=foundry
        val x=span/2f
        val y=foot-22f
        b.surveyor(0,x,y,32f,left,p)
        val state=RootsPanel(0,IntArray(28).apply { this[7]=if(p.lastStep<6)0 else 70 },
            IntArray(0),IntArray(0),worn=worn)
        check(!state.outfit(b,x,y,32f,left,0,false,pose=p))
        check(b.dropped==0 && b.criticalDrops==0) { "$p kit $worn needs "+b.attempted+" quads" }
        val art=IntArray(span*lane)
        for(q in 0 until b.count) {
            val k=q*16
            val f=b.floats
            val l=f[k].roundToInt()
            val t=f[k+1].roundToInt()
            val r=f[k+2].roundToInt()
            val end=f[k+3].roundToInt()
            val kind=b.flags[q] and 255
            val u=(minOf(f[k+4],f[k+6])*TrailSheet.WIDTH).roundToInt()
            val v=(f[k+5]*TrailSheet.HEIGHT).roundToInt()
            fun ch(n:Int)=(f[k+n]*255).roundToInt()
            val color=(ch(11) shl 24) or (ch(8) shl 16) or (ch(9) shl 8) or ch(10)
            for(py in t until end)for(px in l until r) {
                val c=when(kind) {
                    LumenQuadBatch.TEX_SURVEYOR -> page[(v+py-t)*TrailSheet.WIDTH+u+if(f[k+4]>f[k+6])r-1-px else px-l]
                    0 -> color
                    else -> error("Unexpected Lastwick texture $kind")
                }
                if(c==0)continue
                check(px in 0 until span && py in 0 until foot) { "$p clip $px,$py kit=$worn" }
                art[py*span+px]=c
            }
        }
        return art
    }

    private fun label(start:Int,y:Int,msg:String,c:Int) {
        for((i,ch) in msg.withIndex())for((r,row) in letters[ch.code-32].withIndex())
            for(j in 0..4)if(row and (16 shr j)!=0)pixels[(y+r)*width+start+6*i+j]=c
    }

    private fun horizon(top:Int,warm:Boolean) {
        val mist=if(warm)0xe2997e else 0x5b759d
        val rim=if(warm)0xeabc85 else 0x82b8ca
        val stars=kotlin.random.Random(if(warm)105 else 106)
        for(x in 0 until width) {
            val ridge=35+(x/7%9-4)*(x/7%9-4)/3+(x/23%4)*2
            val far=29+kotlin.math.abs(x/4%16-8)+(x/9%3)
            val fir=foot-3-(if(x%13<7)x%13 else 13-x%13)*((x/13*13)%7+4)/5
            for(y in 0 until lane) {
                val i=(top+y)*width+x
                var sky=0
                for(k in 0..16 step 8)sky=sky or ((((0x222041 shr k and 255)*(lane-y)+(mist shr k and 255)*y)/lane) shl k)
                pixels[i]=when {
                    y==foot -> if(x%17==0)0x504464 else rim
                    y>foot -> if((x+2*y)%17<3)0x26253d else 0x15182b
                    y>fir -> if(warm)0x37253d else 0x1d2139
                    y>ridge -> if(warm)0x503355 else 0x282941
                    y>far -> if(warm)0x82516a else 0x36385e
                    y in 1..22 && stars.nextInt(170)==0 -> rim
                    else -> sky
                }
            }
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        ImageIO.setUseCache(false)
        pixels.fill(0x14152a)
        val hero=page("01223030")
        val kit=page("20110111")
        val poses=TrailPose.entries.filter { it.lastwick }
        check(poses.map { it.slot }==(222..233).toList())
        label(9,7,"VESPERWAKE    L A S T W I C K",0xffe2ae)
        label(width-70,7,"HOST STUDY",0x99e4d1)
        val captions=listOf("RECOIL","STUMBLE","BUCKLE","CATCH","FOLD","STILL","KNEEL","BRACE","GATHER","RISE","BREATHE","STAND")
        fun item(id:Int)=1 shl (id-1)
        val suit=item(7) or item(22) or item(9) or item(10)
        val display=suit or item(13) or item(6)
        var pairs=0
        for(row in 0..1) {
            val y=23+row*155
            val gold=if(row==1)0xffbc80 else 0xa2d7ef
            for(col in 0..5) {
                val msg=captions[6*row+col]
                label(col*span+span/2-3*msg.length,y+4,msg,gold)
            }
            for(face in 0..1) {
                val top=y+17+face*lane
                horizon(top,row==1)
                for(col in 0..5) {
                    val p=poses[6*row+col]
                    val page=if(face==0)hero else kit
                    val worn=if(face==0)0 else display
                    val art=sprite(page,p,face==1,worn,true)
                    for(k in art.indices)if(art[k]!=0)pixels[(top+k/span)*width+col*span+k%span]=art[k]
                }
            }
        }
        for(p in poses)for(id in listOf(0,1,2,13,14,15,16,23,26,27,28))for(foundry in listOf(true,false)) {
            val worn=if(id==0)0 else suit or item(5) or item(21) or item(25) or item(id) or
                (if(id in listOf(1,13,27))item(6) else 0)
            val east=sprite(kit,p,false,worn,foundry)
            val west=sprite(kit,p,true,worn,foundry)
            for(k in east.indices)check(east[k]==west[k/span*span+span-1-k%span]) { "$p mirror $k kit $worn" }
            val base=TrailSheet.top(p)*TrailSheet.WIDTH+TrailSheet.left(p)
            fun clear(x:Int,y:Int) {
                val color=kit[base+y*TrailSheet.WIDTH+x]
                if(color!=0)check(east[(foot-46+y)*span+span/2-16+x]==color) { "$p kit $worn covers $x,$y" }
            }
            for(y in 10..13)for(x in 16..25)clear(x+p.headX,y+p.headY)
            for(y in 0..8)for(x in 0..5)clear(x+p.lampX,y+p.lampY)
            ++pairs
        }
        label(9,height-14,"EAST    FIELD CLOTHES",0xa2d7ef)
        label(width-184,height-14,"WEST    WIRE SWORD AND SHIELD",0xffbc80)
        val scale=4
        val out=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(out.width*out.height) { pixels[(it/out.width/scale)*width+it%out.width/scale] }
        out.setRGB(0,0,out.width,out.height,rgb,0,out.width)
        check(ImageIO.write(out,"png",File(args.single())))
        println("LASTWICK_HOST_PASS 12 poses, $pairs mirror pairs, clear visors and lamps")
    }
}
