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

/** Host study. Drive the actual travel selector with controlled LEV1
 * headers. The landscape and contact marks are static gallery artwork.
 * Supply a single destination PNG. */
internal object SlipwakeGallery {
    private const val w=62
    private const val h=76
    private const val floor=61
    private const val width=11*w+16
    private const val height=236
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,108).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,hero)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.rgba(page)
        return page
    }

    private val b=LumenQuadBatch(64,64)
    private val wake=LumenQuadBatch(8)
    private val wild=IntArray(28).apply { this[0]=0x574c4431 }
    private fun travel(kit:RootsPanel,age:Int,left:Boolean):LeviathanScene {
        val side=if(left)1 else 2
        val word=(side shl 30) or ((48-age) shl 24) or 2
        val header=intArrayOf(0x4c455631,0,0,0,0,word,0,0)
        val field=checkNotNull(LeviathanScene.decode(header,header.size,wild))
        val base=TrailPose.choose(kit,true,false,true,0,true,field)
        check(base.facesLeft(!left,field)==left)
        check(Slipwake.travel(base,kit,field,true).slipStep==age)
        check(Slipwake.travel(base,kit,field,false)==base)
        return field
    }

    private fun sprite(sheet:IntArray,p:TrailPose,left:Boolean,worn:Int,foundry:Boolean,wet:Boolean=false):IntArray {
        b.clear()
        b.artReady=foundry
        val root=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0),worn=worn)
        val field=travel(root,p.slipStep,left)
        wake.clear()
        Slipwake.dust(wake,p,field,w/2f,floor-22f,32f,wet)
        val streaks=if(field.evading)6 else 0
        val grit=when {
            wet || p.slipStep in listOf(0,10) -> 0
            field.evading -> 2
            else -> 8
        }
        check(wake.count==streaks+grit && wake.dropped==0) { "$p wet=$wet wake=${wake.count}" }
        b.surveyor(0,w/2f,floor-22f,32f,left,p)
        check(!root.outfit(b,w/2f,floor-22f,32f,left,0,false,pose=p))
        check(b.attempted==b.count && b.dropped==0)
        val result=IntArray(w*h)
        for(batch in listOf(wake,b))for(i in 0 until batch.count) {
            val f=batch.floats
            val k=i*16
            val kind=batch.flags[i] and 255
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
                val at=y*w+x
                val under=result[at]
                result[at]=if(under==0 || c ushr 24==255)c else {
                    val a=c ushr 24
                    val remain=(under ushr 24)*(255-a)/255
                    ((a+remain) shl 24) or mix(under,c,255*a/(a+remain))
                }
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

    // Two static viaduct sections, an amber ridge and a flooded quay.
    // Keep the horizon behind the boots and the action over open sky.
    private fun scene(top:Int,wet:Boolean) {
        val rng=Random(if(wet)340 else 108)
        val haze=if(wet)0x457f93 else 0xc08272
        val light=if(wet)mint else amber
        fun dot(x:Int,y:Int,c:Int) { plate[(top+y)*width+x+8]=c }
        for(x in 0 until 11*w) {
            val spire=abs((x+5)%17-8)
            val ridge=abs((x+42)%83-41)
            val high=38+ridge/3+spire/2
            val bank=51+abs(x%87-43)/6
            val rise=rng.nextInt(1,7)
            for(y in 0 until h) {
                val c=when {
                    y<high -> mix(0x202038,haze,38+4*y)
                    y<bank -> mix(dusk,haze,99)
                    y<floor-rise -> mix(dusk,haze,55)
                    y<floor -> 0x231d36
                    y==floor -> mix(light,dusk,65)
                    y==floor+1 -> mix(light,dusk,152)
                    y==floor+2 || y==floor+9 || (x+y/5)%15==0 -> dusk
                    else -> mix(dusk,haze,rng.nextInt(15,57))
                }
                dot(x,y,c)
            }
            if(wet && x%31 in 2..19)dot(x,floor+5+(x/31)%2,mix(haze,mint,30))
        }
        for(i in 0..106) {
            val x=rng.nextInt(3,11*w-1)
            val y=rng.nextInt(2,32)
            dot(x,y,mix(haze,light,80))
            if(wet)for(d in 1..3)dot(x-d/2,y+d,mix(haze,dusk,70))
        }
        for(j in 1..10) {
            val x=j*w
            val topLight=40+(j*17)%9
            for(y in topLight..60)for(i in -2..2)dot(x+i,y,if(i==-2)mix(haze,dusk,120) else dusk)
            for(y in -4..1)for(i in -2..2)dot(x+i,topLight+y,when {
                y==-4 || y==1 || abs(i)==2 -> dusk
                i==0 -> light
                else -> mix(light,haze,180)
            })
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        ImageIO.setUseCache(false)
        val east=body(1)
        val west=body(4)
        val cels=TrailPose.entries.filter { it.slip }
        check(cels.map { it.slot }==(242..252).toList())
        fun item(id:Int)=if(id==0)0 else 1 shl (id-1)
        val suit=item(7) or item(9) or item(10) or item(22)
        val full=suit or item(5) or item(21) or item(25)
        var pairs=0
        for(p in cels)for(wet in listOf(false,true))for(id in listOf(0,1,2,13,14,15,16,23,26,27,28))for(foundry in listOf(false,true)) {
            val worn=full or item(id) or if(id in listOf(0,1,13,27))item(6) else 0
            val a=sprite(east,p,false,worn,foundry,wet)
            val b=sprite(east,p,true,worn,foundry,wet)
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
            visible(27+p.handX,24+p.handY,1,1)
            pairs++
        }
        plate.fill(dusk)
        label(8,7,"VESPERWAKE   /   SLIPWAKE",0xffd699)
        label(width-212,7,"HOST STUDY    /    LEV1 FIXTURES",0x98e9d9)
        val labels=listOf("COIL","DRIVE","PLANT","SKID","RECOVER")
        val splits=listOf(0,2,4,5,9,11)
        for(i in labels.indices) {
            val a=8+w*splits[i]
            val end=8+w*splits[i+1]-1
            for(y in 21..33)plate.fill(if(i%2==0)0x332c46 else 0x25263e,width*y+a,width*y+end)
            label((a+end)/2-labels[i].length*3,24,labels[i],if(i==2)amber else 0xeae2dd)
        }
        scene(47,false)
        scene(139,true)
        for((i,p) in cels.withIndex()) {
            val x=8+w*i
            label(x+w/2-5,37,i.toString().padStart(2,'0'),if(i<=6)mint else amber)
            for(wet in listOf(false,true)) {
                val y=if(wet)139 else 47
                val art=if(wet)sprite(west,p,true,suit or item(1) or item(6),true,true) else sprite(east,p,false,0,true)
                for(k in art.indices)if(art[k]!=0) {
                    val at=(y+k/w)*width+x+k%w
                    plate[at]=mix(plate[at],art[k],art[k] ushr 24)
                }
                fun sole(l:Int,color:Int) {
                    val start=x+w/2-16+if(wet)22-l else l
                    for(j in 3..4)plate.fill(color,width*(y+floor+j)+start,width*(y+floor+j)+start+10)
                }
                if(p.heelY==44)sole(p.heel-3,amber)
                if(p.toeY==44)sole(p.toe-3,mint)
            }
        }
        label(8,126,"EAST    DRY STONE     /     FIELD CLOTHES",amber)
        label(width-271,126,"WEST    WET STONE     /     SPEAR AND SHIELD",mint)
        label(8,221,"GROUND CONTACT",0xffe4ce)
        label(115,221,"REAR BOOT",amber)
        label(194,221,"LEAD BOOT",mint)
        label(width-202,221,"ELEVEN TICKS   /   BOTH FACINGS",0xe5d0ee)
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height) { plate[(it/image.width/scale)*width+it%image.width/scale] }
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("SLIPWAKE_HOST_PASS 11 poses, $pairs mirrored pairs, peak "+b.peak+"/64, clear visor, lamp, grip, travel, dry + wet wake")
    }
}
