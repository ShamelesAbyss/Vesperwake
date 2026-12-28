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

/** Host plate of the two Tiny 142 lamps using the real scene upload,
 * projection, Surveyor sheet and blackstone. Atmosphere, poses and
 * clock phases are illustrative. Pass the RGBA shelf dumped by
 * tests/eidolith_velvetdeep.cpp and a PNG output path from the root. */
internal object VelvetdeepGallery {
    private const val W=304
    private const val H=400
    private const val width=W*2+26
    private const val height=H+90
    private const val floor=356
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,116).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,hero)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.bake(page)
        return page
    }


    private val hero by lazy { body(4) }
    private val stone=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.TERRAIN_ASSET))
    private fun mix(a:Int,b:Int,f:Int):Int {
        var rgb=0
        for(k in 0..16 step 8)
            rgb=rgb or ((((a shr k and 255)*(255-f)+(b shr k and 255)*f)/255) shl k)
        return rgb
    }
    private lateinit var page:IntArray
    private fun verify() {
        // Protect all equipment crops including their transparent parts.
        val frames=ArsenalFrames.poses
        check(frames.size%7==0 && frames.isNotEmpty())
        for(i in frames.indices step 7) {
            val x=frames[i]
            val y=frames[i+1]
            val r=x+frames[i+2]
            val d=y+frames[i+3]
            check(x>=1720 || r<=828 || d<=64 || y>=104)
            check(x>=1258 || r<=1158 || d<=144 || y>=184)
        }
        fun cast(b:LumenQuadBatch,side:Int,depth:Int=10,z:Int=1,phase:Int=88,on:Boolean=true,
                 animate:Boolean=true,cx:Double= -18.5,unit:Float=32f,species:Int=15) {
            b.clear()
            VelvetdeepArt.draw(b,256f,200f,cx,39.0,unit,-19,44,side,44-depth,z,species,phase,on,animate)
            check(b.dropped==0)
        }
        val n=VelvetdeepArt.LIMIT
        val a=LumenQuadBatch(n)
        val b=LumenQuadBatch(n)
        for(depth in 8..10)for(zone in 1..3)for(phase in 0..239)for(on in listOf(false,true)) {
            cast(a,-1,depth,zone,phase,on,species=1+phase%20)
            cast(b,1,depth,zone,phase,on,species=1+phase%20)
            check(a.count==n && b.count==n)
            val f=a.floats
            val g=b.floats
            for(j in 0 until n) {
                val k=16*j
                check(a.flags[j]==4 && b.flags[j]==4)
                check(abs(f[k]+g[k+2]-512f)<.001 && abs(f[k+2]+g[k]-512f)<.001)
                check(f[k+4]==g[k+6] && f[k+6]==g[k+4])
                check(f[k]<f[k+2] && f[k+1]<f[k+3])
                check(f[k]>=80 && f[k+2]<=272 && f[k+1]>=360-32*depth && f[k+3]<=360)
                for(m in 8..15)check(f[k+m] in 0f..1f && f[k+m]==g[k+m])
                if(j in 3..8) {
                    check(f[k+11]==1f && f[k+15]==1f)
                    if(j<8)check(f[k+3]==f[k+17])
                }
            }
        }
        cast(a,1,animate=false,phase=8)
        cast(b,1,animate=false,phase=157)
        check(a.floats.contentEquals(b.floats))
        cast(b,1,animate=false,on=false)
        check(!a.floats.contentEquals(b.floats))
        cast(a,1,phase=37)
        cast(b,1,phase=97)
        check(!a.floats.contentEquals(b.floats))
        for(bad in listOf(0,2,Int.MIN_VALUE)) { cast(a,bad); check(a.count==0) }
        cast(a,1,depth=7); check(a.count==0)
        cast(a,1,depth=11); check(a.count==0)
        cast(a,1,cx=300.0); check(a.count==0)
        cast(a,1,cx=Double.NaN); check(a.count==0)
        cast(a,1,unit=Float.NaN); check(a.count==0)
        cast(a,1,phase=240); check(a.count==0)
        cast(a,1,species=0); check(a.count==0)
        cast(a,1,z=4); check(a.count==0)
        a.artReady=false
        cast(a,1); check(a.count==0)
        val full=LumenQuadBatch(n+4,5)
        cast(full,1); check(full.count==0 && full.attempted==0)
    }
    private class Cavern(val side:Int) {
        val pixels=IntArray(W*H)
        val cx= -18.5+side*2.5
        val cy=44.0-(floor-H/2)/u
        val active=side>0
        val lamp=W/2-side*112
        val sx=W/2+side*(if(active)16 else 112)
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
            val rand=Random(142+side)
            // A cool, distant karst gallery. The floor and lamp are
            // anchored in the sampled columns. Rock beyond is invented.
            for(y in 0 until floor)for(x in 0 until W) {
                val horizon=abs(y-259)
                val c=mix(0x14203a,0x317383,(159-horizon).coerceIn(0,153))
                val x0=(x+y/3)%141
                val beam=if(x0 in 12..22 || x0 in 29..32 || x0 in 38..54)20 else 0
                paint(x,y,mix(c,0x78dce9,beam))
            }
            for(layer in 0..2)repeat(28) {
                val top=it%2==1
                val radius=rand.nextInt(5,29)
                val h=rand.nextInt(32,184)-layer*10
                val px=rand.nextInt(W)
                val base=if(top)0 else floor-44+22*layer
                for(dx in -radius..radius) {
                    val n=h-abs(dx)*h/radius
                    val c=if(dx<0)0x141833 else if(dx<radius/2)0x212742 else 0x2a3953
                    for(dy in 0 until n) {
                        val x=px+dx
                        val y=if(top)dy else base-dy
                        val value=if((dy+dx/2)%18==1)0x16203c else c
                        paint(x,y,value,45+layer*49)
                    }
                }
            }
            for(i in 0..3)glow(W/2,225+20*i,145-16*i,0x142542,39)
            for(i in 0..15) {
                val x=rand.nextInt(W)
                val h=rand.nextInt(12,107)
                val c=if(i%2==0)0x226073 else 0x49365b
                for(y in 0..h) {
                    val x0=x+abs(y%32-16)/5
                    paint(x0,y,c,139)
                    if(y%15==2)paint(x0-1,y,c)
                }
                paint(x+abs(h%32-16)/5,h,mint,149)
            }
            repeat(100) {
                val x=rand.nextInt(W)
                val y=rand.nextInt(14,floor)
                val c=if(it%4==0)amber else mint
                paint(x,y,c,rand.nextInt(48,180))
                if(it%6==0)glow(x,y,6,c,42)
            }
            for(x in 0 until W) {
                if(rand.nextInt(4)>1)continue
                val h=rand.nextInt(3,17)
                for(d in 0 until h) {
                    val x0=x+d*(x%3-1)/3
                    paint(x0,floor-d-1,if(d==h-1)0x668b9a else 0x14223b)
                }
            }
            for(i in 0..10)for(j in 0..1) {
                val wx=cx.toInt()+i-5
                val cell=PrismaAtlas.terrain(PrismaAtlas.terrainId(3,if(j==0)14 else 15,PrismaAtlas.variant(wx,44+j,3)))
                for(dy in 0..31)for(dx in 0..31) {
                    val raw=stone.getRGB(cell.left+dx*24/32,cell.top+dy*24/32)
                    val rim=j==0 && dy<3
                    paint(32*i+dx-8,floor+32*j+dy,mix(raw,if(rim)0x45858d else 0x231a37,if(rim)146 else 102))
                }
            }
            glow(lamp,floor-16,63,0xdf6835,90)
            glow(lamp,floor-16,29,0xffbc68,92)
            glow(sx,floor-24,39,0x9cffea,35)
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
            rocks()
            val b=LumenQuadBatch(44,4)
            val tx=lamp.toFloat()
            val ty=floor-16f
            b.rect(tx-u*.22f,ty-u*.28f,tx+u*.22f,ty+u*.28f,0xff3a2e4d.toInt())
            b.rect(tx-u*.14f,ty-u*.18f,tx+u*.14f,ty+u*.18f,0xffffdfa0.toInt())
            b.pixelDisc(tx,ty,u*.52f,0x33ffd88c)
            val before=b.count
            val canopy=checkNotNull(Velvetdeep.read(IntArray(28).apply {
                intArrayOf(0x56454c31,-19,44,side,-19+5*side,34,36,-19-side,43,
                    1,15,if(active)4 else 88,if(active)1 else 0).copyInto(this,15)
            }))
            check(canopy.paint(b,LumenQuadBatch(1),0,0,W/2f,H/2f,cx,cy,u,true))
            check(b.count==before+VelvetdeepArt.LIMIT)
            b.surveyor(0,sx.toFloat(),floor-22f,u,active,if(active)TrailPose.LISTEN else TrailPose.GLANCE)
            check(b.dropped==0)
            raster(b)
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        VelvetdeepChecks.verify()
        verify()
        val bytes=File(args[0]).readBytes()
        check(bytes.size==1792*512*4)
        page=IntArray(bytes.size/4) { i ->
            fun byte(k:Int)=bytes[4*i+k].toInt() and 255
            (byte(3) shl 24) or (byte(0) shl 16) or (byte(1) shl 8) or byte(2)
        }
        label(12,9,"VESPERWAKE   /   VELVETDEEP",wax)
        val title="HOST STUDY   /   ILLUSTRATED CAVE   /   TINY 142"
        label(width-11-6*title.length,9,title,mint)
        for(i in 0..1) {
            val shot=Cavern(2*i-1)
            shot.draw()
            val x=10+i*(W+6)
            for(v in 24..41)for(h in 0 until W)plate[v*width+x+h]=0x29213b
            label(x+7,30,if(i==0)"01   WEST   /   BEYOND THE CANOPY" else "02   EAST   /   BENEATH THE BELL",if(i==0)mint else amber)
            for(y in 0 until H)shot.pixels.copyInto(plate,(y+42)*width+x,y*W,(y+1)*W)
            label(x+7,H+51,if(i==0)"Lumen at -18, 43   /   Normal focus" else "Lumen at -20, 43   /   Double focus recovery",wax)
        }
        label(12,H+72,"BELLCAP   /   HOST TREE AT -19, 44",amber)
        val end="SIX DRY COLUMNS   /   TWO LAMP POSITIONS"
        label(width-11-end.length*6,H+72,end,mint)
        val scale=2
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args[1])))
        println("VELVETDEEP_HOST_PASS orientations=2 charge=2 depths=3 zones=3 phases=240 budget=20 vel1=pass")
    }
}
