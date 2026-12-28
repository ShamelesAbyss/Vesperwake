// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.roundToInt

/** Fieldnotes uses the same fitted quads as the fight. Rasterize them at
 * 1:1 only on a menu worker. Paper and framing never change actor geometry. */
internal object TechniqueInk {
    const val W=80
    const val H=90
    const val STRIP=W*3

    private const val WIDTH=120
    private const val HEIGHT=96
    private const val X=55f
    private const val Y=53f
    private const val INK=0xff18132b.toInt()
    private const val LEAF=0xfff9bc70.toInt()
    private const val GOLD=0xffffedb3.toInt()
    private const val MINT=0xff93ebd7.toInt()

    fun figures(page:IntArray,item:Int,frames:List<TrailPose>):IntArray {
        require(page.size==TrailSheet.WIDTH*TrailSheet.HEIGHT && frames.size==3 && item in 1..KIT_LAST)
        val kit=RootsPanel(0,IntArray(28).apply { this[7]=70 },IntArray(0),IntArray(0),worn=1 shl (item-1))
        val b=LumenQuadBatch(64)
        val drawings=Array(3) { IntArray(WIDTH*HEIGHT) }
        var l=WIDTH
        var r=0
        var t=HEIGHT
        var bottom=0
        for(i in 0..2) {
            val p=frames[i]
            b.clear()
            // The ordinary fallback outfit needs only the Surveyor and
            // solid quads, including the full two-handed attack cuts.
            val thrust=item==1 && p==TrailPose.FLECHE
            b.artReady=thrust
            b.surveyor(0,X,Y,32f,false,p)
            val hook=item==15 && WingoverArt.fits(p)
            if(p.archery) {
                val arrow=when(item) { 2->3; 23->4; else->5 }
                // The ammunition page demonstrates the basic Yew bow.
                val bow=if(item==5)2 else item
                check(FletchingArt.draw(b,X+11.5f+p.handX,Y+.5f+p.handY,32f,false,p.recoil,bow,arrow,p.tilt))
            } else if(!hook) {
                val wild=if(thrust)IntArray(28).apply { this[0]=0x574c4431 } else null
                kit.outfit(b,X,Y,32f,false,0,false,wild,pose=p,fieldRecovery=if(thrust)10 else 0)
            }
            check(b.dropped==0)
            val art=drawings[i]
            raster(b,page,art)
            if(hook)hookInlay(art,p)
            if(item==16 && p.windrun)maulInlay(art,p)
            for(k in art.indices)if(art[k]!=0) {
                l=minOf(l,k%WIDTH)
                r=maxOf(r,k%WIDTH)
                t=minOf(t,k/WIDTH)
                bottom=maxOf(bottom,k/WIDTH)
            }
        }
        // A single registration for all three cels. Drawing the guide
        // never re-centres a lunge or slides the feet between poses.
        check(l<=r && r-l<=W-7 && bottom-t<=66) { "Fieldnotes $item bounds $l,$t..$r,$bottom" }
        val output=IntArray(STRIP*H)
        val ox=(W-r+l-1)/2
        val oy=72-(bottom-t)
        for(i in 0..2)for(y in t..bottom)drawings[i].copyInto(
            output,(oy+y-t)*STRIP+i*W+ox,y*WIDTH+l,y*WIDTH+r+1)
        return output
    }

    // Canvas has no Foundry texture. Carry the engraved blade from the
    // first halberd lesson along the actual glove-to-blade vector.
    private fun hookInlay(art:IntArray,p:TrailPose) {
        val tx=WingoverArt.tipX(p)
        val ty=WingoverArt.tipY(p)
        val gx=11+p.handX
        val gy=p.handY
        val dx=tx-gx
        val dy=ty-gy
        val length=kotlin.math.sqrt((dx*dx+dy*dy).toDouble())
        val ax=(100*dx/length).roundToInt()
        val ay=(100*dy/length).roundToInt()
        for(y in -20..41)for(x in -15..59) {
            val u=tx-x
            val v=ty-y
            val color=SnareArt.pigment(u*ax+v*ay,u*ay-v*ax)
            if(color==0)continue
            val at=(Y.toInt()+y)*WIDTH+X.toInt()+x
            if(abs(x-gx)>2 || abs(y-gy)>1 || art[at]==0)art[at]=color
        }
    }

    // The running carry uses KitArt's upright 21 x 12 maul. Engrave
    // only its flat interior to match the brass faces and diamond pin
    // on the two baked MaulArt follow-throughs. Keep the gameplay grip.
    private fun maulInlay(art:IntArray,p:TrailPose) {
        val l=X.toInt()+p.handX+5
        val t=Y.toInt()+p.handY-28
        for(y in 1..10)for(x in 1..19) {
            val edge=minOf(x,20-x)
            val d=abs(x-10)+abs(y-5)
            art[(t+y)*WIDTH+l+x]=when {
                edge==1 -> if(y<=7)GOLD else LEAF
                edge==2 -> if(y<=4)GOLD else 0xffad533b.toInt()
                edge==3 || d==4 -> INK
                d<=1 -> GOLD
                d<=3 -> 0xff49e0c3.toInt()
                y==1 -> LEAF
                y==10 -> 0xff703551.toInt()
                y<=4 -> 0xff7a759e.toInt()
                else -> 0xff524575.toInt()
            }
        }
    }

