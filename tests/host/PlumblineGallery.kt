// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Run PlumblineGallery with the output PNG path from the repository root.
 * Only the 16x16 cells and the inscriptions come from gameplay. The three
 * cutaways are static test scenery and do not disclose any vault location. */
internal object PlumblineGallery {
    private const val span=52
    private const val ledge=22
    private const val pitch=3
    private const val panel=span*pitch
    private const val width=116+panel*4
    private const val height=388
    private const val ink=0x101223
    private const val paper=0xffebcb
    private const val brass=0xefb66f
    private val pixels=IntArray(width*height)
    private val glyphs by lazy {
        File("app/src/main/cpp/eidolith_lumen_font.hpp").readLines().mapNotNull { line ->
            if(!line.trimStart().startsWith("{{0x"))null
            else line.substringAfter("{{").substringBefore("}}").split(',').map { it.trim().removePrefix("0x").toInt(16) }
        }.also { check(it.size>=95) }
    }

    private fun block(x:Int,y:Int,w:Int,h:Int,rgb:Int) {
        check(x>=0 && y>=0 && x+w<=width && y+h<=height)
        for(j in y until y+h)pixels.fill(rgb,j*width+x,j*width+x+w)
    }
    private fun text(mid:Int,y:Int,s:String,rgb:Int,size:Int=1) {
        val start=mid-s.length*3*size
        for((i,c) in s.withIndex())for((r,bits) in glyphs[c.code-32].withIndex())
            for(d in 0..4)if(bits and (16 shr d)!=0)
                block(start+(i*6+d)*size,y+r*size,size,size,rgb)
    }
    private fun mix(a:Int,b:Int,f:Float):Int {
        var rgb=0
        for(k in 0..16 step 8)rgb=rgb or (((a shr k and 255)*(1-f)+(b shr k and 255)*f).roundToInt() shl k)
        return rgb
    }

    // Resolve the actual gradient batch once, at native cell pitch. No
    // texture filtering, halo, line widening or retouching of the glyphs.
    private fun cell(family:Int,depth:Int,b:LumenQuadBatch):IntArray {
        b.clear()
        Drystone(0,0,family,1,depth).draw(b,.5,0.0,8f,16f,16f,0,false)
        check(b.count in 1..Drystone.LIMIT && b.dropped==0 && b.count==b.attempted)
        val art=IntArray(16*16)
        val f=b.floats
        for(q in 0 until b.count) {
            val k=q*16
            fun color(index:Int):Int {
                fun ch(n:Int)=(f[k+index+n]*255).roundToInt()
                check(ch(3)==255)
                return (ch(0) shl 16) or (ch(1) shl 8) or ch(2)
            }
            val top=color(8)
            val bottom=color(12)
            val l=f[k].toInt()
            val r=f[k+2].toInt()
            val t=f[k+1].toInt()
            val end=f[k+3].toInt()
            check(b.flags[q]==0 && l in 0 until r && r<=16 && t in 0 until end && end<=16)
            for(y in t until end) {
                val c=mix(top,bottom,(y-t+.5f)/(end-t))
                art.fill(c,16*y+l,16*y+r)
            }
        }
        return art
    }

    private class Rock(val wall:String,val ore:String,val deep:Int,val face:Int,val glint:Int)
    private val beds=listOf(
        Rock("CHALK","FLINT",0x233040,0x546176,0x97f8d3),
        Rock("FIRED CLAY","COPPER",0x30243c,0x86454a,0xffb469),
        Rock("SHALE","IRON",0x232741,0x504782,0xdfa8ff)
    )

