// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Desktop study with live saddle, dressed Hero and stag quads on
 * illustrated terrain. Run from the root with the RGBA header dumped
 * by tests/eidolith_bridle.cpp and an output PNG path. */
internal object BridleGallery {
    private const val W=148
    private const val H=100
    private const val width=W*4+20
    private const val height=H*4+123
    private const val floor=84
    private const val u=32f
    private const val wax=0xffefca
    private const val amber=0xffc477
    private const val mint=0x85f0d4
    private const val dusk=0x151526
    private val plate=IntArray(width*height){dusk}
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,118).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,hero)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.bake(page)
        return page
    }


    private val hero by lazy { body(4) }
    private fun mix(a:Int,b:Int,f:Int):Int {
        var rgb=0
        for(k in 0..16 step 8)
            rgb=rgb or ((((a shr k and 255)*(255-f)+(b shr k and 255)*f)/255) shl k)
        return rgb
    }
    private lateinit var page:IntArray
    private fun verify() {
        val cuts=ArsenalFrames.poses
        val a=LumenQuadBatch(BridleArt.LIMIT)
        val b=LumenQuadBatch(BridleArt.LIMIT)
        val fingerprints=mutableSetOf<Int>()
        for(i in 0..15) {
            a.clear(); b.clear()
            check(BridleArt.draw(a,64f,64f,u,false,i))
            check(BridleArt.draw(b,64f,64f,u,true,i))
            check(a.count==2 && b.count==2 && a.dropped==0 && b.dropped==0)
            check(BridleArt.seat(i) in 17..23)
            val data=IntArray(96*64)
            for(k in listOf(0,16)) {
                val f=a.floats
                val g=b.floats
                check(a.flags[k/16]==4 && b.flags[k/16]==4)
                check(f[k]==22f && f[k+2]==118f && f[k+1]==2f*k && f[k+3]==2f*k+32)
                check(g[k]==128-f[k+2] && g[k+2]==128-f[k])
                check(f[k+4]==g[k+6] && f[k+6]==g[k+4] && f[k+5]==g[k+5])
                val l=(f[k+4]*512).toInt()
                val t=(f[k+5]*512).toInt()
                check(f[k+6]*512==l+96f && f[k+7]*512==t+32f)
                for(n in cuts.indices step 7) {
                    val x=cuts[n]
                    val y=cuts[n+1]
                    check(l+98<=x || l>=x+cuts[n+2]+2 || t+34<=y || t>=y+cuts[n+3]+2)
                }
                for(y in 0..31)page.copyInto(data,96*(k*2+y),1792*(t+y)+l,1792*(t+y)+l+96)
            }
            val at=(64-BridleArt.seat(i))*96+42
            check(data[at] ushr 24==255 && data[at+4+960]==0xfffff4d7.toInt() &&
                data[at+9-672]==0xfffff4d7.toInt())
            check(data.count { it ushr 24==255 }>950 && fingerprints.add(data.contentHashCode()))
        }
        val full=LumenQuadBatch(5,4)
        check(!BridleArt.draw(full,0f,64f,u,true,0) && full.attempted==0)
        a.clear()
        for(i in listOf(-1,16,Int.MAX_VALUE))check(!BridleArt.draw(a,0f,64f,u,true,i))
        check(!BridleArt.draw(a,0f,Float.NaN,u,true,0) && !BridleArt.draw(a,0f,64f,0f,false,2))
        a.artReady=false
        check(!BridleArt.draw(a,0f,64f,u,true,0) && a.attempted==0)
    }
    private class Ride(val frame:Int) {
        val pixels=IntArray(W*H)
        val band=frame/4
        val offset=(frame%4)*W
        val left=band==0
        fun paint(x:Int,y:Int,c:Int,a:Int=255) {
            if(x !in 0 until W || y !in 0 until H)return
            val i=y*W+x
            pixels[i]=if(a==255)c else mix(pixels[i],c,a)
        }
        fun valley() {
            val upper=listOf(0x324260,0x6a4662,0x423a62,0x1c2244)[band]
            val lower=listOf(0x98a99d,0xefaa76,0xca8b77,0x759fb8)[band]
            val woods=listOf(0x1b364a,0x362045,0x261f43,0x1c2141)[band]
            val sunX=listOf(143,292,444,154)[band]
            val sunY=listOf(26,37,56,18)[band]
            val trees=Random(118+band)
            for(y in 0 until H)for(x in 0 until W) {
                val col=offset+x
                val d=(col-sunX)*(col-sunX)+(y-sunY)*(y-sunY)
                val sky=mix(upper,lower,(4*y).coerceAtMost(255))
                paint(x,y,mix(sky,if(band==3)0xd9fff7 else 0xffdea1,
                    if(d<13*13)221 else (103-d/27).coerceIn(0,103)))
            }
            repeat(120) {
                val x=trees.nextInt(W*4)-offset
                val y=trees.nextInt(2,59)
                if(it%4==0)for(j in 0..it%25)paint(x+j,y,wax,62)
                else paint(x,y,wax,138)
            }
            for(i in 0..2) {
                for(x in 0 until W) {
                    val wx=x+offset+i*331
                    val ridge=40+10*i+abs(wx%97-48)/3+abs(wx%53-26)/3+abs(wx%17-8)/3
                    for(y in ridge until floor)paint(x,y,woods,95+i*28)
                }
                repeat(86) {
                    val x=trees.nextInt(-12,W*4+12)-offset
                    val height=trees.nextInt(4,33)-i
                    val c=if(it%5==0)0x172239 else woods
                    for(j in 0 until height) {
                        val radius=(height-j)/6+(j/3)%2
                        for(v in -radius..radius)paint(x+v,floor-1-j,c,105+i*35)
                    }
                    if(it%7==0)paint(x,floor-height-1,amber,169)
                }
            }
            for(x in 0 until W) {
                val n=(x+offset)*367%13
                for(y in floor until H) {
                    val c=when(y-floor) {
                        0 -> if(n<5)0x99807b else 0xe4a36e
                        1 -> 0x714f5b
                        2,3 -> if(n<6)0x463148 else 0x34283d
                        else -> if((4*n+y/2)%9==0)0x2d2339 else 0x211a30
                    }
                    paint(x,y,c)
                }
                if(n<=2) {
                    val h=2+abs((x+offset)%13-6)
                    for(j in 1..h)paint(x+j/3,floor-j,if(j==h && h>6)amber else woods)
                }
            }
            for(x in -36..36)paint(W/2+x,floor,0x1a1027,160-abs(x)*3)
        }
        // Read pixel centres from production quads. Scene UVs use the
        // 512-unit domain even for the wider combined texture.
        fun raster(b:LumenQuadBatch) {
            val f=b.floats
            for(i in 0 until b.count) {
                val k=i*16
                val type=b.flags[i] and 255
                val sheet=type==LumenQuadBatch.TEX_SURVEYOR
                val sw=if(sheet)TrailSheet.WIDTH else 512
                val sh=if(sheet)TrailSheet.HEIGHT else 512
                val left=f[k].roundToInt()
                val top=f[k+1].roundToInt()
                for(y in top until f[k+3].roundToInt())for(x in left until f[k+2].roundToInt()) {
                    val v=(y+.5f-f[k+1])/(f[k+3]-f[k+1])
                    val h=(x+.5f-f[k])/(f[k+2]-f[k])
                    val argb=if(type==0)-1 else {
                        check(sheet || type==4)
                        val tx=(sw*(f[k+4]+h*(f[k+6]-f[k+4]))).toInt()
                        val ty=(sh*(f[k+5]+v*(f[k+7]-f[k+5]))).toInt()
                        if(sheet)hero[ty*sw+tx] else page[ty*1792+tx]
                    }
                    fun ch(n:Int,shift:Int)=((argb ushr shift and 255)*f[k+n]).roundToInt()
                    paint(x,y,(ch(8,16) shl 16) or (ch(9,8) shl 8) or ch(10,0),ch(11,24))
                }
            }
        }
        fun draw() {
            valley()
            val b=LumenQuadBatch(96,64)
            val x=W/2f+if(left)4f else -4f
            val rise=when(frame){12->8;13->16;14->7;else->0}
            val y=floor-rise.toFloat()
            val pose=TrailPose.entries[TrailPose.BRIDLE_0.ordinal+frame]
            val sy=y-BridleArt.seat(frame)-6f
            check(BridleArt.draw(b,x,y,u,left,frame))
            b.surveyor(0,x,sy,u,left,pose)
            fun item(id:Int)=1 shl (id-1)
            val armour=item(7) or item(8) or item(9) or item(10)
            val worn=if(left)0 else armour or item(2)
            if(worn!=0) {
                val kit=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0),worn=worn)
                kit.outfit(b,x,sy,u,left,0,false,pose=pose)
            }
            check(b.dropped==0 && b.count<=66)
            raster(b)
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        val bytes=File(args[0]).readBytes()
        check(bytes.size==1792*512*4)
        page=IntArray(bytes.size/4) { i ->
            fun byte(k:Int)=bytes[4*i+k].toInt() and 255
            (byte(3) shl 24) or (byte(0) shl 16) or (byte(1) shl 8) or byte(2)
        }
        verify()
        label(11,9,"VESPERWAKE   /   BRIDLE",wax)
        val title="DESKTOP STUDY   /   ILLUSTRATED LANDSCAPE"
        label(width-11-6*title.length,9,title,mint)
        val bands=listOf("I   /   AT REST","II   /   CANTER","III   /   CANTER","IV   /   LEAP")
        val details=listOf("Listen    Lift    Blink    Settle","Gather    Plant    Drive    Extend",
            "Catch    Carry    Push    Fold","Rise    Crest    Descend    Land")
        for(i in 0..15) {
            val row=i/4
            val x=10+(i%4)*W
            val y=24+row*(H+19)
            val shot=Ride(i)
            shot.draw()
            for(j in 0 until H)shot.pixels.copyInto(plate,(y+j+15)*width+x,j*W,(j+1)*W)
            if(i%4==0) {
                for(v in 0..14)for(h in 0 until 4*W)plate[(v+y)*width+x+h]=0x29213b
                label(x+7,y+4,bands[row],amber)
                label(width-16-6*details[row].length,y+4,details[row],wax)
            }
        }
        label(12,height-16,"CROWN STAG   /   SIXTEEN POSES",amber)
        val end="WEST AT REST   /   EAST IN MOTION"
        label(width-11-end.length*6,height-16,end,mint)
        val scale=2
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args[1])))
        println("BRIDLE_HOST_PASS cels=16 directions=2 quads=2 anchors=3 clips=96")
    }
}
