// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO

/** Headless Fieldnotes proof. Supply one output PNG. These are the
 * production crops, backgrounds, highlights and fitted Hero portraits. */
internal object FieldnotesGallery {
    private const val w=TechniqueInk.W
    private const val h=TechniqueInk.H
    private const val strip=TechniqueInk.STRIP
    private const val width=strip*2+36
    private const val height=7*(h+18)+12
    private const val amber=0xffcb7e
    private const val mint=0x85f0d4
    private const val dusk=0x131224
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
        val hero=NightLook.styles[look].applyTo(checkNotNull(HeroIdentity.decode(UUID(0,112).toString(),"1|01223030Surveyor")))
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        image.getRGB(0,0,image.width,image.height,page,0,TrailSheet.WIDTH)
        for(frame in 0 until PrismaAtlas.SURVEYOR_COUNT) {
            val r=PrismaAtlas.surveyor(frame)
            val pixels=image.getRGB(r.left,r.top,32,48,null,0,32)
            HeroPixels.tailor(pixels,frame,hero)
            for(y in 0..47)pixels.copyInto(page,(r.top+y)*TrailSheet.WIDTH+r.left,32*y,32*y+32)
        }
        for(y in 0 until BlightSheet.HEIGHT)BlightSheet.pixels.copyInto(page,
            (y+BlightSheet.Y)*TrailSheet.WIDTH+BlightSheet.X,y*BlightSheet.WIDTH,(y+1)*BlightSheet.WIDTH)
        TrailSheet.bake(page)
        return page
    }


    private val gold=TechniqueInk.paper(true)
    private val plain=TechniqueInk.paper(false)
    private fun compose(art:IntArray,active:Int):IntArray {
        check(art.size==strip*h)
        val result=IntArray(art.size)
        for(i in art.indices) {
            val mark=art[i]
            val bg=if(i%strip/w==active)gold[i] else plain[i]
            if(mark==0)result[i]=if(bg==0)dusk else bg
            else {
                check(mark ushr 24==255)
                val x=i%w
                val y=i/strip
                check(x in 3..w-4 && y in 5..72)
                result[i]=mark
            }
        }
        return result
    }

    @JvmStatic fun main(args:Array<String>) {
        plate.fill(dusk)
        label(15,35,"VESPERWAKE    /    FIELDNOTES",0xffedca)
        label(15,52,"HOST STUDY   /   ALL TWELVE TECHNIQUES",mint)
        label(15,69,"SIX FITTED HEROES   /   THREE MOMENTS",amber)
        val items=(1..KIT_LAST).filter { Fieldnotes.forItem(it)!=null }
        check(items.size==12)
        var count=0
        for(look in NightLook.styles.indices) {
            val page=body(look)
            for((j,item) in items.withIndex()) {
                val note=checkNotNull(Fieldnotes.forItem(item))
                val art=TechniqueInk.figures(page,item,note.frames)
                val cels=HashSet<Int>()
                val variants=HashSet<Int>()
                for(active in 0..2) {
                    val picture=compose(art,active)
                    variants.add(picture.contentHashCode())
                    val cel=IntArray(w*h) { art[it/w*strip+it%w+w*active] }
                    check(cel.count { it!=0 }>350)
                    cels.add(cel.contentHashCode())
                    count++
                    if(look!=j%NightLook.styles.size || active!=j%3)continue
                    val x=if(j==items.lastIndex)(width-strip)/2 else 12+(j+1)%2*(strip+12)
                    val y=6+(j+1)/2*(h+18)
                    label(x+2,y+3,note.name.uppercase(),if(j%2==0)amber else mint)
                    for(r in 0 until h)picture.copyInto(plate,(y+14+r)*width+x,r*strip,r*strip+strip)
                }
                check(variants.size==3 && cels.size==3) { "Indistinct moments for ${note.name}" }
            }
        }
        val scale=2
        val image=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val rgb=IntArray(image.width*image.height){plate[(it/image.width/scale)*width+it%image.width/scale]}
        image.setRGB(0,0,image.width,image.height,rgb,0,image.width)
        check(ImageIO.write(image,"png",File(args.single())))
        println("FIELDNOTES_HOST_PASS items="+items.size+" looks="+NightLook.styles.size+" moments="+count)
    }
}
