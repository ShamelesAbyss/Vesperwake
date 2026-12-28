// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import com.shamelessabyss.vesperwake.core.SurveyorStride
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Host illustration. Run WellriseGallery from the project root with a PNG path.
 * The silhouettes, waterline and SIL1 cues use seed 38 samples taken during
 * WellriseJourney. The distant cavern, light and water are painted here. */
internal object WellriseGallery {
    private const val W=224
    private const val H=336
    private const val width=3*(W+5)+11
    private const val height=H+89
    private const val amber=0xffcb7e
    private const val mint=0x85f0d4
    private const val dusk=0x131224
    private const val cx=-132.5
    private const val mx=W/2f
    private const val my=H/2f
    private const val u=32f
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,110).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        val r=PrismaAtlas.surveyor(0)
        val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(pixels,0,hero)
        for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        TrailSheet.rgba(page)
        return page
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

    private fun mix(a:Int,b:Int,f:Int):Int {
        var rgb=0
        for(k in 0..16 step 8)
            rgb=rgb or ((((a shr k and 255)*(255-f)+(b shr k and 255)*f)/255) shl k)
        return rgb
    }



    // Rust worldTile, x=-140..-125, y=-13..3, before setting the lamp.
    private val route=listOf(
        "2222223033333333","3333223033333333","3333033033333333","3333033033333333",
        "2222033034343333","2223033033333333","2233000000003322","2330000000000000",
        "3300000000002222","3000000000002222","3000000000002222","3000000000002222",
        "3300000000002222","3333000000022222","3330033300222222","3330033332223333",
        "2222222222223333")
    private val ford=checkNotNull(Fordlight.read(IntArray(28).apply {
        intArrayOf(0x464f5231,-133,0,575,575,0,1,549,587,0,0,0,1).copyInto(this)
    }))
    private val terrain=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.TERRAIN_ASSET))
    private val hero by lazy { body(4) }
    private class Shot(val mode:Int) {
        val rising=mode==3
        val cy=if(rising)-6.25 else -2.5
        val tick=if(rising)1729L else 1699L
        val y=if(rising)-8.722999999999882 else .27700000000012526
        val floor=(my+(1-cy)*u).roundToInt()
        val lamp=floor-112
        val pixels=IntArray(W*H)
        // The return shaft stays fixed at -133 in both orientation probes.
        fun cap(side:Int)=checkNotNull(Chandelier.read(IntArray(28).apply {
            intArrayOf(0x53494c31,-133-2*side,1,5,side,0,0,(tick%240).toInt(),
                1000,1000,3,0,mode,if(rising)20 else 0).copyInto(this)
        })).also { check(it.pan && it.well==mode) }

        fun cues(side:Int,animated:Boolean,space:Int):LumenQuadBatch {
            val b=LumenQuadBatch(space+9,9)
            cap(side).drawWell(b,mx,my,cx,cy,u,y,animated)
            check(b.attempted==b.count && b.dropped==0)
            check(b.count==if(space<Wellrise.BUDGET)0 else 24)
            return b
        }

        fun verify() {
            for(animated in listOf(true,false)) {
                for(side in listOf(-1,1))cues(side,animated,23)
                val a=cues(-1,animated,24)
                val b=cues(1,animated,24)
                for(i in 0 until a.count) {
                    val k=i*16
                    val x=a.floats[k]
                    val r=a.floats[k+2]
                    val t=a.floats[k+1]
                    val bottom=a.floats[k+3]
                    check(t in 0f..H.toFloat() && bottom>t && bottom<=H && x>=0 && r>x && r<=W)
                    check(t==b.floats[k+1] && bottom==b.floats[k+3])
                    if(!rising && i<8) {
                        // Socket corners translate, keeping their drawing order.
                        check(x-b.floats[k]==2*u && r-b.floats[k+2]==2*u)
                        check(abs(x-(mx+u))<=18 && abs(t-lamp)<=18)
                    } else if(i%8 !in 4..7) {
                        // Fin centres mirror across the bore. Tail flicks
                        // and the two edge pixels keep their local order.
                        check(x+b.floats[k+2]==W.toFloat())
                    }
                }
            }
        }
        private fun paint(x:Int,y:Int,c:Int,a:Int=255) {
            if(x !in 0 until W || y !in 0 until H)return
            val i=y*W+x
            pixels[i]=if(a==255)c else mix(pixels[i],c,a)
        }
        private fun raster(b:LumenQuadBatch,start:Int=0) {
            val f=b.floats
            for(i in start until b.count) {
                val k=i*16
                val l=f[k].roundToInt()
                val t=f[k+1].roundToInt()
                val r=f[k+2].roundToInt()
                val bottom=f[k+3].roundToInt()
                val tex=b.flags[i] and 255
                val sheet=tex==LumenQuadBatch.TEX_SURVEYOR
                val sw=if(sheet)TrailSheet.WIDTH else 512
                val sh=if(sheet)TrailSheet.HEIGHT else 512
                fun ch(n:Int)=(f[k+n]*255).roundToInt()
                val rgba=(ch(11) shl 24) or (ch(8) shl 16) or (ch(9) shl 8) or ch(10)
                for(py in t until bottom)for(px in l until r) {
                    val color=if(tex==0)rgba else {
                        check(sheet || tex==LumenQuadBatch.TEX_SCENE)
                        val x=(sw*(f[k+4]+(px-l+.5f)/(r-l)*(f[k+6]-f[k+4]))).toInt()
                        val v=(sh*(f[k+5]+(py-t+.5f)/(bottom-t)*(f[k+7]-f[k+5]))).toInt()
                        if(sheet)hero[v*sw+x] else fen[v*sw+x]
                    }
                    paint(px,py,color,color ushr 24)
                }
            }
        }
        fun foreground() {
            val b=LumenQuadBatch(89,64)
            val cap=cap(-1)
            // Match the front wall pass. The native mural command is
            // checked for admission only, never treated as a flat quad.
            cap.draw(b,mx,my,cx,cy,u,true,cap.mural)
            check(b.count==1 && b.floats[15]==15f)
            cap.drawWell(b,mx,my,cx,cy,u,y,true)
            check(b.count==25 && b.dropped==0)
            raster(b,1)
            // Pin the recovered gold fin on the wading bank. Measure its
            // crown in the final composite, including the Hero and pick.
            val gold=if(mode==2) {
                val k=(1+8+3)*16
                b.floats[k+1].roundToInt()*W+b.floats[k].roundToInt()
            } else -1
            b.clear()
            val kit=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0))
            val pose=if(rising)
                Arcfall.layer(TrailPose.NORMAL,kit,SurveyorFlight.Pose.RISE,0,-.30,true)
            else ford.layer(TrailPose.REST,cx,y,true,0.0,0.0,0.0,0.0,tick)
            check(if(rising)pose==TrailPose.AIR_LAUNCH else pose.wading)
            val sy=if(rising)my+((y-cy)*u).toFloat() else floor-22f
            b.surveyor(0,mx,sy,u,false,pose)
            if(!rising)ford.wake(b,pose,mx,sy,mx,my,cx,cy,u,false,tick)
            Lanternfen.pick(b,mx+pose.handX,sy+pose.handY,u,false,false,SurveyorStride.Pose.NEUTRAL,0f,true)
            check(b.dropped==0)
            raster(b)
            if(gold>=0)check(pixels[gold] and 0xffffff==0xf6f6cb)
        }

        // Render the native tile IDs through the production atlas so the
        // lamp and paid sill retain their real size, edges and variants.
        private fun rocks() {
            val cells=IntArray(route.size*16) { route[it/16][it%16]-'0' }
            if(mode!=1)cells[10*16+8]=4
            for(j in 1 until route.lastIndex)for(i in 4..10) {
                val tile=PrismaAtlas.renderMaterial(cells,16,route.size,i,j)
                if(tile==0)continue
                val mask=PrismaAtlas.mask(cells,16,route.size,i,j)
                val variant=PrismaAtlas.variant(i-140,j-13,tile)
                val src=PrismaAtlas.terrain(PrismaAtlas.terrainId(tile,mask,variant))
                val px=32*(i-4)
                val py=floor+32*(j-14)
                for(v in 0..31)for(h in 0..31) {
                    val c=terrain.getRGB(src.left+h*24/32,src.top+v*24/32)
                    val side=if(h<4 && mask and 8==0 || h>27 && mask and 2==0)1 else 0
                    val edge=v<4 && mask and 1==0 || v>29 && mask and 4==0
                    val tint=if(edge || side==1)0x27445d else 0x120f27
                    paint(px+h,py+v,if(tile==4)c else mix(c,tint,if(edge || side==1)90 else 130))
                }
            }
        }

        private fun gleam(x:Int,y:Int,size:Int,color:Int,amount:Int) {
            val d=size*size
            for(j in -size..size)for(i in -size..size) {
                val k=d-j*j-i*i
                if(k>0)paint(x+i,y+j,color,amount*k/d*k/d)
            }
        }

        fun cave() {
            val seed=Random(384)
            val roof=floor-256
            val pool=floor-18
            // Deep, folded strata in the back wall. Light from the open
            // shaft fans out towards the pool.
            for(x in 0 until W)for(y in 0 until H) {
                val v=y-roof
                val beam=abs(x-112+v/10)
                val seam=(v+256+x/3-(x*x/193))%18
                val bed=if(seam<=1)0x221f43 else if(seam<=5)0x191c39 else 0x141632
                var c=mix(bed,0x263753,(v+68).coerceIn(0,140))
                if(beam<18+v.coerceAtLeast(0)/5)c=mix(c,0x578889,(134-v/2).coerceIn(28,128))
                if(beam<7+v.coerceAtLeast(0)/11)c=mix(c,0x81cebc,(85-v/2).coerceIn(20,110))
                if(beam in 28..33)c=mix(c,0x5f82b0,33)
                if(y>pool-50)c=mix(c,0x296485,((y-pool+50)*4).coerceAtMost(170))
                paint(x,y,c)
            }
            // Columns receding down the cavern, banded with mineral seams.
            repeat(52) {
                val x=seed.nextInt(W)
                val fromRoof=it%2==0
                val len=seed.nextInt(10,55)+(abs(x-112)/2)
                val half=seed.nextInt(2,13)
                val c=if(it%4<2)0x192043 else 0x100f26
                for(dx in -half..half)for(i in 0 until len-abs(dx)*len/(half+1)) {
                    val y=if(fromRoof)roof+i else pool-i
                    paint(x+dx,y,if(dx<0)c else mix(c,0x473452,70),if(it<24)90 else 190)
                }
            }
            for(i in 0..57) {
                val x=seed.nextInt(W)
                val y=roof+seed.nextInt(238)
                paint(x,y,if(i%9==0)amber else mint,if(i%9==0)150 else 77)
                if(i%9==0)gleam(x,y,5,amber,41)
            }
            rocks()
            // Pendant curls follow the exposed lip of the ceiling.
            for(x in 36..205) {
                if(x in 90..132 || seed.nextInt(5)>1)continue
                val len=seed.nextInt(6,48)
                for(i in 0..len) {
                    val p=x+(i/8)%3
                    paint(p,roof+i,0x10505a)
                    if(i%5==2)paint(p-1,roof+i,0x318683)
                    if(i%7==1)paint(p+1,roof+i+1,0x32545a)
                }
                if(len%4==1) {
                    gleam(x,len+roof,6,0x49ceb4,61)
                    paint(x+1,len+roof,0x75ccb0)
                    paint(x+1,len+roof+1,mint)
                }
            }
            // Short shore grasses and the top of a shell bed. The three
            // cells around the boots use the captured FOR1 heights.
            repeat(54) {
                val x=seed.nextInt(W)
                if(x in 78..174)return@repeat
                val tall=seed.nextInt(11,42)
                val dir=if(x<112)1 else -1
                for(i in 0..tall) {
                    val p=x+dir*i*i/(tall*4)
                    val y=floor-i
                    paint(p,y,if(it%2==0)0x29766c else 0x163b56)
                    if(i>9 && i%6==0)paint(p+1,y,0x46a192)
                    if(i==tall && it%6==0) {
                        gleam(p,y,9,amber,50)
                        paint(p,y-1,amber)
                        paint(p,y,0xffecd1)
                        paint(p,y+1,0xe47669)
                    }
                }
            }
            for(x in 0 until W) {
                val h=when(x/32) { 2->549; 3->575; 4->587; else->550 }
                val line=floor-(h*32/1000f).roundToInt()
                val bed=when(x) { in 128..191->floor+32; in 0..31->floor+64; else->floor }
                for(y in line until bed) {
                    val depth=y-line
                    val water=mix(0x317c9b,0x222050,minOf(244,depth*5))
                    val shimmer=(x+((depth*13+7)%29))%34
                    when {
                        depth==0 -> paint(x,y,if(shimmer<17)0x6ccebd else 0x52adbc)
                        depth==1 -> paint(x,y,0x338da9)
                        depth%3==2 && shimmer<8 -> paint(x,y,mix(water,0x96ffff,70),170)
                        else -> paint(x,y,water,176)
                    }
                }
            }
            for(i in 0..30) {
                val x=seed.nextInt(128,192)
                val h=seed.nextInt(0,38)
                if(i%5==0)paint(x,pool+5+h,0x70d9ce,150)
                paint(x-1,pool+6+h,0x8dffda,65)
            }
            if(mode!=1) {
                gleam(144,lamp,101,0xed957f,66)
                gleam(144,lamp,34,0xffda8d,72)
                gleam(112,roof+32,81,0x75dcce,49)
            }
        }

    }

    @JvmStatic fun main(args:Array<String>) {
        plate.fill(dusk)
        label(13,10,"VESPERWAKE    /    WELLRISE",0xffedca)
        val title="HOST STUDY   /   ILLUSTRATED TERRAIN   /   SEED 38"
        label(width-12-title.length*6,10,title,mint)
        val captions=listOf("01   FIND THE SOCKET","02   PLACE ONE LUMEN","03   JUMP FROM THE BANK")
        val notes=listOf("Look for brass above the wash.","Stand on the wet bank.","Steer onto either rim.")
        for(i in 0..2) {
            val shot=Shot(i+1)
            shot.verify()
            shot.cave()
            shot.foreground()
            val x=8+i*(W+5)
            for(v in 25..42)for(h in 0 until W)plate[v*width+x+h]=0x27203d
            label(x+10,31,captions[i],if(i==0)amber else mint)
            for(y in 0 until H)shot.pixels.copyInto(plate,(y+43)*width+x,y*W,(y+1)*W)
            label(x+10,H+52,notes[i],0xffecd1)
        }
        label(15,H+72,"GLASSFIN   /   LAMP AT -132, -3",amber)
        val tick="SHAFT AT -133   /   TICKS 1699 AND 1729"
        label(width-15-6*tick.length,H+72,tick,mint)
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("WELLRISE_HOST_PASS seed=38 phase=19,49 modes=1,2,3 directions=2 motion=2 budget=24 partial=0")
    }
}
