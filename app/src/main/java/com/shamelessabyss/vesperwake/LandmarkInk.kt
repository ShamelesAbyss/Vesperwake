// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import kotlin.math.abs
import kotlin.math.roundToInt

/** A page of small illuminated initials. Only used in a paused menu.
 * The source is the actual skyline brush, with the working socket guide
 * suppressed. A new sheet has no memory of a previous session or visit. */
internal class LandmarkInk {
    companion object {
        const val W=56
        const val H=48
        private const val FOOT=42
        // Nine pigments in Atlas order, from pine and red ochre to blue glass.
        private val pigments=intArrayOf(0x226054,0x973e28,0x216276,0x754361,0x375583,
            0x7d3344,0x654887,0x74432d,0x17677a)
    }
    private val batch=LumenQuadBatch(96)

    fun badge(resources:Resources,mark:HorizonMark,height:Int)=badge(resources,impress(mark),height)

    fun badge(resources:Resources,pixels:IntArray,height:Int):BitmapDrawable {
        val bitmap=Bitmap.createBitmap(pixels,W,H,Bitmap.Config.ARGB_8888)
        return BitmapDrawable(resources,bitmap).apply {
            isFilterBitmap=false
            setBounds(0,0,height*W/H,height)
        }
    }

    // Clues are charcoal silhouettes. A visit inks in the windows, roof and
    // warm sky. Only a discovered structure can show a working restoration.
    fun impress(mark:HorizonMark):IntArray {
        val known=mark.known
        val archived=known && mark.archived && mark.slot in pigments.indices
        val lit=known && mark.restored && !archived
        // The field brush mirrors the wreck toward its coast. Journal
        // illuminations have a fixed orientation, even before discovery.
        // Project from a local origin so coordinates never enter the ink.
        // A sketch keeps the profile, never a stale claim about the site.
        val view=if(archived) HorizonMark(mark.slot,0,0,mark.variant,true,false,0)
            else mark.copy(x=0,y=0,socket=0,home=known && mark.home,restored=lit)
        batch.clear()
        LandmarkPaint.draw(batch,listOf(view),W*.5f,64f,view.x+.5,view.y+5.5,4f,0L,.91f,false,
            if(known)2048 else 800)
        val pixels=IntArray(W*H)
        val dye=if(archived)pigments[mark.slot] else 0
        val horizon=when {
            !known -> 0xa88da7
            lit -> 0x97e9c4
            mark.slot in 5..6 -> 0x98d6de
            else -> 0xffbc85
        }
        if(archived)vellum(pixels,mark,dye)
        else for(y in 2 until H-2) for(x in 2 until W-2) {
            val rim=minOf(x,W-1-x)+minOf(y,H-1-y)
            if(rim<8)continue
            val ridge=31+abs(x-11)%13/2+abs(x-30)%9/3
            val dx=x-(if(mark.variant and 1==0)12 else 43)
            val dy=y-14
            val color=when {
                y>=FOOT -> if(lit)0x305354 else 0x32273f
                y>=ridge -> if(known)0x755274 else 0x585476
                dx*dx+dy*dy<=36 -> if(lit)0xbffff1 else 0xffdfaf
                y<20 && (x*23+y*51)%109==0 -> 0xffedb5
                else -> shade(0x28274f,horizon,y*6)
            }
            pixels[y*W+x]=color or -0x1000000
        }
        return finish(pixels,known,lit,archived,dye)
    }

    // A seated portrait uses the actual field brush. The position and
    // pose are taken from the same paused HOM1 publication as the words.
    fun portrait(who:TrailJournal.Portrait,home:Homestead?):IntArray? {
        if(home==null)return null
        batch.clear()
        val kite=who==TrailJournal.Portrait.RUSK
        val signal=if(kite)home.roost==2 else home.bankStage==2
        val center=home.x+.5
        if(kite) {
            val u=if(signal)16f else 24f
            Rusk.draw(batch,home,W*.5f,FOOT.toFloat(),center,home.y-3.0,u,false,center,home.y.toDouble(),0)
        } else {
            Bankwatch.draw(batch,home,W*.5f,FOOT.toFloat(),center+home.bankOffset,home.y.toDouble(),
                21f,false,center,home.y.toDouble(),0)
        }
        if(batch.count==0 || batch.dropped!=0)return null
        val print=IntArray(W*H)
        val sky=if(kite)0x723a62 else 0x233957
        val sun=if(kite || home.bankOffset<0)44 else 11
        for(y in 2 until H-2)for(x in 2 until W-2) {
            if(minOf(x,W-1-x)+minOf(y,H-1-y)<8)continue
            val dx=x-sun
            val dy=y-10
            val ridge=28+abs(x-11)%9/2+abs(x-36)%13/2
            val color=when {
                y>=FOOT -> if(y==FOOT)0xffbb79 else 0x452541
                !kite && y>=34 -> if((x+2*y)%13<4 && y%2==0)0x5eaaae else 0x295476
                y>=ridge -> if(kite)0x673c5c else 0x29405d
                dx*dx+dy*dy<=20 -> if(kite)0xffedb8 else 0xa8fff1
                y<26 && (x*31+y*17+x*y*7)%137==0 -> 0xffedb5
                else -> shade(sky,if(kite)0xffae84 else 0x8fcac0,y*6)
            }
            print[y*W+x]=color or -0x1000000
        }
        return finish(print,true,signal,false,0)
    }

