// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

// Compile against debug as a friend module. Run without arguments to check
// the gallery, or with --write to regenerate it from the production quads.
private fun poses() {
    val east=LumenQuadBatch(48,1)
    val west=LumenQuadBatch(48,1)
    val x=408.5f
    val y=315.125f
    for(u in listOf(16f,24f,36.45f,64f,100f))for(bite in listOf(false,true)) {
        for(t in 0L..239L) {
            east.clear()
            west.clear()
            Glassfin.draw(east,x,y,u,t,1,bite)
            Glassfin.draw(west,x,y,u,t,-1,bite)
            check(east.count==(if(bite)47 else 43) && east.count==west.count)
            for(b in listOf(east,west))check(b.attempted==b.count && b.dropped==0)
            for(i in 0 until east.count) {
                val p=i*16
                val a=east.floats
                val b=west.floats
                check(east.flags[i]==0 && west.flags[i]==0)
                check(a[p]<a[p+2] && a[p]>=x-.5f*u && a[p+2]<=x+1.5f*u)
                check(a[p+1]<a[p+3] && a[p+1]>=y && a[p+3]<=y+u)
                check(abs(a[p]+b[p+2]-x*2)<.001f && abs(a[p+2]+b[p]-x*2)<.001f)
                check(a[p+1]==b[p+1] && a[p+3]==b[p+3])
                for(j in 8..15)check(a[p+j]==b[p+j] && a[p+j] in 0f..1f)
            }
        }
    }
    val tight=LumenQuadBatch(64,16)
    for(ready in listOf(false,true)) {
        val needed=if(ready)47 else 43
        tight.clear()
        tight.holdForLater(49-needed)
        Glassfin.draw(tight,x,y,32f,0L,1,ready)
        check(tight.attempted==0)
        tight.holdForLater(48-needed)
        Glassfin.draw(tight,x,y,32f,0L,1,ready)
        check(tight.count==needed && tight.dropped==0 && !tight.canFitScene(1))
    }
    east.clear()
    for(dir in listOf(-2,0,2))Glassfin.draw(east,x,y,32f,0L,dir,false)
    for(u in listOf(-1f,0f,Float.NaN,Float.POSITIVE_INFINITY))Glassfin.draw(east,x,y,u,0L,1,false)
    Glassfin.draw(east,x,Float.NaN,32f,0L,1,false)
    Glassfin.draw(east,Float.NaN,y,32f,0L,1,false)
    Glassfin.draw(east,x,y,32f,-1L,1,false)
    check(east.attempted==0)
}

// Sample real gradient and alpha at pixel centres on a reference water
// backdrop. Only the two full cells are shown. No HUD, actor or fake hook.
private const val U=48
private const val W=2*U
private const val Z=5
private const val GUTTER=2
private fun crop(side:Int,tick:Long,bite:Boolean):IntArray {
    val b=LumenQuadBatch(47)
    Glassfin.draw(b,if(side==1)U*.5f else U*1.5f,0f,U.toFloat(),tick,side,bite)
    val p=IntArray(W*U) {
        val row=it/W
        val ripple=((it%W+row*2)/11)%5
        val v=(U-row)*25/U+if(ripple==2)3 else 0
        (16 shl 16) or ((32+v) shl 8) or (60+v)
    }
    val a=b.floats
    fun edge(k:Int)=ceil(a[k]-.5f).toInt()
    for(i in 0 until b.count) {
        val o=16*i
        for(y in edge(o+1) until edge(o+3)) {
            val t=(y+.5f-a[o+1])/(a[o+3]-a[o+1])
            fun ink(k:Int)=a[o+8+k]*(1-t)+a[o+12+k]*t
            val alpha=ink(3)
            for(x in edge(o) until edge(o+2)) {
                val k=y*W+x
                fun blend(c:Int,shift:Int)=((p[k] ushr shift and 255)*(1-alpha)+
                    ink(c)*255*alpha).roundToInt() shl shift
                p[k]=blend(0,16) or blend(1,8) or blend(2,0)
            }
        }
    }
    return p
}

fun main(args:Array<String>) {
    poses()
    val image=BufferedImage((3*W+2*GUTTER)*Z,(2*U+GUTTER)*Z,BufferedImage.TYPE_INT_RGB)
    for(row in 0..1)for(col in 0..2) {
        val t=if(row==0)listOf(61L,144L,0L)[col] else listOf(46L,162L,98L)[col]
        val p=crop(if(row==0)1 else -1,t,col==2)
        check(!p.contentEquals(crop(if(row==0)1 else -1,t,col!=2)))
        check(!p.contentEquals(crop(if(row==0)1 else -1,t+8,col==2)))
        for(y in 0 until U*Z)for(x in 0 until W*Z)
            image.setRGB(col*(W+GUTTER)*Z+x,row*(U+GUTTER)*Z+y,p[(y/Z)*W+x/Z])
    }
    val file=File("docs/horizon/glassfin.png")
    if(args.contentEquals(arrayOf("--write")))check(ImageIO.write(image,"png",file))
    val old=ImageIO.read(file)
    check(image.width==old.width && image.height==old.height)
    for(y in 0 until image.height)for(x in 0 until image.width)
        check(image.getRGB(x,y)==old.getRGB(x,y))
    println("Glassfin: 4,800 mirrored poses in bounds, HUD reserve intact, six gallery crops reproduced")
}
