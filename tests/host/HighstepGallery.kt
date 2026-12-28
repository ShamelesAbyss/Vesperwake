// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import com.shamelessabyss.vesperwake.core.SurveyorStride
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Run HighstepGallery with one destination path. Draw the actual dressed
 * Surveyor quads over an illustrated one-tile rise. No game clock or device
 * capture is implied by the eight hand-selected moments. */
internal object HighstepGallery {
    private const val W=112
    private const val H=106
    private const val floorY=67
    private const val width=4*(W+2)+6
    private const val height=2*(H*2+19)+40
    private const val amber=0xffc477
    private const val mint=0x85f0d4
    private const val dusk=0x151526
    private val plate=IntArray(width*height)
    private val letters by lazy {
        File("app/src/main/cpp/eidolith_lumen_font.hpp").readLines().mapNotNull { line ->
            if(!line.trimStart().startsWith("{{0x"))null
            else line.substringAfter("{{").substringBefore("}}").split(',').map { it.trim().removePrefix("0x").toInt(16) }
        }
    }
    private fun label(x:Int,y:Int,s:String,rgb:Int) {
        for((i,c) in s.withIndex())for((r,row) in letters[c.code-32].withIndex())
            for(j in 0..4)if(row and (16 shr j)!=0)plate[(y+r)*width+x+6*i+j]=rgb
    }
    private fun body(look:Int):IntArray {
        val image=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.SURVEYOR_ASSET))
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,109).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,hero)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.rgba(page)
        return page
    }

    private val gear:IntArray by lazy{
        val a=IntArray(1280*512)
        for(v in Regex("0x([0-9a-fA-F]{8})").findAll(File("app/src/main/cpp/arsenal_cells.inc").readText())) {
            val n=v.groupValues[1].toLong(16).toInt()
            a[n ushr 12]=0xff000000.toInt() or (((n ushr 8) and 15)*0x110000) or (((n ushr 4) and 15)*0x1100) or ((n and 15)*17)
        }
        check(a.count{it!=0}>5000)
        a
    }
    private val fen by lazy {
        val file=File("app/src/main/assets/prisma/lanternfen.rgba.gz")
        val rgba=GZIPInputStream(file.inputStream()).use { it.readBytes() }
        check(rgba.size==512*512*4)
        IntArray(512*512) { i ->
            fun byte(k:Int)=rgba[4*i+k].toInt() and 255
            byte(3).shl(24) or byte(0).shl(16) or byte(1).shl(8) or byte(2)
        }
    }

    private var peak=0
    private val weapons=listOf(0,1,2,13,14,15,16,23,26,27,28)
    private fun item(id:Int)=if(id==0)0 else 1 shl(id-1)
    private val mask=weapons.sumOf(::item)

    // Use the actual foreground batch, including the ordinary unarmed pick.
    private fun sprite(hero:IntArray,pose:TrailPose,left:Boolean,worn:Int,foundry:Boolean=true):IntArray {
        val b=LumenQuadBatch(128,64)
        val cy=floorY-22
        b.artReady=foundry
        val y=cy.toFloat()
        val x=W/2f
        b.surveyor(0,x,y,32f,left,pose)
        check(b.dropped==0 && b.count==1)
        val root=RootsPanel(0,IntArray(28).apply{this[7]=70},IntArray(0),IntArray(0),worn=worn)
        val holding=root.outfit(b,x,y,32f,left,0,false,pose=pose)
        check(holding==(worn and mask!=0))
        if(!holding && foundry && !pose.combat) Lanternfen.pick(b,x+(if(left)-pose.handX else pose.handX),
            y+pose.handY,32f,left,false,SurveyorStride.Pose.NEUTRAL,0f,true)
        peak=maxOf(b.count,peak)
        check(b.dropped==0 && b.count<=64){"$pose dropped equipment $worn"}
        val art=IntArray(W*H)
        val f=b.floats
        for(q in 0 until b.count) {
            val k=q*16
            val l=if(left)W-(W-f[k]).roundToInt() else f[k].roundToInt()
            val t=f[k+1].roundToInt()
            val r=if(left)W-(W-f[k+2]).roundToInt() else f[k+2].roundToInt()
            val bottom=f[k+3].roundToInt()
            val kind=b.flags[q] and 255
            val full=if(kind==2)TrailSheet.WIDTH else 512
            val u0=(f[k+4]*full).roundToInt()
            val v0=(f[k+5]*(if(kind==2)TrailSheet.HEIGHT else 512)).roundToInt()
            val u1=(f[k+6]*full).roundToInt()
            if(q==0)check(v0==TrailSheet.top(pose) && minOf(u0,u1)==TrailSheet.left(pose))
            val color=(f[k+11]*255).roundToInt().shl(24) or (f[k+8]*255).roundToInt().shl(16) or
                (f[k+9]*255).roundToInt().shl(8) or (f[k+10]*255).roundToInt()
            for(py in t until bottom)for(px in l until r) {
                val dx=if(u0>u1)r-px-1 else px-l
                val u=minOf(u0,u1)+((dx+.5)*abs(u1-u0)/(r-l)).toInt()
                val v=v0+py-t
                val c=when(kind) {
                    LumenQuadBatch.TEX_SURVEYOR -> hero[v*full+u]
                    LumenQuadBatch.TEX_SCENE -> if(u>=512)gear[v*1280+u-512]
                        else fen[(v0+((py-t+.5)*FenArt.PICK.h/(bottom-t)).toInt())*512+u]
                    0 -> color
                    else -> error("Unexpected texture $kind")
                }
                if(c ushr 24==0)continue
                val rel=if(left) W-1-px else px
                if(q>0 && rel in (W/2+pose.headX)..(W/2+pose.headX+9) &&
                        py in (cy-14+pose.headY)..(cy-11+pose.headY)) {
                    error("$pose visor obscured by $worn, scene atlas $foundry")
                }
                check(py in 0 until floorY && px in 0 until W){"$pose clip at $px,$py, kit $worn"}
                val i=py*W+px
                art[i]=if(art[i]!=0 && (c ushr 24)<255)over(art[i],c) or 0xff000000.toInt() else c
            }
        }
        check((0 until W).any { art[(floorY-1)*W+it]!=0 })
        return art
    }

    private fun over(a:Int,b:Int):Int {
        val alpha=b ushr 24
        if(alpha==255)return b and 0xffffff
        var out=0
        for(k in 0..16 step 8)out=out or ((((a ushr k and 255)*(255-alpha)+(b ushr k and 255)*alpha+127)/255) shl k)
        return out
    }

    private fun mix(a:Int,b:Int,f:Int):Int {
        var rgb=0
        for(k in 0..16 step 8)
            rgb=rgb or ((((a shr k and 255)*(255-f)+(b shr k and 255)*f)/255) shl k)
        return rgb
    }


    private val full=item(21) or item(7) or item(22) or item(9) or item(10) or item(5) or item(25)
    private fun mirrors(body:IntArray,poses:List<TrailPose>):Int {
        val outfits=listOf(0,item(7),item(8) or item(9),item(10) or item(22),item(21) or item(11),
            item(6) or item(24),item(25) or item(6) or item(21),full,full or item(6))
        var count=0
        for(p in poses)for(id in weapons)for(layer in outfits)for(foundry in listOf(true,false)) {
            if(layer and item(6)!=0 && id !in listOf(0,1,13,27)) continue
            val worn=item(id) or layer
            val east=sprite(body,p,false,worn,foundry)
            val west=sprite(body,p,true,worn,foundry)
            for(k in east.indices)check(east[k]==west[k/W*W+(W-1-k%W)]){"$p mirror $k"}
            for(y in p.lampY until p.lampY+9)for(x in p.lampX until p.lampX+6) {
                val c=body[(TrailSheet.top(p)+y)*TrailSheet.WIDTH+TrailSheet.left(p)+x]
                if(c ushr 24==255)check(c==east[(floorY-46+y)*W+W/2-16+x]) { "$p lamp blocked at $x,$y in $worn" }
            }
            count++
        }
        return count
    }

    private fun panel(l:Int,t:Int,pose:TrailPose,west:Boolean,art:IntArray) {
        // Advance the edge under the leading boot. This offset is only
        // illustration spacing. The game still uses the Rust position.
        val edge=W/2+intArrayOf(8,5,1,-2,-6,-9,-13,-16)[pose.highStep]
        val rng=Random(if(west)917 else 635)
        fun put(x:Int,y:Int,c:Int) {
            if(x in 0 until W && y in 0 until H)
                plate[(t+y)*width+l+if(west)W-1-x else x]=c
        }
        val cap=if(west)0xf9ad79 else 0x95e5d9
        val moss=if(west)0x984e57 else 0x308085
        val haze=if(west)0xffb97e else 0x9edfdb
        val sky=if(west)0x3a2853 else 0x1a2250
        for(x in 0 until W)for(y in 0 until H) {
            val dx=(if(west)19 else 91)-x
            val dy=(if(west)16 else 20)-y
            val d=dx*dx+dy*dy
            var c=mix(sky,haze,minOf(255,y*4))
            if(d<512)c=mix(c,haze,(512-d)/6)
            if(d<=56 && (west || (dx+3)*(dx+3)+(dy-2)*(dy-2)>45))
                c=if(west)0xffe0a2 else 0xffefd0
            if(y>12) {
                val ridge=FenArt.RANGE
                val row=(y-13)*ridge.h/(H-13)
                val hill=fen[(ridge.y+row)*512+ridge.x+(x+if(west)126 else 47)%ridge.w]
                if(hill!=0)c=mix(c,hill,140)
            }
            if(y>36) {
                val pines=FenArt.WOOD
                val row=(y-37)*pines.h/(H-37)
                val fir=fen[(pines.y+row)*512+pines.x+(x+if(west)14 else 218)%pines.w]
                if(fir!=0)c=mix(c,fir,156)
                if(y>61)c=mix(c,0x1a1934,minOf(235,(y-61)*7))
            }
            put(x,y,c)
        }
        repeat(23) {
            val x=rng.nextInt(W)
            val y=rng.nextInt(4,26)
            put(x,y,if(it%4==0)0xffe1bc else 0xb0abcf)
            if(it==9 || it==15) {
                put(x-1,y,0xbeb1c9)
                put(x+1,y,0xbeb1c9)
                put(x,y-1,0xbeb1c9)
                put(x,y+1,0xbeb1c9)
            }
        }
        for(x in 0 until W) {
            val u=x-edge
            val ground=if(u<0)floorY+32 else floorY
            for(y in ground until H) {
                val v=y-ground
                val ledge=(u+v/5*11+((v/9)%3)*2+112)%16
                val shade=if(v%5==4 || ledge==0)0x242139 else if(v%5==0)0x493b52 else 0x34304b
                val rock=when {
                    v==0 -> if(rng.nextInt(10)<2)moss else cap
                    v<3 -> if(rng.nextBoolean())moss else mix(moss,0x242039,92)
                    u==0 && v<32 -> if(rng.nextBoolean())0x8c6982 else 0x625477
                    v<9 && rng.nextInt(7)==0 -> 0x644259
                    rng.nextInt(11)==0 -> mix(shade,moss,42)
                    else -> shade
                }
                put(x,y,mix(rock,0x151327,minOf(155,v*4)))
            }
            if((u>34 || u in -40..-12) && rng.nextInt(5)<2) {
                val h=rng.nextInt(2,7)
                for(i in 1..h)put(x-i/3,ground-i,moss)
                put(x-h/3,ground-h,cap)
            }
        }
        for(x in 0..6) {
            val y=rng.nextInt(6,17)
            val vine=mix(moss,0x241e32,26*x)
            for(i in 0..y) {
                if(x%3==0 || i<2)put(edge-1-x,floorY+i,vine)
                if(x%3==0 && i%4==2)put(edge-x+i%3-2,floorY+i,if(i+4>y)cap else moss)
            }
        }
        for(x in edge until W) {
            val center=W/2-16+pose.toe
            val back=W/2-16+pose.heel
            if(x in center-3..center+6 || (pose.heelY==44 && x in back-3..back+6))put(x,floorY,0x241e32)
        }
        for(i in art.indices)if(art[i]!=0) {
            val pixel=(t+i/W)*width+l+i%W
            plate[pixel]=over(plate[pixel],art[i])
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        ImageIO.setUseCache(false)
        val poses=TrailPose.entries.filter { it.highstep }
        check(poses.map { it.highStep }==(0..7).toList())
        val east=body(1)
        val west=body(4)
        val count=mirrors(east,poses)
        val captions=listOf("01   CATCH","02   COMPRESS","03   DRIVE","04   LIFT",
            "05   CREST","06   CARRY","07   PLANT","08   SETTLE")
        plate.fill(dusk)
        label(9,7,"VESPERWAKE   /   HIGHSTEP",0xffedca)
        label(width-9-6*26,7,"HOST POSES / STATIC LEDGE",mint)
        for((i,p) in poses.withIndex()) {
            val x=4+i%4*(W+2)
            val y=20+i/4*(2*H+19)
            for(v in 0..13)for(u in 0 until W)plate[(y+v)*width+x+u]=0x25233e
            label(x+(W-6*captions[i].length)/2,y+4,captions[i],amber)
            panel(x,y+14,p,false,sprite(east,p,false,0))
            panel(x,y+H+16,p,true,sprite(west,p,true,full or item(1) or item(6)))
        }
        label(8,height-13,"EAST   CLOUDPINE SCOUT / PICK",mint)
        val line="WEST   TIDE CATCHER / REED AND SHIELD"
        label(width-7-6*line.length,height-13,line,amber)
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("HIGHSTEP_HOST_PASS $count mirror pairs, peak $peak/64 quads")
    }
}