    private fun finish(pixels:IntArray,known:Boolean,lit:Boolean,archived:Boolean,dye:Int):IntArray {
        val f=batch.floats
        for(n in 0 until batch.count) {
            val base=n*16
            val left=f[base].roundToInt().coerceAtLeast(2)
            val top=f[base+1].roundToInt()
            val right=f[base+2].roundToInt().coerceAtMost(W-2)
            val bottom=f[base+3].roundToInt()
            val start=rgb(f,base+8)
            val end=rgb(f,base+12)
            val opacity=(f[base+11]*256).roundToInt()
            val flag=start==0xff7151 || start==0x81ffe4
            if(archived && flag)continue
            for(y in maxOf(2,top) until minOf(bottom,H-2)) {
                val raw=if(!known && !flag)0x261f41 else shade(start,end,256*(y-top)/(bottom-top))
                val ink=if(archived)etch(raw,dye) else raw
                for(x in left until right) {
                    val i=y*W+x
                    val color=if(opacity>=256)ink else shade(pixels[i],ink,opacity)
                    pixels[i]=color or -0x1000000
                }
            }
        }
        val rim=when {archived->0xd38b57;lit->0x81ffe4;known->0xffcb7e;else->0xcaa7b1} or -0x1000000
        for(y in 0 until H) for(x in 0 until W) {
            val a=minOf(x,W-1-x)
            val b=minOf(y,H-1-y)
            if(a+b<6)continue
            val i=y*W+x
            if(a==0 || b==0 || a+b==6)pixels[i]=rim
            else if(a==1 || b==1 || a+b==7)pixels[i]=0xff291b39.toInt()
        }
        if(archived)corners(pixels)
        return pixels
    }

    // Press the field brush's original shading into a limited ink wash.
    private fun etch(rgb:Int,dye:Int):Int {
        val value=((rgb ushr 16)+2*((rgb ushr 8) and 255)+(rgb and 255))/4
        return when {
            value<96 -> shade(0x191628,dye,(value-36).coerceAtLeast(0)*4)
            value<152 -> shade(dye,0xb47a48,(value-96)*3)
            else -> shade(0xbb6935,0xffe093,minOf(256,(value-152)*3))
        }
    }

    // The low sun, paper grain and hatching depend only on the bound profile.
    private fun vellum(pixels:IntArray,mark:HorizonMark,dye:Int) {
        // Aim through the open arch at the bell and the coast, away from the
        // taller glass tower on the road. A copper crescent marks night skies.
        val sun=when(mark.slot) {
            4,6 -> W/2
            8 -> if(mark.variant<4)W-11 else 10
            else -> if(mark.variant and 1==0)11 else W-12
        }
        val altitude=when(mark.slot) { 4,7,8->10;6->18;else->13 }
        val moon=mark.slot==3 || mark.slot==5 || mark.slot==7
        val sea=mark.slot in 3..5
        val wash=shade(0xffdf9c,dye,88)
        val crest=shade(0xe6b66e,dye,135)
        for(y in 2 until H-2) for(x in 2 until W-2) {
            if(minOf(x,W-1-x)+minOf(y,H-1-y)<8)continue
            val dx=x-sun
            val dy=y-altitude
            val r=dx*dx+dy*dy
            val pen=x+mark.variant*5
            val ridge=when(mark.slot) {
                0 -> 28+abs(pen%10-5)*2
                2 -> 30+abs(pen%20-10)/2
                3,4,5 -> 34+pen/10%2
                6,8 -> 26+abs(pen%18-9)
                else -> 28+2*(pen/4%4)
            }
            val color=when {
                y>=FOOT -> if(y==FOOT)0x382135 else dye
                sea && y>=ridge -> if(y==ridge || (y%2==0 && (pen+y*3)%11<5))crest else wash
                y>=ridge -> if(y==ridge || (x+2*y)%7==0)crest else wash
                moon && r<=29 -> if((dx-2)*(dx-2)+(dy+2)*(dy+2)<20)0xffefbb else 0xc06b39
                r<=18 -> if(dy>=2)0xce6e38 else 0xf5a04a
                r in 26..35 -> 0xc98749
                (dx==0 || dy==0) && r in 36..64 -> 0xdb9751
                (x*13+y*23)%101==0 -> 0xe5bd83
                else -> shade(0xe9a95c,0xffefbb,minOf(256,92+minOf(x,W-1-x,y)*16))
            }
            pixels[y*W+x]=color or -0x1000000
        }
    }

    private fun corners(pixels:IntArray) {
        for(y in 0..11)for(x in 0..11) {
            val a=minOf(x,y)
            val b=maxOf(x,y)
            val knot=abs(x-5)+abs(y-5)
            val copper=when {
                knot==0 -> 0xffefae
                knot==1 -> 0xdf8c46
                knot==2 -> 0x743135
                a==2 && b in 6..10 -> 0x994931
                a==3 && b==10 -> 0xb76439
                a==0 && b in 7..9 -> 0xffd282
                else -> continue
            } or -0x1000000
            pixels[y*W+x]=copper
            pixels[y*W+W-1-x]=copper
            pixels[(H-1-y)*W+x]=copper
            pixels[(H-1-y)*W+W-1-x]=copper
        }
    }

    private fun rgb(v:FloatArray,i:Int)=((v[i]*255).roundToInt() shl 16) or
        ((v[i+1]*255).roundToInt() shl 8) or (v[i+2]*255).roundToInt()

    private fun shade(a:Int,b:Int,t:Int):Int {
        val rb=((a and 0xff00ff)*(256-t)+(b and 0xff00ff)*t) ushr 8
        val g=((a and 0xff00)*(256-t)+(b and 0xff00)*t) ushr 8
        return (rb and 0xff00ff) or (g and 0xff00)
    }
}
