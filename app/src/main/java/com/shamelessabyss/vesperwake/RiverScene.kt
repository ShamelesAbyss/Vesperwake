// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*

/** Bounded presentation only. Valve position, receiver, grain and wheel speed
 * come from the same immutable native page, even with another tab selected. */
internal fun RootsPanel.waterworks(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,tick:Long){
    val a=river
    if(!b.artReady || a.size!=28 || a[9]==0)return
    fun sx(x:Int)=mx+(x+.5-cx).toFloat()*u
    fun sy(y:Int)=my+(y-cy).toFloat()*u
    val x=sx(a[15])
    val base=sy(a[16])
    val side=if(a[15]<0)-1 else 1
    val routed=a[10] and 2048!=0
    val stream=a[10] and 65536!=0
    val meter=a[10] and 32!=0 && !routed
    val sealed=a[10] and 4!=0
    val fast=a[14]>20
    val live=a[14]>0
    val gold=0xffffcd83.toInt()
    val foam=if(sealed)0xffa4ffe0.toInt() else 0xff81d3e4.toInt()
    if(a[10] and 64!=0 && abs(a[24]-cx)<mx/u+2){
        val lx=sx(a[24])
        val ly=sy(a[25])-u*.45f
        b.gradient(lx-u,ly-1.5f*u,lx+u,ly+.2f*u,0x00ffb63d,0x8affc782.toInt())
        b.fen(FenArt.RELIC,1,lx-.44f*u,ly-1.1f*u,.88f*u,1.16f*u)
        val band=ly-.91f*u*(a[13]/10000f)
        b.rect(lx-.37f*u,band,lx+.37f*u,band+.1f*u,if(live)foam else gold)
    }
    // Draw the bounded, metered reach only when native transport is active.
    // The same column reports the fault while the bed is broken.
    if(routed && a[10] and (8192 or 131072)==0){
        val home=a[10] shr 24
        val ax=sx(home+side)
        val foot=base+u*1.96f
        if(stream){
            val lo=minOf(x,ax)
            val hi=maxOf(x,ax)
            b.gradient(lo,base-.29f*u,hi,base+.04f*u,0x966abca6.toInt(),0xee174b72.toInt())
            b.rect(lo,base-.19f*u,hi,base-.13f*u,0xff52bfc3.toInt())
            val phase=(tick%36L)/36f
            for(i in 0 until 14){
                val xx=x+(ax-x)*((i+phase)/14f)
                b.rect(xx-.15f*u,base-.19f*u,xx+.15f*u,base-.14f*u,foam)
            }
            // The final tile drops vertically into the open Home pilot.
            b.gradient(ax-.21f*u,base,ax+.21f*u,foot,0xce75d9d8.toInt(),0xee286391.toInt())
            b.fen(FenArt.FALL,((tick/5)%6).toInt(),ax-.35f*u,base-.18f*u,.7f*u,2.14f*u)
            b.gradient(minOf(ax,sx(home))-.45f*u,foot-.32f*u,maxOf(ax,sx(home))+.45f*u,foot,foam,0x9060799b.toInt())
            for(i in 0 until minOf(4,a[18])){
                val vx=sx(home)+u*(i*.22f-.42f)
                b.rect(vx,foot-u*(.11f+.05f*(i%2)),vx+.12f*u,foot,0xfffadd8f.toInt())
            }
            b.fen(FenArt.MIST,((tick/8)%6).toInt(),ax-u,foot-.85f*u,2*u,u,0x9fffffff.toInt())
        }
        for(i in -2..2){
            val bar=ax+i*.16f*u
            b.rect(bar,foot-.74f*u,bar+.062f*u,foot,gold)
        }
    }
    if(x < -6*u || x>mx*2+6*u || base< -u || base>my*2+8*u)return
    val kind=a[9]
    val left=x-3.4f*u
    val source=x-side*2.1f*u
    val wheel=x+side*2f*u
    val tall=when(kind){1->5.9f;2->3.5f;3->4.3f;else->2.6f}
    if(kind==1)b.fen(FenArt.SPAN,if(sealed)1 else 0,left-.55f*u,base-u*7.1f,u*7.7f,u*7.7f,0xc6cab3af.toInt(),side<0)
    if(kind==2){
        for(i in 0..2)b.fen(FenArt.ROOTS,1+i,left+u*i*1.5f,base-u*2,u*2.2f,u*2)
        if(a[10] and 8==0)b.fen(FenArt.BASIN,0,left,base-u,6.4f*u,u)
    }
    b.fen(FenArt.INTAKE,(kind-1).coerceIn(0,2),left,base-u*tall,6.8f*u,u*tall,flip=side<0)
    val lip=base-u*tall*.63f
    val height=(.1f+a[13]*.00009f)*u
    b.gradient(source-.53f*u,lip-height,source+.53f*u,lip,0x9058dbe1.toInt(),0x604e639b)
    if(!routed && a[27]>0 && a[10] and 128==0){
        for(i in 0..10){
            val s=(i+((tick%12)/12f))/11
            val xx=source+(wheel-source)*s
            val yy=lip+(base-u*1.9f-lip)*s*s
            b.rect(xx-.23f*u,yy,xx+.23f*u,yy+u*(if(meter).09f else .18f),if(i%3==0)-1 else foam)
        }
    }
    if(live){
        b.fen(FenArt.FALL,((tick/5)%6).toInt(),wheel-u*.38f,base-u*1.95f,.76f*u,u*2)
        b.fen(FenArt.MIST,((tick/7)%6).toInt(),wheel-u*1.3f,base-.85f*u,u*2.6f,u,0xafffffff.toInt())
    }
    val phase=if(live)((tick/(if(fast)4 else 15))%6).toInt() else 0
    b.fen(FenArt.WHEEL,phase,wheel-1.31f*u,base-u*2.62f,2.62f*u,2.62f*u,flip=side<0)
    if(meter)for(i in -2..2){
        val bar=x+i*.18f*u
        b.rect(bar,lip-.14f*u,bar+.075f*u,lip+.54f*u,gold)
    }
    if(a[10] and 2!=0)b.fen(FenArt.RELIC,0,x-u*.51f,base-u*3.1f,u*1.02f,1.36f*u,if(sealed)foam else gold)
    val bulbs=if(routed)0 else minOf(4,a[18]+a[20])
    for(i in 0 until bulbs){
        val xx=wheel+side*u*(1.24f+.26f*i)
        val top=base-u*(.3f+.18f*(i%2))
        b.fen(FenArt.FIND,7,xx-u*.26f,top-.19f*u,.52f*u,.6f*u,if(i<a[18])foam else 0xff988b9c.toInt())
    }
    if(live && sealed && a[18]>0){
        val t=(tick%180)*.0349066f
        b.fen(FenArt.MOTH,((tick/5)%4).toInt(),wheel+side*u*(1.58f+.6f*cos(t)),base-u*(1.15f+.35f*sin(2*t)),.77f*u,.59f*u)
    }
}
