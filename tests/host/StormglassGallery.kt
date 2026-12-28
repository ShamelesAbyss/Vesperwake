// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Desktop freeze frames of the paid breach on Tiny 142. The gallery
 * uses sampled LEV1, STG1, Yew and Foundry data against illustrated
 * surroundings. From the checkout root pass one output PNG path. */
internal object StormglassGallery {
    private const val W=224
    private const val H=168
    private const val width=W*3+26
    private const val height=H*2+124
    private const val mx=112f
    private const val my=84f
    private const val cy=4.5
    private const val u=32f
    private const val wax=0xffefca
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,115).toString(),"1|01223030Surveyor")))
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
    private val creature by lazy {
        val file=File("app/src/main/cpp/foundry.rgba.z")
        val rgba=InflaterInputStream(file.inputStream()).use { it.readBytes() }
        check(rgba.size==1792*1536*4)
        IntArray(1792*1536) { i ->
            fun ch(k:Int)=rgba[4*i+k].toInt() and 255
            ch(3).shl(24) or ch(0).shl(16) or ch(1).shl(8) or ch(2)
        }
    }
    private fun mix(a:Int,b:Int,t:Int):Int {
        var rgb=0
        for(k in 0..16 step 8)
            rgb=rgb or ((((a shr k and 255)*(255-t)+(b shr k and 255)*t+127)/255) shl k)
        return rgb
    }

    private class Shore(val west:Boolean,val age:Int) {
        val ink=IntArray(W*H)
        val side=if(west)1 else -1
        val cx=if(west)105.25 else 107.75
        val tick=(if(west)1632L else 1732L)+age
        val x=if(west)103.5 else 109.5
        val y=if(west)4.28 else 4.2785
        val hit=age==9
        val target=if(west)6843 else 6789
        val wet=if(west)intArrayOf(791,803) else intArrayOf(802,800)
        val receipt=if(hit)IntArray(28).apply {
            intArrayOf(0x53544731,106-side,5,side,106,target,346,12,wet[0],wet[1]).copyInto(this,13)
        } else IntArray(28)
        val field=run {
            // LEV1 from both visits. Both hunters retain 40 HP. A sky
            // shot made 35 ticks before the low shot is outside the crop.
            val up=intArrayOf(774,if(west)6624 else 7008,when(age){4-> -525;8-> -607;else-> -627},0,-1229,12)
            val low=when(age) {
                4->intArrayOf(774,if(west)6690 else 6942,323,983*side,737,12)
                8->intArrayOf(774,if(west)6755 else 6877,372,983*side,737,12)
                else->intArrayOf()
            }
            val hunter=intArrayOf(if(hit)589843 else 458771,target,346,40)
            val actors=if(west)hunter+intArrayOf(458771,6405,346,40)
                else intArrayOf(393243,7251,410,40)+hunter
            val words=intArrayOf(1279612465,if(hit)1 else 2,0,2,if(hit)6 else 1,
                when(age){4->458754;8->196610;else->131074},0,0)+up+low+actors
            checkNotNull(LeviathanScene.decode(words,words.size,IntArray(28).apply { this[0]=0x574c4431 }))
        }
        fun at(col:Double)=mx+((col-cx)*u).toFloat()
        fun put(x:Int,y:Int,c:Int,a:Int=255) {
            if(x !in 0 until W || y !in 0 until H)return
            val k=y*W+x
            ink[k]=if(a==255)c else mix(ink[k],c,a)
        }
        fun glow(x:Int,y:Int,r:Int,c:Int,a:Int) {
            for(j in -r..r)for(i in -r..r) {
                val k=r*r-i*i-j*j
                if(k>0)put(x+i,y+j,c,a*k/(r*r)*k/(r*r))
            }
        }

        // Native drawWild with Playback, command 8 revision 3. The two
        // banks both break a Bog heron warning, but on opposite LEV slots.
        // These are the captured Foundry rectangles at the exact camera
        // and pitch above, sampled from the packaged texture, not a redraw.
        private fun heron(f:FloatArray,k:Int) {
            val tx=at(target/64.0)
            val ty=113f
            check(f[k]==tx && f[k+1]==ty && f[k+2]==u && f[k+3]==(tick%240).toFloat())
            check(f[k+4]==19f && f[k+5]== -side.toFloat() && f[k+6]==if(hit)0f else 8f)
            check(f[k+15]==3f)
            val l=when { west && hit->144.7f;west->149.5f;hit->45.7f;else->47.3f }
            val start=when { hit->1350;west->1153;else->1096 }
            val w=if(hit)21 else 18
            for(j in 94 until 134)for(i in l.roundToInt() until (l+w*1.6f).roundToInt()) {
                val dx=((i+.5f-l)/1.6f).toInt()
                val dy=((j+.5f-93.8f)/1.6f).toInt()
                val c=creature[(1122-512+dy)*1792+start+if(west && hit)w-1-dx else dx]
                put(i,j,c,c ushr 24)
            }
            if(!hit) {
                fun mark(dx:Float,dy:Float,w:Float,h:Float,c:Int) {
                    for(j in (ty+dy).roundToInt() until (ty+dy+h).roundToInt())
                        for(i in (tx+dx).roundToInt() until (tx+dx+w).roundToInt())put(i,j,c)
                }
                mark(-2.688f,-34.88f,5.376f,9.6f,0x201c36)
                mark(-1.664f,-34.24f,3.328f,8.32f,0xffb551)
                mark(-1.92f,-24f,3.84f,3.456f,0xffecc3)
            }
        }

        private fun raster(b:LumenQuadBatch) {
            check(b.dropped==0)
            val f=b.floats
            for(i in 0 until b.count) {
                val k=i*16
                val tex=b.flags[i] and 255
                if(tex==8) {
                    if(f[k+4]==19f && f[k]==at(target/64.0))heron(f,k)
                    else check(f[k]< -32 || f[k]>W+32)
                    continue
                }
                val l=f[k].roundToInt()
                val t=f[k+1].roundToInt()
                val r=f[k+2].roundToInt()
                val bottom=f[k+3].roundToInt()
                for(j in t until bottom) {
                    val v=(j-t+.5f)/(bottom-t)
                    fun ch(n:Int)=((f[k+n]*(1-v)+f[k+n+4]*v)*255).roundToInt()
                    val rgba=(ch(11) shl 24) or (ch(8) shl 16) or (ch(9) shl 8) or ch(10)
                    for(h in l until r) {
                        val c=if(tex==0)rgba else {
                            check(tex==LumenQuadBatch.TEX_SURVEYOR)
                            val a=(TrailSheet.WIDTH*(f[k+4]+(h-l+.5f)/(r-l)*(f[k+6]-f[k+4]))).toInt()
                            val d=(TrailSheet.HEIGHT*(f[k+5]+v*(f[k+7]-f[k+5]))).toInt()
                            hero[d*TrailSheet.WIDTH+a]
                        }
                        put(h,j,c,c ushr 24)
                    }
                }
            }
        }

        // Violet storm layers, ragged firs and a shoal of copper rushes.
        private fun sky() {
            val rng=Random(142)
            val moon=if(west)131 else 96
            for(i in 0 until H) {
                val sky=if(i<58)mix(0x1a193d,0x9a607d,i*4)
                    else mix(0x945e79,0x191b3f,((i-58)*4).coerceIn(0,255))
                for(j in 0 until W)put(j,i,sky)
            }
            glow(moon,40,54,0xff9d8d,92)
            repeat(60) {
                val x=rng.nextInt(W)
                val y=rng.nextInt(46)
                put(x,y,wax,rng.nextInt(28,147))
            }
            for(dx in -14..14)for(dy in -14..14)if(dx*dx+dy*dy<197)
                put(moon+dx,40+dy,mix(0xffefb9,0xfe9178,(dy+14)*7))
            repeat(24) {
                val x=rng.nextInt(W)
                val y=rng.nextInt(6,52)
                val n=rng.nextInt(9,60)
                for(j in 0 until rng.nextInt(1,6))for(i in j*2..n-j*3)
                    put(x+i,y+j,if(j==0)0x524265 else 0x392d56,if(j==0)94 else 129)
            }
            for(i in 0 until W) {
                val ridge=52+abs((i+21)%77-39)/2+abs((i+13)%16-8)/3
                for(j in ridge..110)put(i,j,mix(0x544167,0x475683,(j-ridge)*4))
            }
            repeat(100) {
                val x=rng.nextInt(W)
                val tall=if(it<60)rng.nextInt(22,46) else rng.nextInt(16,33)
                val c=if(it<60)0x373758 else 0x202441
                val base=if(it<60)95 else 104
                for(j in 0..tall) {
                    val branch=if(j%5<=1)j/10 else j/7
                    for(h in -branch..branch)put(x+h,base-tall+j,c)
                }
            }
            // A faint horizontal mist behind the bank keeps the target clear.
            for(x in 0 until W)for(y in 80..135)
                put(x,y,0x17162e,(123+(y-80)*3).coerceAtMost(255))
            repeat(54) {
                val px=rng.nextInt(W)
                val py=if(px<at(104.0) || px>=at(109.0))100 else 109
                val ht=rng.nextInt(4,26)
                if(abs(px-at(x))<24 || abs(px-at(target/64.0))<29)return@repeat
                val dx=if(it%2==0)1 else -1
                for(i in 0 until ht)put(px+dx*i*i/(ht*5),py-i,if(it%3==0)0x183542 else 0x2b5656)
                if(it%6==0) {
                    val sx=px+dx*ht/5
                    glow(sx,py-ht,9,0xe6964e,94)
                    for(dy in 0..3)put(sx,py-ht+dy,if(dy==0)wax else amber)
                }
            }
            repeat(45) {
                val x=rng.nextInt(W)
                val y=rng.nextInt(99)
                for(j in 0..4)put(x-j/3,y+j,0xc0e4fa,18+j*11)
            }
        }

        private fun land() {
            fun floor(col:Int)=when(col) { 104->7;in 105..108->6;else->5 }
            val cells=IntArray(65) { k ->
                val x=k%13+100
                val d=k/13+4-floor(x)
                when {
                    d<0->0
                    x>=109->3
                    x!=104 && d==0->1
                    else->2
                }
            }
            for(j in 1..4)for(i in 1..11) {
                val tile=cells[j*13+i]
                if(tile==0)continue
                val x=100+i
                val left=at(x.toDouble()).roundToInt()
                val top=100+32*(j-1)
                val mask=PrismaAtlas.mask(cells,13,5,i,j)
                val uv=PrismaAtlas.terrain(PrismaAtlas.terrainId(tile,mask,PrismaAtlas.variant(x,4+j,tile)))
                for(y in 0..31)for(h in 0..31) {
                    val c=stone.getRGB(uv.left+h*24/32,uv.top+y*24/32)
                    val rim=mask and 1==0 && y<2
                    put(left+h,top+y,mix(c,if(rim)0x67bcb6 else 0x130e2a,if(rim)56 else 126))
                }
            }
            val rush=Random(65)
            repeat(28) {
                val onShore=if(west)rush.nextInt(0,41) else rush.nextInt(190,W)
                val height=rush.nextInt(4,15)
                for(j in 0..height) {
                    val px=onShore+side*j*j/(height*3)
                    put(px,99-j,if(j<height-1)0x30706b else 0x61a994)
                    if(j%4==3)put(px+side,99-j,0x1b4a54)
                }
            }
            // Sampled EFL1 columns 104..108, including the paid cut.
            val levels=when {
                !west->intArrayOf(797,798,800,802,803)
                age==4->intArrayOf(786,795,796,811,812)
                else->intArrayOf(790,791,803,804,812)
            }
            if(hit)check(levels[2-side]==wet[0] && levels[2]==wet[1])
            for(i in 0..4) {
                val col=104+i
                val line=(132-u*(levels[i]/1000f)).roundToInt()
                for(x in 0..31)for(y in line until if(col==104)164 else 132) {
                    val k=at(col.toDouble()).roundToInt()+x
                    val v=y-line
                    val ripple=(k+abs((v*7)%13-6))%41
                    val b=mix(0x296280,0x162447,(v*6).coerceAtMost(255))
                    when {
                        v==0->put(k,y,if(ripple<12)0x83c4bc else 0x4997a5,183)
                        v%7==2 && ripple<10 -> put(k,y,0x44879a,120)
                        else->put(k,y,b,83+minOf(86,v*2))
                    }
                }
            }
        }

        fun draw() {
            sky()
            val b=LumenQuadBatch(192,64)
            field.background(b,mx,my,cx,cy,u,x,tick,true)
            check(field.contacts==0 && field.recovery==11-age)
            val subject=checkNotNull(field.patrol(if(west)0 else 1))
            check(subject.x==target/64.0 && subject.y==346/64.0 && subject.hp==40)
            check(subject.state==if(hit)9 else 7)
            raster(b)
            land()

            val mark=Stormglass.read(receipt)
            check((mark!=null)==hit)
            if(mark!=null) {
                b.clear()
                mark.draw(b,mx,my,cx,cy,u,true)
                check(mark.span==2 && mark.rest==12 && b.count==14)
                val f=b.floats
                check(abs(f[2*16+1]-(131-wet[0]*.032f))<.01f)
                check(abs(f[7*16+1]-(131-wet[1]*.032f))<.01f)
                check(f[9*16]==at(target/64.0)-1f)
                check(f[10*16+2]==f[9*16] && f[12*16]==f[9*16+2])
                raster(b)
            }
            // Use live Yew release cels and the Storm fletching that left
            // the quiver. Keep the sky miss outside the illustrated crop.
            b.clear()
            val kit=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0),worn=18)
            val arrow=checkNotNull(Fletching.accepted(1,tick-age,kit.worn,((80*side) shl 16) or 60))
            val pose=checkNotNull(arrow.pose(1,tick,kit.worn,field.recovery))
            check(pose.tilt==1 && arrow.arrow==5 && arrow.weapon==2 && arrow.left==!west)
            val sx=at(x)
            val sy=my+((y-cy)*u).toFloat()
            b.surveyor(0,sx,sy,u,!west,pose)
            check(kit.outfit(b,sx,sy,u,!west,0,false,pose=pose,shot=arrow,release=pose,fieldRecovery=field.recovery))
            raster(b)
            b.clear()
            field.shots(b,mx,my,cx,cy,u,null,true)
            check(b.count==if(hit)0 else 6)
            raster(b)
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        StormglassChecks.verify()
        plate.fill(dusk)
        label(11,10,"VESPERWAKE    /    STORMGLASS",wax)
        val title="DESKTOP STUDY   /   ILLUSTRATED SURROUNDINGS   /   TINY 142"
        label(width-11-6*title.length,10,title,mint)
        val captions=listOf("01   RELEASE A STORM ARROW","02   STRIKE THE FLOODED BED","03   BREAK THE WARNING")
        for(i in 0..2) {
            val x=8+i*(W+5)
            val age=intArrayOf(4,8,9)[i]
            for(v in 26..44)for(h in 0 until W)plate[v*width+x+h]=0x2c2642
            label(x+8,32,captions[i],if(i==2)mint else amber)
            for(row in 0..1) {
                val y=45+row*(H+25)
                val frame=Shore(row==0,age)
                frame.draw()
                for(j in 0 until H)frame.ink.copyInto(plate,(y+j)*width+x,j*W,(j+1)*W)
                label(x+5,y+H+7,if(row==0)"WEST BANK" else "EAST BANK",mint)
                val stamp="TICK "+frame.tick
                label(x+W-4-stamp.length*6,y+H+7,stamp,wax)
            }
        }
        label(12,height-18,"YEW BOW   /   IRON ARROWS   /   5 TO 4",amber)
        val end="BOG HERON   /   40 HP   /   NO DIRECT HIT"
        label(width-11-6*end.length,height-18,end,mint)
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("STORMGLASS_HOST_PASS seed=142 banks=2 ages=4,8,9 ready=12 spent=1 hp=40 contact=0")
    }
}