    private fun shaft(left:Int,top:Int,family:Int,column:Int,rock:Rock) {
        fun dot(x:Int,y:Int,rgb:Int)=block(left+x*pitch,top+y*pitch,pitch,pitch,rgb)
        val rng=Random(family*441+column*71)
        val fleck=mix(rock.face,rock.glint,.46f)
        val haze=mix(0x315979,rock.face,.29f)
        for(x in 0 until span) {
            val edge=minOf(x,span-1-x)
            val cap=if(edge<12)(12-edge)/2 else 0
            val fang=cap+abs((x+family*column)%8-4)*2+2
            val wall=rng.nextInt(3)
            for(y in 0 until 28) {
                val distance=abs(x-span/2)
                var c=mix(ink,haze,((32-distance-y/3).coerceAtLeast(0))/34f)
                if(y<fang)c=mix(c,ink,.46f)
                if(y<cap+1 || edge<wall+3)c=ink
                if(y>=ledge) {
                    val crack=(x+(y-ledge)/2+column*3)%9
                    c=when {
                        y==ledge -> mix(rock.face,rock.glint,if(crack==0).08f else .27f)
                        y==ledge+1 -> rock.face
                        crack==0 || y==ledge+4 -> ink
                        else -> mix(rock.deep,rock.face,rng.nextInt(4)/12f)
                    }
                }
                dot(x,y,c)
            }
        }
        // Three profiles. Jointed chalk, gently scalloped clay, and
        // slanted shale with glinting exposed cleavages.
        for(side in 0..1) {
            fun mark(x:Int,y:Int,c:Int)=dot(if(side==0)x else span-1-x,y,c)
            var course=0
            while(course<ledge) {
                val h=minOf(ledge-course,rng.nextInt(3,7))
                val base=rng.nextInt(5,9)+abs(course-10)/2
                for(j in 0 until h) {
                    val lip=base+when(family) {
                        1 -> if(j==0)-1 else 0
                        2 -> minOf(j,h-1-j)
                        else -> h-j
                    }
                    for(x in 0..lip) {
                        val c=when {
                            x==lip || (j==0 && x>lip-3) -> rock.face
                            x<lip-5 || j==h-1 -> ink
                            else -> rock.deep
                        }
                        mark(x,course+j,c)
                    }
                }
                course+=h
            }
            for(i in 0..2) {
                val h=if(i==1)rng.nextInt(4,8) else rng.nextInt(2,4)
                for(j in 0 until h) {
                    val x=8+i*2+if(family==3)j/2 else 0
                    mark(x,ledge-1-j,if(j==h-1)fleck else rock.face)
                    if(j<h-1)mark(x+1,ledge-1-j,rock.deep)
                }
            }
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        ImageIO.setUseCache(false)
        pixels.fill(ink)
        val b=LumenQuadBatch(Drystone.LIMIT)
        val seen=mutableSetOf<List<Int>>()
        val depths=listOf(0,1,5,9)
        val titles=listOf("SURFACE","FIRST CHIP","FIVE MARKS","MEDALLION")
        text(48,15,"VESPERWAKE",paper)
        text(169,11,"PLUMBLINE",brass,2)
        text(width-96,15,"16 X 16 CELLS   /   HOST STUDY",0xacdacc)
        block(10,34,width-20,1,0x70535a)
        for(col in depths.indices) {
            val mid=108+col*panel+panel/2
            val start=mid-(titles[col].length+4)*3
            text(start+6,45,"0"+depths[col],brass)
            text(mid+12,45,titles[col],paper)
        }
        for((r,rock) in beds.withIndex()) {
            val top=63+107*r
            val family=r+1
            block(8,top,96,103,rock.deep)
            text(56,top+46,rock.wall,paper)
            text(56,top+63,rock.ore,rock.glint,2)
            // A brass plumb bob identifies the row, outside every test cell.
            block(55,top,2,24,0x916461)
            for(j in -6..6) {
                val half=6-abs(j)
                block(56-half,top+29+j,1+2*half,1,brass)
                if(half>1)block(57-half,top+29+j,half,1,rock.glint)
            }
            for((col,depth) in depths.withIndex()) {
                val left=108+col*panel
                shaft(left,top,family,col,rock)
                val art=cell(family,depth,b)
                check(seen.add(art.toList())) { "Duplicate glyph in family $family at $depth" }
                for(i in art.indices)if(art[i]!=0)
                    block(left+(span/2-8+i%16)*pitch,top+(ledge-16+i/16)*pitch,pitch,pitch,art[i])
                val label=if(depth==0)"Dig for "+rock.ore.lowercase()
                    else Plumbline.hint(family,depth).substringAfter('/').trim()
                check(label.length*6<=panel-6)
                block(left,top+84,panel,19,0x1a1a30)
                text(left+panel/2,top+90,label,if(col==3)rock.glint else 0xd1ccde)
            }
        }
        val scale=3
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height) { pixels[(it/image.width/scale)*width+it%image.width/scale] }
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("PLUMBLINE_GALLERY_PASS "+seen.size+" distinct cells, peak "+b.peak+"/"+Drystone.LIMIT+" quads")
    }
}
