// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Run SnareGallery with one destination path. Draw the actual dressed
 * Surveyor quads over an illustrated stone terrace. No game clock or device
 * capture is implied by the five hand-selected moments. */
internal object SnareGallery {
    private const val W=128
    private const val H=92
    private const val floorY=74
    private const val width=5*(W+2)+6
    private const val height=H*2+100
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,111).toString(),"1|01223030Surveyor")))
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

    // Check the field pose as well as replacements during a kit change.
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
            if(id==15) {
                val tip=(floorY-22+SnareArt.tipY(p))*W+W/2+SnareArt.tipX(p)
                check(east[tip]==0xfffff6d0.toInt())
            }
            count++
        }
        return count
    }

    private fun panel(l:Int,t:Int,west:Boolean,art:IntArray) {
        val rng=Random(if(west)111 else 17)
        val sun=if(west)0x97d9eb else 0xffbc7a
        val edge=if(west)0x255279 else 0x744452
        val cap=if(west)mint else amber
        val a=if(west)0x13152e else 0x301932
        fun put(x:Int,y:Int,c:Int) {
            if(x in 0 until W && y in 0 until H)plate[(t+y)*width+l+x]=c
        }
        // A distant row of flooded arches and a dry bank under both feet.
        for(x in 0 until W) {
            val dx=x-if(west)107 else 21
            val column=(x+11)%44-22
            val distance=abs(column)
            for(y in 0 until H) {
                val dy=y-25
                val d=dx*dx+dy*dy
                var c=mix(a,sun,minOf(220,4*y))
                if(d<394)c=mix(c,cap,(394-d)/6)
                if(d<=58 && (!west || (dx-3)*(dx-3)+(dy-1)*(dy-1)>54))c=0xffedc5
                val range=FenArt.RANGE
                if(y in 16 until floorY) {
                    val ridge=fen[(range.y+(y-16)*range.h/(floorY-16))*512+range.x+x+if(west)206 else 75]
                    if(ridge!=0)c=mix(c,ridge,165)
                }
                if(y in 36..66) {
                    val arch=58-y
                    if(distance>17 || (y<58 && distance*distance+arch*arch>324))c=mix(c,0x18172f,124)
                    if(y<40 || distance>16 && y in 54..57)c=mix(c,0x13162e,100)
                }
                if(y in 67..73)c=mix(edge,a,minOf(159,abs(dx)+6*(y-67)))
                if(y in 67..73 && abs(dx)<rng.nextInt(2,7))c=mix(c,sun,140)
                if(y>=floorY) {
                    val row=y-floorY
                    c=when {
                        row==0 -> if(x in 49..76)0x20182f else if(rng.nextInt(4)>0)cap else edge
                        row==1 -> edge
                        row%6==0 || (x+row/6*11)%21==0 -> 0x161229
                        row%6==1 -> 0x453047
                        else -> if(rng.nextInt(10)==0)0x37273e else 0x29213b
                    }
                }
                put(x,y,c)
            }
            if(x<16 || x>W-17) {
                val h=rng.nextInt(1,9)
                for(i in 1..h)put(x-i/3,floorY-i,0x192137)
                if(x%3==0)put(x-h/3,floorY-h,cap)
            }
        }
        repeat(18) { put(rng.nextInt(W),rng.nextInt(3,19),if(it%5==0)cap else 0xa892a8) }
        for(k in art.indices)if(art[k]!=0) {
            val index=(t+k/W)*width+l+k%W
            plate[index]=over(plate[index],art[k])
        }
    }

    // Show the real edge at twice the scale. Use one fixed crop around
    // the point and no reorientation. The hook turns along with the grip.
    private fun detail(l:Int,t:Int,p:TrailPose,art:IntArray) {
        val x0=W/2+SnareArt.tipX(p)-19
        val y0=floorY-22+SnareArt.tipY(p)-6
        for(y in 0..39)for(x in 0 until W) {
            val i=(t+y)*width+l+x
            val c=if(x in (W-48)/2 until (W+48)/2)art[(y0+y/2)*W+x0+(x-(W-48)/2)/2] else 0
            plate[i]=if(c!=0)over(0x211c37,c)
                else if(abs(x-W/2) in 29..53 && y==20)0x55415a else 0x211c37
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        ImageIO.setUseCache(false)
        val cuts=TrailPose.entries.filter { it.snare }
        check(cuts.map { it.snareStep }==(0..4).toList())
        val east=body(2)
        val west=body(5)
        val count=mirrors(east,cuts)
        val captions=listOf("01   REACH","02   CATCH","03   LOCK","04   DRAW","05   SETTLE")
        plate.fill(dusk)
        label(9,7,"VESPERWAKE    /    SNARE",0xffedca)
        val title="HOST STUDY   /   HERO AND HOOK"
        label(width-8-title.length*6,7,title,mint)
        for((i,p) in cuts.withIndex()) {
            val x=4+i*(W+2)
            for(v in 20..33)for(u in 0 until W)plate[v*width+x+u]=0x25233e
            label(x+(W-6*captions[i].length)/2,24,captions[i],amber)
            val art=sprite(east,p,false,item(15))
            panel(x,34,false,art)
            panel(x,36+H,true,sprite(west,p,true,full or item(15)))
            detail(x,38+2*H,p,art)
        }
        label(8,height-14,"EAST   STEPPE WEAVER",amber)
        label(width/2-51,height-14,"HOOK DETAIL   2X",0xffedca)
        val line="WEST   RIMEPEAK GUIDE"
        label(width-7-6*line.length,height-14,line,mint)
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("SNARE_HOST_PASS $count mirror pairs, peak $peak/64 quads")
    }
}
