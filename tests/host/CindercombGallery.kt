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

/** Host study of the east pocket in Tiny 142, seated at (47,16).
 * Production CMB1, pick, lamp and fitted Hero. Rock faces and light are
 * illustrated here. Run CindercombGallery from the root with a PNG path. */
internal object CindercombGallery {
    private const val W=160
    private const val H=144
    private const val width=4*W+35
    private const val height=H+90
    private const val mint=0x8de1d6
    private const val wax=0xffedc2
    private const val amber=0xffb461
    private val plate=IntArray(width*height) { 0x141226 }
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
    private val hero by lazy {
        val image=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.SURVEYOR_ASSET))
        val look=NightLook.styles[3].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,113).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,look)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.bake(page)
        page
    }
    private val fen by lazy {
        val rgba=GZIPInputStream(File("app/src/main/assets/prisma/lanternfen.rgba.gz").inputStream()).use { it.readBytes() }
        check(rgba.size==512*512*4)
        IntArray(512*512) { i ->
            fun byte(k:Int)=rgba[4*i+k].toInt() and 255
            byte(3).shl(24) or byte(0).shl(16) or byte(1).shl(8) or byte(2)
        }
    }
    private fun mix(a:Int,b:Int,f:Int):Int {
        var rgb=0
        for(k in 0..16 step 8)
            rgb=rgb or ((((a shr k and 255)*(255-f)+(b shr k and 255)*f)/255) shl k)
        return rgb
    }
    private val rock=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.TERRAIN_ASSET))
    private class Pocket(val stage:Int) {
        val lit=stage>=3
        val pixels=IntArray(H*W)
        fun paint(x:Int,y:Int,c:Int,a:Int=255) {
            if(x !in 0 until W || y !in 0 until H)return
            val i=y*W+x
            pixels[i]=if(a==255)c else mix(pixels[i],c,a)
        }
        fun glow(x:Int,y:Int,r:Int,c:Int,a:Int) {
            for(j in -r..r)for(i in -r..r) {
                val k=r*r-j*j-i*i
                if(k>0)paint(x+i,y+j,c,a*k/(r*r)*k/(r*r))
            }
        }
        fun rocks() {
            val rand=Random(142)
            // A low fault recedes behind the working ledge.
            for(y in 0 until H)for(x in 0 until W) {
                val beam=abs(x+y/3-48)
                val stratum=(y+90-x/4+x*x/640)%17
                val seam=if(stratum<2)0x40334c else if(stratum<5)0x312844 else 0x201934
                paint(x,y,mix(seam,0x122a45,(165-y).coerceIn(0,180)))
                if(beam<9+y/9 || beam in 30..32)paint(x,y,0x6eb4c7,59-y/3)
            }
            repeat(60) {
                val px=rand.nextInt(W)
                val top=it%2==0
                val h=rand.nextInt(8,40)
                val radius=rand.nextInt(2,11)
                for(dx in -radius..radius)for(i in 0..h-abs(dx)*h/radius) {
                    val c=if(dx<0)0x101329 else 0x2d2c46
                    paint(px+dx,if(top)16+i else 112-i,c,if(it<20)78 else 160)
                }
            }
            // Rust worldTile x=42..50, y=12..19. Only the rear iron at
            // (47,16) changes after opening both mouth cells.
            val rows=listOf("033333222","033333334","000033334","000003443",
                "000004333","333333333","433333333","333333333")
            val cells=IntArray(72) { rows[it/9][it%9]-'0' }
            cells[4*9+5]=if(lit)4 else if(stage==1)3 else 0
            for(j in 1..5)for(i in 1..6) {
                val tile=PrismaAtlas.renderMaterial(cells,9,8,i,j)
                if(tile==0)continue
                val mask=PrismaAtlas.mask(cells,9,8,i,j)
                val src=PrismaAtlas.terrain(PrismaAtlas.terrainId(tile,mask,PrismaAtlas.variant(42+i,12+j,tile)))
                val ox=(i-1)*32-16
                val oy=(j-1)*32-16
                val iron=i in 4..5 && j>=3
                for(dy in 0..31)for(dx in 0..31) {
                    val raw=rock.getRGB(src.left+dx*24/32,src.top+dy*24/32)
                    val rim=dy<3 && mask and 1==0 || dx<3 && mask and 8==0
                    val c=if(iron)0x4d4562 else 0x25213d
                    paint(ox+dx,oy+dy,if(tile==4)raw else mix(raw,if(rim)0x716595 else c,if(rim)170 else 128))
                }
                val fleck=Random(j*9+i)
                if(iron && tile!=4)repeat(11) {
                    val x=ox+fleck.nextInt(3,27)
                    val y=oy+fleck.nextInt(5,30)
                    for(jj in 0..2)for(ii in 0..3-jj) {
                        paint(x+ii+jj,y-jj,if(jj==0)0x1d1633 else if(jj==1)0x75618a else 0xb4a5bc)
                    }
                }
            }
            // Dangling copper seams, cool points of light and a worn step.
            for(x in 2..76) {
                if(rand.nextInt(5)!=1)continue
                val h=rand.nextInt(3,28)
                for(y in 0..h) {
                    val dx=x+y/8
                    paint(dx,16+y,0x362740)
                    if(y%6==3)paint(dx-1,16+y,0x8c585a)
                }
                paint(x+h/8,16+h,if(h%3==0)amber else 0x4c957f)
            }
            repeat(35) {
                val x=rand.nextInt(108)
                val y=rand.nextInt(20,110)
                paint(x,y,if(it%4==0)amber else mint,rand.nextInt(42,137))
            }
            glow(51,95,39,0xff9c36,66)
            if(lit) {
                glow(126,94,91,0xf34022,85)
                glow(126,94,40,0xffbe52,90)
            }
        }
        fun raster(b:LumenQuadBatch) {
            val f=b.floats
            for(i in 0 until b.count) {
                val k=i*16
                val l=f[k].roundToInt()
                val t=f[k+1].roundToInt()
                val r=f[k+2].roundToInt()
                val bottom=f[k+3].roundToInt()
                val tex=b.flags[i] and 255
                val sheet=tex==LumenQuadBatch.TEX_SURVEYOR
                val sw=if(sheet)TrailSheet.WIDTH else 512
                val sh=if(sheet)TrailSheet.HEIGHT else 512
                for(py in t until bottom) {
                    val v=(py-t+.5f)/(bottom-t)
                    fun ch(n:Int)=((f[k+n]*(1-v)+f[k+n+4]*v)*255).roundToInt()
                    val rgba=(ch(11) shl 24) or (ch(8) shl 16) or (ch(9) shl 8) or ch(10)
                    for(px in l until r) {
                        val color=if(tex==0)rgba else {
                            check(sheet || tex==LumenQuadBatch.TEX_SCENE)
                            val x=(sw*(f[k+4]+(px-l+.5f)/(r-l)*(f[k+6]-f[k+4]))).toInt()
                            val y=(sh*(f[k+5]+v*(f[k+7]-f[k+5]))).toInt()
                            if(sheet)hero[y*sw+x] else fen[y*sw+x]
                        }
                        paint(px,py,color,color ushr 24)
                    }
                }
            }
        }
        fun draw() {
            rocks()
            val b=LumenQuadBatch(36,4)
            if(lit) {
                val tx=128f; val ty=96f; val u=32f
                b.rect(tx-u*.22f,ty-u*.28f,tx+u*.22f,ty+u*.28f,0xff3a2e4d.toInt())
                b.rect(tx-u*.14f,ty-u*.18f,tx+u*.14f,ty+u*.18f,0xffffdfa0.toInt())
                b.pixelDisc(tx,ty,u*.52f,0x33ffd88c)
            }
            val phase=when(stage) { 1->12; 2->53; 3->41; else->26 }
            val signal=checkNotNull(Cindercomb.read(IntArray(28).apply {
                this[0]=0x43484e31;this[7]=phase
                intArrayOf(0x434d4231,47,16,1,stage).copyInto(this,10)
            }))
            val before=b.count
            signal.draw(b,W/2f,H/2f,46.0,15.75,32f,true)
            check(b.count==before+Cindercomb.BUDGET)
            val pose=when(stage) {
                1->TrailPose.REST
                2->TrailPose.GLANCE
                3->TrailPose.LISTEN
                else->TrailPose.INHALE
            }
            b.surveyor(0,64f,90f,32f,false,pose)
            if(stage==1)Lanternfen.pick(b,64f+pose.handX,90f+pose.handY,32f,false,false,SurveyorStride.Pose.NEUTRAL,0f,true)
            check(b.dropped==0)
            raster(b)
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        CindercombChecks.verify()
        label(12,9,"VESPERWAKE   /   CINDERCOMB",wax)
        val title="HOST STUDY   /   ILLUSTRATED TERRAIN   /   TINY 142"
        label(width-11-6*title.length,9,title,mint)
        val captions=listOf("01   CUT THE SEAM","02   SET ONE LUMEN","03   EMBER MITES","04   FORGE AT THE LIP")
        val notes=listOf("Take the rear iron.","Leave the cap intact.","Keep the throat dry.","Bench   /   12 arrows")
        for(i in 0..3) {
            val shot=Pocket(i+1)
            shot.draw()
            val x=10+i*(W+5)
            for(v in 24..41)for(h in 0 until W)plate[v*width+x+h]=0x29213b
            label(x+7,30,captions[i],if(i<2)mint else amber)
            for(y in 0 until H)shot.pixels.copyInto(plate,(y+42)*width+x,y*W,(y+1)*W)
            label(x+7,H+51,notes[i],wax)
        }
        label(12,H+72,"ATLAS   /   EAST WALL   /   IRON POCKET AT 47, 16",amber)
        val end="KEEP BOTH SUPPORTS   /   46, 17   +   47, 17"
        label(width-11-end.length*6,H+72,end,mint)
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("CINDERCOMB_HOST_PASS stages=4 directions=2 phase=240 motion=2 budget=24 partial=0")
    }
}
