// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.floor

/**
 * World-lane reader for the two RRT1 masks. A bit only says DECK is present.
 * Actual contact still belongs to the Rust sweep. Solids are checked against
 * the published terrain at paint time, independently of the cached marks.
 */
internal class DeckWindow {
    private val staging=LongArray(28)
    private var installed:LongArray?=null
    private var session=0L
    private var stamp=0L
    private var anchorX=0
    private var anchorY=0
    private var sides=0

    internal inline fun sample(sid:Long,px:Double,py:Double,left:Int,cols:Int,key:IntArray,
                               scratch:IntArray,active:Boolean,playing:Boolean,read:(Int)->Boolean):LongArray? {
        if(!active || sid<=0L || !px.isFinite() || !py.isFinite() || cols !in 1..128 ||
            key.size<4 || scratch.size!=28)return null
        val x=floor(px).toInt()
        val y=floor(py).toInt()
        // The original four strata pages already span [x-8,x+7].
        val need=(if(left<x-8)1 else 0) or (if(left+cols>x+8)2 else 0)
        if(need==0)return null
        // Page 96 mixes roots.serial, including single-board and Camp edits.
        val revision=(key[3].toLong() shl 32) or (key[2].toLong() and 0xffffffffL)
        val resident=if(session==sid && anchorX==x && anchorY==y && stamp==revision)sides else 0
        val missing=need and resident.inv()
        if(missing==0)return installed
        if(!playing)return null
        // A change of aspect may expose the other half of a known field.
        // Carry forward only data with the exact same origin and revision.
        val prior=if(resident!=0)installed else null
        if(prior!=null)prior.copyInto(staging) else staging.fill(0)
        var present=prior!=null
        for(side in 0..1) {
            if(missing and (1 shl side)==0)continue
            // A failed half must not publish a partially updated bridge.
            if(!read(117+side))return null
            for(i in 0 until 28) {
                val bits=if(side==0)scratch[i].toLong() and 0xffffffL
                         else (scratch[i].toLong() shl 32) and (-1L shl 40)
                staging[i]=staging[i] or bits
                if(bits!=0L)present=true
            }
        }
        if(!present)installed=null
        else if(!staging.contentEquals(installed))installed=staging.copyOf()
        session=sid
        anchorX=x
        anchorY=y
        stamp=revision
        sides=resident or need
        return installed
    }
}

/** Scratch belongs to one foreground encoder. Frames remain immutable. */
internal class DeckPaint {
    private val spans=LongArray(28)

    fun paint(b:LumenQuadBatch,centre:IntArray,outer:LongArray?,left:Int,top:Int,
              tiles:IntArray,cols:Int,rows:Int,ox:Int,oy:Int,
              mx:Float,my:Float,cx:Double,cy:Double,u:Float) {
        if(!u.isFinite() || u<=0f)return
        // Never fill in unobserved cells from a projected neighbour.
        if(outer?.size==28)outer.copyInto(spans) else spans.fill(0L)
        for(i in centre.indices) {
            val word=centre[i]
            if(word==0)continue
            for(j in 0..3)if((word ushr (j*8)) and 255==23) {
                val r=i%7*4+j
                spans[r]=spans[r] or (1L shl (24+i/7))
            }
        }
        val first=left-24
        var boards=0
        var runs=0
        for(r in spans.indices) {
            var bits=spans[r]
            if(bits==0L)continue
            val ty=top+r-oy
            var visible=0L
            if(ty in 0 until rows)while(bits!=0L) {
                val i=bits.countTrailingZeroBits()
                val tx=first+i-ox
                if(tx in 0 until cols && tiles[ty*cols+tx]==0)visible=visible or (1L shl i)
                bits=bits and (bits-1)
            }
            spans[r]=visible
            boards+=visible.countOneBits()
            runs+=(visible and (visible shl 1).inv()).countOneBits()
        }
        if(boards==0)return

        // Keep the five-stroke Camp price on short bridges. At high density,
        // preserve every support plane before spending slots on joinery.
        // A 64x28 alternating mask has at most 896 disjoint runs.
        val detail=when {
            boards<=96 && b.canFitScene(5*boards)->5
            runs<=240 && b.canFitScene(2*runs)->2
            else->1
        }
        for(r in spans.indices) {
            var bits=spans[r]
            if(bits==0L)continue
            val row=top+r
            val y=my+(row-cy).toFloat()*u
            while(bits!=0L) {
                val start=bits.countTrailingZeroBits()
                val end=start+(bits ushr start).inv().countTrailingZeroBits()
                bits=if(end==64)0L else bits and (-1L shl end)
                val x0=first+start
                val x1=first+end
                if(detail==5) {
                    for(col in x0 until x1) {
                        val x=mx+(col-cx).toFloat()*u
                        // Derive both shared edges from the same integer
                        // address. A fractional zoom cannot open a crack.
                        val right=mx+(col+1-cx).toFloat()*u
                        plank(b,x,right,y,u,col==x0,col==x1-1,(col*21377) xor (row*9389))
                    }
                } else {
                    if(!b.canFitScene(detail))return
                    val x=mx+(x0-cx).toFloat()*u
                    val right=mx+(x1-cx).toFloat()*u
                    b.gradient(x,y,right,y+.24f*u,if(detail==1)GOLD else WOOD,SHADOW)
                    if(detail==2)b.rect(x,y,right,y+.063f*u,GOLD)
                }
            }
        }
    }

    private fun plank(b:LumenQuadBatch,x:Float,right:Float,y:Float,u:Float,
                      start:Boolean,end:Boolean,grain:Int) {
        // Rust's swept contact is the gold top. Both terminal bindings
        // extend below the beam, leaving a generous open drop-through gap.
        b.gradient(x,y,right,y+.24f*u,WOOD,SHADOW)
        b.rect(x,y,right,y+.063f*u,GOLD)
        val offset=when {
            start->.045f
            end->.775f
            else->.025f
        }
        val post=x+offset*u
        val cap=if(start || end).18f*u else .12f*u
        b.rect(post,y+.063f*u,post+cap,y+(if(start || end).33f else .275f)*u,SHADOW)
        if(start && end) {
            b.gradient(x+.775f*u,y+.063f*u,x+.955f*u,y+.33f*u,BRASS,SHADOW)
            b.gradient(post+.03f*u,y+.085f*u,post+.15f*u,y+.24f*u,BRASS,SHADOW)
        } else {
            b.rect(post+.022f*u,y+.085f*u,post+cap-.022f*u,y+.185f*u,BRASS)
            val knot=x+(if(end).08f else .295f)*u
            b.rect(knot,y+.119f*u,knot+(.32f+(grain and 3)*.05f)*u,y+.17f*u,0xff703546.toInt())
        }
    }

    private companion object {
        val WOOD=0xffb26a48.toInt()
        val SHADOW=0xff452439.toInt()
        val GOLD=0xffffcf81.toInt()
        val BRASS=0xff88e6cd.toInt()
    }
}
