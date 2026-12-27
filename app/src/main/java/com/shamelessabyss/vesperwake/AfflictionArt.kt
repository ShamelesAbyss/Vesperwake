// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.sqrt

/** Four small illuminated plates, cached for the lifetime of the planner.
 * These illustrate the choice. They never stand in for the terrain survey. */
internal class AfflictionArt {
    private val plates=arrayOfNulls<Bitmap>(4)
    fun image(id:Int):Bitmap=plates[id] ?: Plate().paint(id).also { plates[id]=it }

    private class Plate {
        private val w=156
        private val h=104
        private val pixels=IntArray(w*h)
        private fun ink(a:Int,b:Int,k:Int):Int {
            fun fade(s:Int):Int {
                val x=(a shr s) and 255
                return (x+((((b shr s) and 255)-x)*k)/100) shl s
            }
            return fade(16) or fade(8) or fade(0)
        }
        private fun dot(x:Int,y:Int,tone:Int) {
            if(x in 0 until w && y in 0 until h)pixels[y*w+x]=tone or 0xff000000.toInt()
        }
        private fun line(x:Int,y:Int,a:Int,b:Int,tone:Int) {
            val n=maxOf(1,abs(a-x),abs(b-y))
            for(i in 0..n)dot(x+(a-x)*i/n,y+(b-y)*i/n,tone)
        }
        private fun disc(x:Int,y:Int,r:Int,tone:Int) {
            for(dy in -r..r) {
                val span=sqrt((r*r-dy*dy).toDouble()).toInt()
                line(x-span,y+dy,x+span,y+dy,tone)
            }
        }
        private fun halo(x:Int,y:Int,r:Int,tone:Int) {
            for(j in maxOf(0,y-r)..minOf(h-1,y+r))for(i in maxOf(0,x-r)..minOf(w-1,x+r)) {
                val d=(i-x)*(i-x)+(j-y)*(j-y)
                if(d<r*r)dot(i,j,ink(pixels[j*w+i],tone,(r*r-d)*42/(r*r)))
            }
        }
        private fun star(x:Int,y:Int,r:Int,tone:Int) {
            line(x,y-r,x,y+r,tone)
            line(x-r,y,x+r,y,tone)
            disc(x,y,r/3,0xfff4c6)
        }
        private fun shard(x:Int,y:Int,r:Int) {
            halo(x,y-r/2,r,0x8350fb)
            for(i in 0..r) {
                val d=minOf(i/2,(r-i)*2/3,r/4)
                val a=x+i/7
                line(a-d,y-i,a+d,y-i,0x211238)
                line(a-d,y-i,a-d/2,y-i,if(i*2>r)0xac6cfa else 0x683099)
                dot(a+d,y-i,0x9c8be6)
                if(i%5!=0)dot(a-d,y-i,0xe9b3ff)
            }
        }
        private fun orchid(x:Int,y:Int,r:Int) {
            val f=y-r
            line(x,y,x-2,f+2,0x7680ad)
            line(x-1,y-3,x+5,y-7,0x8574bb)
            halo(x,f,r,0xb058ed)
            for(dx in -1..1) {
                disc(x+dx*4,f+abs(dx)*3,3,0xa132aa)
                disc(x+dx*4,f+abs(dx)*3-1,2,0xee8dff)
            }
            disc(x,f+3,2,0xffedcc)
        }
        private fun tree(x:Int,y:Int) {
            // Hooked branches, deep shadow in the fork and exposed roots.
            for(side in listOf(-1,1))for(i in 0..3) {
                val tip=x+side*(17+6*i)
                val height=y-30-8*i+(if(side==1)8 else 0)
                for(d in -2..2) {
                    line(x,y-17+d,tip-side*8,height+6+d,0x301731)
                    line(tip-side*8,height+6+d,tip,height-5+d,0x582037)
                }
                line(tip-side*8,height+4,tip,height-7,0xff9c3e)
                line(tip,height,tip+side*8,height-3,0x361332)
                for(j in 0..8) {
                    val a=tip-6+j*9%17
                    val b=height-8+j*7%13
                    val tone=when(j%3) { 0->0xfc9f32;1->0x992a30;else->0xc95226 }
                    disc(a,b,4+j%3,tone)
                    if(j%3==0)line(a,b-3,a+3,b-4,0xffec87)
                }
                line(tip-3,height,tip-3,height+8+i,0xf4a331)
                disc(tip-3,height+8+i,1,0xffed9d)
                val root=x+side*(19+i*5)
                line(x,y-12,root,y+i,0xe79339)
                line(x,y-11,root,y+i+1,0x692234)
            }
            for(i in 0..61) {
                val a=x+abs(i%28-14)/2-3
                val d=maxOf(3,9-i/8,15-i)
                line(a-d,y-i,a+d,y-i,0x351731)
                line(a-d,y-i,a-d/2,y-i,0x8a392b)
                dot(a+d,y-i,0xffc65d)
                dot(a-d/2,y-i,0xf69f41)
            }
            for(i in 0..5) {
                val a=x-3+i*11%9
                val b=y-7-i*8
                halo(a,b,10,0xffad19)
                disc(a,b,3,0xf58c23)
                disc(a-1,b-1,2,0xffed82)
            }
        }
        fun paint(id:Int):Bitmap {
            for(x in 0 until w) {
                val amber=id==2 || id==3 && x>=w/2
                val sky=if(id==0)0x102342 else if(amber)0x451839 else 0x0e1034
                val dawn=if(id==0)0x51b6ae else if(amber)0xffb12f else 0x9f61e4
                val peak=40+abs(x%52-26)/2+abs(x%17-9)/2
                val hill=59+abs((x+13)%47-23)/2
                val ground=81+abs((x+3)%43-21)/3
                for(y in 0 until h)dot(x,y,when {
                    y<peak -> ink(sky,dawn,y*72/peak)
                    y<hill -> ink(if(amber)0x973738 else 0x3f356b,dawn,42)
                    y<ground -> ink(0x1b1739,dawn,(y-hill)*2)
                    y==ground -> dawn
                    else -> ink(0x111127,dawn,4+(x*31+y*17)%13)
                })
            }
            for(i in 1..63)star(i*59%w,i*43%42,if(i%9==3)2 else 0,0xffefb2)
            if(id==0) {
                // The compass needle balances on a fallen star.
                halo(78,42,42,0x58dfd2)
                for(r in listOf(34,31,21)) {
                    disc(78,42,r,if(r==21)0x68d0df else 0xe8ae66)
                    disc(78,42,r-1,0x152443)
                }
                for(s in listOf(-1,1)) {
                    for(i in 0..28) {
                        val d=(28-i)/4
                        line(78-d,42+s*i,78,42+s*i,0xffdf9b)
                        line(78,42+s*i,78+d,42+s*i,0x9e643d)
                        line(78+i*s,42-d,78+i*s,42,0x7aded3)
                        line(78+i*s,42,78+i*s,42+d,0x4b8ca5)
                    }
                    for(i in -1..1)star(78+s*(if(i==0)34 else 24),42+i*24,3,0xffaf5c)
                    star(78,42+s*34,3,0xffaf5c)
                }
                star(78,42,9,0xffe7b6)
            }
            if(id==1 || id==3) {
                val x=if(id==1)94 else 45
                halo(x,29,33,0xa27cff)
                disc(x,29,17,0xf7b2ff)
                disc(x,27,16,0x1b1041)
                star(x+13,38,4,0xfedbff)
                for(i in 0..4)shard(9+i*14,88+i%3,if(i==2)51 else 14+i*17%23)
                for(i in 0..4)orchid(12+i*(if(id==1)30 else 14),94-i%2*5,14+i%3*4)
                for(i in 0..4)shard(7+i*13,18+i%3*7,6+i%3*5)
            }
            if(id==2 || id==3) {
                tree(if(id==2)83 else 118,88)
                for(i in 0..32) {
                    val x=if(id==2)5+i*39%146 else 84+i*17%69
                    star(x,26+i*31%69,if(i%3==0)2 else 1,0xffb42e)
                }
            }
            if(id==3) {
                halo(78,50,23,0xffadc0)
                for(y in 0 until h) {
                    val x=74+abs((y+8)%19-9)
                    line(x-2,y,x+2,y,0xb54a87)
                    line(x-1,y,x,y,0xffe9a3)
                }
                star(78,53,10,0xffe3f8)
            }
            return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
        }
    }
}
