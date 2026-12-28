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

/** ShearlightGallery takes one PNG destination. This proof checks the
 * dyed body, worn kit, fingers and cage. The cave tree is a static set.
 * It does not attempt the live receipt, lighting or particle command. */
internal object ShearlightGallery {
    private const val w=110
    private const val h=74
    private const val floor=66
    private const val width=4*w+10
    private const val height=388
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,107).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,hero)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.rgba(page)
        return page
    }

    private val b=LumenQuadBatch(64,64)
    private fun sprite(sheet:IntArray,p:TrailPose,left:Boolean,worn:Int,foundry:Boolean):IntArray {
        b.clear()
        b.artReady=foundry
        val root=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0),worn=worn)
        b.surveyor(0,w/2f,floor-22f,32f,left,p)
        check(!root.outfit(b,w/2f,floor-22f,32f,left,0,false,pose=p))
        check(b.attempted==b.count && b.dropped==0)
        val result=IntArray(w*h)
        val f=b.floats
        for(i in 0 until b.count) {
            val k=i*16
            val kind=b.flags[i] and 255
            check(kind==LumenQuadBatch.TEX_SURVEYOR || kind==0)
            fun ch(j:Int)=(255*f[k+j]).roundToInt()
            val flat=(ch(11) shl 24) or (ch(8) shl 16) or (ch(9) shl 8) or ch(10)
            val l=f[k].roundToInt()
            val t=f[k+1].roundToInt()
            val r=f[k+2].roundToInt()
            val u=(minOf(f[k+4],f[k+6])*TrailSheet.WIDTH).roundToInt()
            val v=(f[k+5]*TrailSheet.HEIGHT).roundToInt()
            for(y in t until f[k+3].roundToInt())for(x in l until r) {
                val dx=if(f[k+4]>f[k+6])r-1-x else x-l
                val c=if(kind==0)flat else sheet[(v+y-t)*TrailSheet.WIDTH+u+dx]
                if(c==0)continue
                check(x in 0 until w && y in 0 until floor) { "$p clip $x,$y in kit $worn" }
                result[y*w+x]=c
            }
        }
        return result
    }

    private fun mix(a:Int,b:Int,f:Int):Int {
        var rgb=0
        for(k in 0..16 step 8)
            rgb=rgb or ((((a shr k and 255)*(255-f)+(b shr k and 255)*f)/255) shl k)
        return rgb
    }

    // A fixed, mirrored cross section. A broad shelf sits just above
    // the far shoulder, leaving the full arc of the gesture unobscured.
    private fun grove(left:Int,top:Int,west:Boolean) {
        val dark=0x151628
        val vein=if(west)0x8f76bc else 0x3a988b
        val flesh=if(west)0xe1a0ba else 0x7beaba
        val fog=if(west)0x926680 else 0x4d7587
        fun dot(x:Int,y:Int,c:Int) {
            val col=if(west)w-1-x else x
            plate[(top+y)*width+left+col]=c
        }
        val rng=Random(107)
        for(x in 0 until w) {
            val tooth=abs((x+7)%13-6)
            val crown=abs((x+3)%35-17)
            for(y in 0 until floor) {
                val light=minOf(245,46+y*3+maxOf(0,28-abs(x-65)))
                val c=when {
                    y<tooth+2 || x<3 -> dark
                    y<tooth*2+crown/3+4 || crown>14 -> 0x252538
                    y>54-crown/2 -> mix(dark,fog,52)
                    else -> mix(dark,fog,light)
                }
                dot(x,y,c)
            }
            for(y in floor until h)dot(x,y,when {
                y==floor -> if(x%11==0)dark else mix(flesh,vein,180)
                y==floor+1 -> mix(vein,dark,160)
                (x+y/3)%9==0 || y==floor+4 -> dark
                else -> mix(dark,vein,rng.nextInt(19,48))
            })
        }
        for(i in 0..28)dot(rng.nextInt(5,43),rng.nextInt(11,56),mix(fog,vein,109))
        for(y in 0 until floor) {
            val root=abs(y-29)/9+if(y>54)y-54 else 0
            val l=88-root
            for(x in l until w) {
                val grain=(x+y/7+abs(y-34)/6)%9
                dot(x,y,when {
                    x==l -> 0x867083
                    grain<2 || x>104 -> dark
                    grain in 3..4 -> 0x503552
                    else -> 0x352943
                })
            }
        }
        // Mineral striations along the trunk and the narrow gills of
        // the old brackets. No glow is painted over the production cel.
        for(x in 68..94) {
            val rise=(88-x)*(88-x)/92
            for(y in 15+rise..24)dot(x,y,when {
                y==15+rise || y==22 -> flesh
                y>22 && x%3==0 -> vein
                y>22 -> mix(vein,dark,150)
                y<19+rise -> vein
                else -> mix(vein,dark,97)
            })
            if(x%7==0)for(y in 25..27+x%4)dot(x,y,if(y==27+x%4)flesh else vein)
        }
        for(i in 0..6) {
            val x=7+i*3
            for(j in 1..rng.nextInt(3,10))dot(x+j/4,floor-j,mix(vein,dark,94))
            dot(x+1,floor-2,vein)
        }
        for(x in 77..90)for(y in 45..47)dot(x,y+abs(85-x)/4,if(y==45)vein else 0x323142)
    }

    @JvmStatic fun main(args:Array<String>) {
        ImageIO.setUseCache(false)
        val east=body(1)
        val west=body(4)
        val cels=TrailPose.entries.filter { it.shear }
        check(cels.map { it.slot }==(234..241).toList())
        fun item(id:Int)=if(id==0)0 else 1 shl (id-1)
        val suit=item(7) or item(9) or item(10) or item(22)
        val full=suit or item(5) or item(21) or item(25)
        var pairs=0
        for(p in cels)for(id in listOf(0,1,2,13,14,15,16,23,26,27,28))for(foundry in listOf(false,true)) {
            val worn=full or item(id) or if(id in listOf(0,1,13,27))item(6) else 0
            val a=sprite(east,p,false,worn,foundry)
            val b=sprite(east,p,true,worn,foundry)
            for(i in a.indices)check(a[i]==b[i/w*w+w-1-i%w]) { "$p mirror $i, kit $worn" }
            val base=TrailSheet.top(p)*TrailSheet.WIDTH+TrailSheet.left(p)
            fun visible(l:Int,t:Int,dx:Int,dy:Int) {
                for(y in t until t+dy)for(x in l until l+dx) {
                    val ref=east[base+y*TrailSheet.WIDTH+x]
                    if(ref!=0)check(a[(floor-46+y)*w+w/2-16+x]==ref) { "$p kit $worn obscures $x,$y" }
                }
            }
            visible(16+p.headX,10+p.headY,10,4)
            visible(p.lampX,p.lampY,6,9)
            if(p.shearStep>=5)visible(24+p.handX,21+p.handY,7,7)
            else visible(27+p.handX,24+p.handY,1,1)
            pairs++
        }
        plate.fill(0x131328)
        label(8,8,"VESPERWAKE    SHEARLIGHT",0xffd699)
        label(width-170,8,"HOST POSES   /   STATIC SET",0xa9e2d0)
        val titles=listOf("REACH","OPEN","PINCH","BEND","PLUCK","CRADLE","KINDLE","LIFT")
        for((i,p) in cels.withIndex()) {
            val left=2+(i%4)*(w+2)
            val top=24+(i/4)*172
            for(j in 0..14)plate.fill(0x26223a,(top+j)*width+left,(top+j)*width+left+w)
            val mid=left+w/2-3*titles[i].length
            label(mid-11,top+4,"0"+(i+1),0xe8ac75)
            label(mid+8,top+4,titles[i],0xffebd0)
            for(facing in 0..1) {
                val y=top+15+facing*h
                val mirrored=facing==1
                grove(left,y,mirrored)
                val art=if(mirrored)sprite(west,p,true,suit or item(13) or item(6),true) else sprite(east,p,false,0,true)
                for(k in art.indices)if(art[k]!=0)plate[(y+k/w)*width+left+k%w]=art[k]
            }
        }
        label(8,height-15,"EAST   FIELD CLOTHES",0x8cd9cc)
        label(width-180,height-15,"WEST   WIRE SWORD AND SHIELD",0xf4b8bd)
        val scale=4
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height) { plate[(it/image.width/scale)*width+it%image.width/scale] }
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("SHEARLIGHT_HOST_PASS 8 poses, $pairs mirrored pairs, peak "+b.peak+"/64, clear visor, lamp and grip")
    }
}