    private fun raster(b:LumenQuadBatch,page:IntArray,pixels:IntArray) {
        val f=b.floats
        for(q in 0 until b.count) {
            val k=16*q
            val texture=b.flags[q] and 255
            val x0=f[k].roundToInt()
            val y0=f[k+1].roundToInt()
            val x1=f[k+2].roundToInt()
            val y1=f[k+3].roundToInt()
            check(x0>=0 && y0>=0 && x1<=WIDTH && y1<=HEIGHT)
            val u=(f[k+4]*TrailSheet.WIDTH).roundToInt()
            val v=(f[k+5]*TrailSheet.HEIGHT).roundToInt()
            fun ch(n:Int)=(255*f[k+n]).roundToInt()
            val color=(ch(11) shl 24) or (ch(8) shl 16) or (ch(9) shl 8) or ch(10)
            for(y in y0 until y1)for(x in x0 until x1) {
                val c=when(texture) {
                    LumenQuadBatch.TEX_SURVEYOR -> page[(v+y-y0)*TrailSheet.WIDTH+u+x-x0]
                    LumenQuadBatch.TEX_SOLID -> color
                    LumenQuadBatch.TEX_SCENE -> reed(x-x0,y-y0,x1-x0,y1-y0)
                    else -> error("Unexpected technique texture $texture")
                }
                if(c ushr 24!=0)pixels[y*WIDTH+x]=c
            }
        }
    }

    // The native Foundry atlas is unavailable to Canvas. Illuminate its
    // horizontal contact crop as a brass ferrule and sea-glass spearhead.
    private fun reed(x:Int,y:Int,w:Int,h:Int):Int {
        val tip=w-1-x
        val edge=abs(y*2-h+1)
        if(tip<15 && edge<=minOf(1+tip,19-tip))return when {
            tip<=2 -> GOLD
            edge>=h-1 -> INK
            y*2<h -> MINT
            else -> 0xff509cb6.toInt()
        }
        if(edge<=3 && (tip in 14..16 || x in 1..3))return if(edge==3)INK else LEAF
        return if(edge==1)if(2*y<h)LEAF else 0xff915354.toInt() else 0
    }

    /** Three vellum leaves. Raised tabs and corner stones mark the active
     * step independently of colour. The Roman numerals are fixed pixel art. */
    fun paper(active:Boolean):IntArray {
        val ink=IntArray(STRIP*H)
        val trim=if(active)LEAF else 0xff706086.toInt()
        val bright=if(active)GOLD else 0xffb8a2b5.toInt()
        val rim=if(active)0xff945034.toInt() else 0xff352842.toInt()
        val night=if(active)0xff232039.toInt() else 0xff18182d.toInt()
        val haze=if(active)0xff694158.toInt() else 0xff34314c.toInt()
        val dawn=if(active)0xffa46759.toInt() else 0xff62506c.toInt()
        fun tint(a:Int,b:Int,k:Int):Int {
            var c=0xff000000.toInt()
            for(i in 0..16 step 8)c=c or ((((a ushr i and 255)*(64-k)+(b ushr i and 255)*k)/64) shl i)
            return c
        }
        for(step in 0..2) {
            fun dot(x:Int,y:Int,c:Int) { ink[y*STRIP+step*W+x]=c }
            fun bar(x:Int,y:Int,w:Int,h:Int,c:Int) {
                for(v in y until y+h)for(u in x until x+w)dot(u,v,c)
            }
            for(y in 2..83) {
                val fold=when(minOf(y-2,83-y)) { 0->8; 1->6; 2->4; 3,4->3; else->2 }
                val sky=if(y<=46)tint(night,haze,y) else tint(haze,dawn,2*(y-46).coerceAtMost(32))
                for(x in fold until W-fold) {
                    val edge=minOf(x-fold,W-1-x-fold,y-2,83-y)
                    val dx=x-(14+step*25)
                    val dy=y-20
                    val d=dx*dx+dy*dy
                    val ridge=53+abs((x+step*7)%23-12)/2
                    val c=when {
                        edge==0 -> trim
                        edge==1 -> rim
                        y>=75 -> INK
                        y==73 -> trim
                        y==74 || y>=66 -> 0xff292038.toInt()
                        y>ridge+5 -> 0xff29223e.toInt()
                        y>ridge -> tint(haze,INK,21)
                        d<29 && (dx+2)*(dx+2)+(dy-1)*(dy-1)>21 -> bright
                        d<159 -> tint(sky,dawn,(159-d)/5)
                        else -> sky
                    }
                    dot(x,y,c)
                }
            }
            for(n in 0..9) {
                val x=8+(37*n+step*13)%64
                val y=10+(n*7+step*5)%19
                dot(x,y,if(n%3==0)trim else bright)
            }
            for(side in listOf(-1,1)) {
                val x=if(side>0)4 else W-5
                for(k in 0..6) {
                    dot(x+side*k,10-k,bright)
                    dot(x+side*k,11-k,trim)
                }
                for(k in 0..4) {
                    bar(x+side*(k+2),70-k,1,k+1,if(k%2==0)trim else rim)
                    dot(x+side*(k+2),69-k,bright)
                }
                for(k in 0..2) {
                    dot(x+side*2,7+k,rim)
                    dot(x+side*3,7+k,bright)
                }
                for(k in 0..13)dot(40+side*(12+k),79,if(k==0)bright else rim)
            }
            if(active) {
                for(i in -5..5)bar(40+i,abs(i),1,8-abs(i),rim)
                for(i in -3..3)bar(40+i,1+abs(i),1,7-2*abs(i),GOLD)
                bar(39,3,3,3,0xff328184.toInt())
                dot(40,4,MINT)
                bar(27,74,27,12,rim)
                bar(28,74,25,11,INK)
                bar(28,85,25,1,LEAF)
            }
            for(n in 0..step) {
                val x=40-3*step+n*6
                bar(x-1,76,4,1,bright)
                bar(x,77,2,5,bright)
                bar(x-1,82,4,1,trim)
            }
        }
        return ink
    }
}
