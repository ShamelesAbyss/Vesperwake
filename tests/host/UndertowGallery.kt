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

/** Host study of all twelve deep strokes over a painted water column.
 * The body, worn kit and stowed tools come from the gameplay batch.
 * Run UndertowGallery from the project root with one PNG destination. */
internal object UndertowGallery {
    private const val W=84
    private const val H=94
    private const val width=W*6+16
    private const val height=4*H+90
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,114).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,hero)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.bake(page)
        return page
    }

    private var peak=0
    private val weapons=listOf(0,1,2,13,14,15,16,23,26,27,28)
    private fun item(id:Int)=if(id==0)0 else 1 shl(id-1)

    private fun sprite(hero:IntArray,pose:TrailPose,left:Boolean,worn:Int,foundry:Boolean=true):IntArray {
        val b=LumenQuadBatch(128,64)
        val cy=H/2
        b.artReady=foundry
        val y=cy.toFloat()
        val x=W/2f
        b.surveyor(0,x,y,32f,left,pose)
        check(b.dropped==0 && b.count==1)
        val root=RootsPanel(0,IntArray(28).apply{this[7]=70},IntArray(0),IntArray(0),worn=worn)
        val holding=root.outfit(b,x,y,32f,left,0,false,pose=pose)
        check(!holding && pose.swimming)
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
                    0 -> color
                    else -> error("Unexpected texture $kind")
                }
                if(c ushr 24==0)continue
                val rel=if(left) W-1-px else px
                if(q>0 && rel in (W/2+pose.headX)..(W/2+pose.headX+9) &&
                        py in (cy-14+pose.headY)..(cy-11+pose.headY)) {
                    error("$pose visor obscured by $worn, scene atlas $foundry")
                }
                check(py in 0 until H && px in 0 until W){"$pose clip at $px,$py, kit $worn"}
                val i=py*W+px
                art[i]=if(art[i]!=0 && (c ushr 24)<255)over(art[i],c) or 0xff000000.toInt() else c
            }
        }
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
                if(c ushr 24==255)check(c==east[(H/2-24+y)*W+W/2-16+x]) { "$p lamp blocked at $x,$y in $worn" }
            }
            val palmY=24+p.handY
            val palmX=27+p.handX
            val glove=body[(TrailSheet.top(p)+palmY)*TrailSheet.WIDTH+TrailSheet.left(p)+palmX]
            check(glove!=0 && east[(H/2+p.handY)*W+W/2+11+p.handX]==glove) { "$p palm obscured by kit $worn" }
            count++
        }
        return count
    }


    private fun water(top:Int,deep:Boolean) {
        val rand=Random(if(deep) 114 else 159)
        val span=W*6
        val depth=H*2
        fun dot(x:Int,y:Int,c:Int,a:Int=255) {
            if(x !in 0 until span || y !in 0 until depth)return
            val i=(top+y)*width+8+x
            plate[i]=if(a>=255)c else mix(plate[i],c,a)
        }
        // Shafts of daylight break into narrow facets beneath the ripples.
        for(x in 0 until span)for(y in 0 until depth) {
            val band=(x+y*2/5+abs(x%29-15)/4)%W
            val d=if(deep)0x1c3f61 else 0x2c697d
            dot(x,y,mix(d,0x171431,((y+8)*225/depth).coerceAtMost(220)))
            if(band in 17..29 || band in 35..38 || band in 56..81)dot(x,y,0x5adbc7,44-y/5)
            if(band in 20..22 || band in 65..67)dot(x,y,0x9cebd5,39-y/6)
            if(y<10 && !deep) {
                val seam=(x+11*y+abs(x%38-19)/3)%37
                if(seam<10-y/2)dot(x,y,0xb3f6d3,180-y*16)
            }
        }
        // Cut rock and a sparse bed of curling kelp beneath the swimmers.
        for(i in 0 until span) {
            val floor=depth-12+abs(i%62-31)/4+abs(i%34-17)/4
            for(y in floor until depth)dot(i,y,if(y==floor)0x2d6471 else 0x171832)
            if(i%W in 18..66 || rand.nextInt(5)>1)continue
            val h=rand.nextInt(5,52)
            val c=if(rand.nextBoolean())0x26646b else 0x1c384f
            for(z in 0..h) {
                val x=i+abs(10-(z+i)%20)/2
                dot(x,floor-z,c)
                if(z%6==3) {
                    val dir=if(z%12>5)-1 else 1
                    for(j in 1..3)dot(x+j*dir,floor-z-j,c)
                    dot(x+dir,floor-z-2,0x57d8ac,70)
                }
                if(z==h && h%5==0) {
                    dot(x,floor-z-1,amber)
                    dot(x,floor-z,wax)
                    dot(x,floor-z+1,0xca6b50)
                }
            }
        }
        repeat(208) {
            val x=rand.nextInt(span)
            val y=rand.nextInt(depth-4)
            val c=if(it%13==0)amber else 0x9ae1cd
            dot(x,y,c,rand.nextInt(51,180))
            if(it%9==0) {
                dot(x+1,y-1,mint,155)
                dot(x+2,y,c,100)
                dot(x+1,y+1,c,65)
            }
        }
        for(i in 0..5) {
            val x=i*W+W/2
            val y=depth/2
            for(dx in -9..9)dot(x+dx,y,0x85cebc,120-abs(dx)*11)
            dot(x-1,y,wax);dot(x+1,y,wax)
            dot(x,y+1,mint);dot(x,y-1,mint)
        }
    }

    private const val wax=0xffedc3
    @JvmStatic fun main(args:Array<String>) {
        val poses=TrailPose.entries.filter { it.swimming }
        check(poses.size==12)
        val looks=listOf(body(4),body(3),body(2),body(1))
        val checked=(looks+listOf(body(0),body(5))).sumOf { mirrors(it,poses) }
        plate.fill(dusk)
        label(10,10,"VESPERWAKE    /    UNDERTOW",wax)
        val title="HOST STUDY   /   ILLUSTRATED WATER"
        label(width-9-6*title.length,10,title,mint)
        for(i in 0..1) {
            val y=44+i*(2*H+23)
            val action=if(i==0)"01   RISE    /    DRAW, REACH, KICK" else "02   DIVE    /    TUCK, PRESS, PULL"
            label(11,y-14,action,if(i==0)amber else mint)
            val poseRange=if(i==0)"266  -  271" else "272  -  277"
            label(width-11-poseRange.length*6,y-14,poseRange,wax)
            water(y,i==1)
            for(j in 0..5)for(row in 0..1) {
                val p=poses[6*i+j]
                val armour=item(7) or item(8) or item(9) or item(10)
                val worn=if(row==0)0 else armour or item(if(i==0)15 else 2)
                val art=sprite(looks[i*2+row],p,row==1,worn)
                val offset=(if(i==0)1 else -1)*(5-2*j)
                for(k in art.indices) {
                    if(art[k]==0)continue
                    val at=(y+row*H+k/W+offset)*width+8+j*W+k%W
                    plate[at]=over(plate[at],art[k])
                }
            }
        }
        label(11,height-16,"EAST    /    FREE HANDS",mint)
        val foot="WEST    /    HELM, GREAVES AND STOWED KIT"
        label(width-10-foot.length*6,height-16,foot,amber)
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("UNDERTOW_HOST_PASS poses=12 looks=6 mirrored_pairs=$checked motion=strokes peak=$peak/64")
    }
}
