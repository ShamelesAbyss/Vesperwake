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

/** Desktop pose study using synthetic accepted and ordinary passes.
 * Use the project root. Supply the 1792x512 RGBA scene header dumped
 * by tests/eidolith_bridle.cpp and an output PNG path. */
internal object CourserGallery {
    private const val W=136
    private const val H=104
    private const val width=W*5+20
    private const val height=H*2+107
    private const val floor=88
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,119).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,hero)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.bake(page)
        return page
    }


    private val hero by lazy { body(3) }
    private fun mix(a:Int,b:Int,f:Int):Int {
        var rgb=0
        for(k in 0..16 step 8)
            rgb=rgb or ((((a shr k and 255)*(255-f)+(b shr k and 255)*f)/255) shl k)
        return rgb
    }
    private lateinit var page:IntArray
    private const val armor=1 or (15 shl 6)
    private var peak=0

    private fun texture(b:LumenQuadBatch,q:Int,px:Int,py:Int):Int {
        val k=q*16
        val f=b.floats
        val h=(px+.5f-f[k])/(f[k+2]-f[k])
        val v=(py+.5f-f[k+1])/(f[k+3]-f[k+1])
        if(h<0f || h>=1f || v<0f || v>=1f)return 0
        val sheet=(b.flags[q] and 255)==LumenQuadBatch.TEX_SURVEYOR
        val x=((if(sheet)TrailSheet.WIDTH else 512)*(f[k+4]+h*(f[k+6]-f[k+4]))).toInt()
        val y=((if(sheet)TrailSheet.HEIGHT else 512)*(f[k+5]+v*(f[k+7]-f[k+5]))).toInt()
        return if(sheet)hero[y*TrailSheet.WIDTH+x] else page[y*1792+x]
    }

    private fun ride(step:Int,left:Boolean,broken:Boolean,worn:Int,saddle:Int):LumenQuadBatch {
        val sign=if(left)-1 else 1
        val rest=10-2*step
        val code=sign*((if(broken)1000 else 1020)+rest)
        val kit=RootsPanel(0,IntArray(28).apply{this[7]=70},IntArray(0),IntArray(0),
            worn=worn,riding=true,hasStag=true,castX=code)
        val pass=Courser.read(kit,rest,true)
        check(pass==code && Courser.broke(pass)==broken)
        check(Courser.read(kit,rest,false)==0 && Courser.read(kit,rest-1,true)==0)
        val pose=Courser.pose(pass)
        check(pose==TrailPose.entries[TrailPose.COURSER_0.ordinal+step])
        val b=LumenQuadBatch(96,64)
        val x=W/2f-sign*6
        val y=Bridle.riderY(floor.toFloat(),u,saddle)
        check(BridleArt.draw(b,x,floor.toFloat(),u,left,saddle))
        val rider=b.count
        b.surveyor(0,x,y,u,left,pose)
        check(kit.outfit(b,x,y,u,left,0,false,pose=pose))
        val end=b.count
        if(Courser.broke(pass))Courser.flare(b,pose,x,y,u,left)
        check(b.dropped==0 && b.count-end==if(broken && step<3)12 else 0)
        peak=maxOf(b.count,peak)
        val spear=(rider+1 until end).single {
            b.flags[it] and 255==LumenQuadBatch.TEX_SCENE && b.floats[it*16+2]-b.floats[it*16]>=60
        }
        // Both sheet texels must be solid at the actual palm. No
        // background, stirrup, armor or impact can fill a missed joint.
        val gx=x.toInt()+sign*(11+pose.handX)-(if(left)1 else 0)
        val gy=y.toInt()+pose.handY
        for(dx in -1..1)check((-1..1).any { dy ->
            texture(b,rider,gx+dx,gy+dy) ushr 24==255 && texture(b,spear,gx+dx,gy+dy) ushr 24==255
        }) { "Lost grip at $pose, left=$left" }
        return b
    }

    private fun verify() {
        for(step in 0..4)for(saddle in 4..11)for(left in listOf(true,false))
            for(worn in intArrayOf(1,armor)) {
                val lit=ride(step,left,true,worn,saddle)
                val plain=ride(step,left,false,worn,saddle)
                for(i in 0 until plain.count) {
                    check(lit.flags[i]==plain.flags[i])
                    for(j in 0..15)check(lit.floats[16*i+j]==plain.floats[16*i+j])
                }
            }
    }
    private class Pass(val index:Int,val left:Boolean) {
        val pixels=IntArray(W*H)
        fun paint(x:Int,y:Int,c:Int,a:Int=255) {
            if(x !in 0 until W || y !in 0 until H)return
            val i=y*W+x
            pixels[i]=if(a==255)c else mix(pixels[i],c,a)
        }
        fun terrain() {
            val rand=Random(if(left)119 else 813)
            val dark=if(left)0x1c1d38 else 0x101a30
            val high=if(left)0x573852 else 0x1d3152
            val low=if(left)0xee9374 else 0x6ca599
            val sun=if(left)0xffcf83 else 0xb0fff4
            for(x in 0 until W)for(y in 0 until floor) {
                val a=index*W+x
                val dx=a-(if(left)405 else 267)
                val dy=y-(if(left)27 else 19)
                val d=dx*dx+dy*dy
                val sky=mix(high,low,(y*3).coerceAtMost(231))
                val glint=if(d<169)200 else (97-d/36).coerceIn(0,97)
                paint(x,y,mix(sky,sun,glint))
            }
            repeat(150) {
                val x=rand.nextInt(5*W)-index*W
                val y=rand.nextInt(2,64)
                if(it%6==0)for(j in 0..it%27)paint(x+j,y,sun,37)
                else paint(x,y,wax,rand.nextInt(44,161))
            }
            // Long broken spans beyond the causeway. Dawn through one
            // side, sea mist through the other.
            for(x in 0 until W) {
                val a=index*W+x
                val slope=abs(a%79-39)
                val roof=36+abs(a%134-67)/6
                for(y in roof until floor)if(y<=roof+7 || (slope>29 && y<roof+(slope-29)*4+8))
                    paint(x,y,dark,if(y==roof+2)44 else 79)
                if(a%79 in 3..11)for(y in roof-17..roof)paint(x,y,dark,93)
                if(a%79 in 6..7)for(y in roof-10..roof-5)paint(x,y,amber,143)
                val ridge=68+abs(a%108-54)/4+abs(a%23-11)/3
                for(y in ridge until floor)paint(x,y,dark,172)
            }
            repeat(130) {
                val px=rand.nextInt(W*5)-W*index
                val h=rand.nextInt(4,26)
                for(j in 0 until h) {
                    val radius=(h-j)/6+(j/4)%2
                    for(k in -radius..radius)paint(px+k,floor-j,dark,92)
                }
            }
            for(x in 0 until W) {
                val a=index*W+x
                for(y in floor until H) {
                    val seam=(a+if(y>95)14 else 0)%31
                    val c=when {
                        y==floor -> if(seam==0)dark else if(left)0xe49866 else 0x93c5ad
                        y==floor+1 -> if(left)0x845158 else 0x335c64
                        seam==0 || y==95 -> 0x1a192e
                        (x+y*3)%17==1 -> 0x483b54
                        else -> 0x302742
                    }
                    paint(x,y,c)
                }
                if(a%11==1)for(y in 0..a%9)paint(x+y/3,floor-y-1,if(y==8)amber else dark)
                paint(x,floor,0x180f28,(180-abs(x-W/2)*5).coerceAtLeast(0))
            }
        }
        fun draw(b:LumenQuadBatch) {
            terrain()
            val f=b.floats
            for(i in 0 until b.count) {
                val k=i*16
                val tex=b.flags[i] and 255
                check(tex==0 || tex==2 || tex==4)
                check(f[k]>=0 && f[k+1]>=0 && f[k+2]<=W && f[k+3]<=H)
                for(y in f[k+1].roundToInt() until f[k+3].roundToInt())
                    for(x in f[k].roundToInt() until f[k+2].roundToInt()) {
                        val color=if(tex==0)-1 else texture(b,i,x,y)
                        fun ch(n:Int,shift:Int)=((color ushr shift and 255)*f[k+n]).roundToInt()
                        paint(x,y,(ch(8,16) shl 16) or (ch(9,8) shl 8) or ch(10,0),ch(11,24))
                    }
            }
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
        label(11,9,"VESPERWAKE   /   COURSER",wax)
        val title="DESKTOP POSE STUDY   /   ILLUSTRATED LANDSCAPE"
        label(width-11-6*title.length,9,title,mint)
        val keys=listOf("01   POINT","02   BRACE","03   CHECK","04   DRAW","05   RECOVER")
        for(row in 0..1) {
            val left=row==1
            val y=26+row*(H+34)
            for(v in 0..16)for(h in 0 until 5*W)plate[(v+y)*width+10+h]=0x29213b
            label(17,y+5,if(left)"II   /   WEST   /   OPEN PASS" else "I   /   EAST   /   WARNING BROKEN",if(left)amber else mint)
            val note=if(left)"Reed spear   /   No forked light" else "Reed spear and armor   /   Forked light at the tip"
            label(width-17-note.length*6,y+5,note,wax)
            for(col in 0..4) {
                val x=10+col*W
                val step=if(left)4-col else col
                val shot=Pass(col,left)
                shot.draw(ride(step,left,!left,if(left)1 else armor,4+step))
                for(j in 0 until H)shot.pixels.copyInto(plate,(y+17+j)*width+x,j*W,(j+1)*W)
                val key=keys[step]
                label(x+W/2-key.length*3,y+H+6,key,if(left)amber else mint)
            }
        }
        label(12,height-14,"CROWN STAG   /   FIVE SADDLE POSES",amber)
        val end="FOLLOW THE RIDER   /   EAST >>>   /   <<< WEST"
        label(width-11-end.length*6,height-14,end,mint)
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args[1])))
        println("COURSER_HOST_PASS grips=320 directions=2 cels=5 saddles=8 outcomes=2 peak=$peak")
    }
}
