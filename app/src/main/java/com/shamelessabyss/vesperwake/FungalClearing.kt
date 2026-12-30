// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.abs

/** The keeper of the lamp-fed gills. All habitat, time and focus signals
 * belong to Rust. There is no actor, path cache, loot or save on this side.
 * The gallery is six surveyed cells. Stay clear of its ends and lamp. */
internal object FungalClearing {
    const val LIMIT=6
    private const val LEG=144 // three cycles of eight poses, six world ticks each
    private const val TURN=96
    private const val NEAR=2.25f
    private const val STEP=MycelithSheet.WALK_PROJECTED_PX/8f
    private const val PIXEL=1f/30f

    fun install(input:InputStream,atlas:ByteArray,compressed:Boolean=true):Boolean {
        if(MycelithSheet.WIDTH!=TrailSheet.WIDTH ||
            TrailSheet.CLEARING_TOP+MycelithSheet.HEIGHT!=TrailSheet.HEIGHT)return false
        return try {
            val raw=ByteArray(MycelithSheet.WIDTH*MycelithSheet.HEIGHT*4)
            DataInputStream(if(compressed)GZIPInputStream(input) else input).use {
                it.readFully(raw)
                if(it.read()!= -1)return false
            }
            MycelithSheet.install(raw,atlas,TrailSheet.CLEARING_TOP)
        } catch(_:java.io.IOException) { false }
    }

    private fun cell(b:LumenQuadBatch,i:Int,x:Float,floor:Float,px:Float,dir:Int) {
        val w=MycelithSheet.w(i)
        val h=MycelithSheet.h(i)
        val left=x-px*if(dir>0)MycelithSheet.pivotX(i) else w-MycelithSheet.pivotX(i)
        val top=floor-px*MycelithSheet.pivotY(i)
        val l=MycelithSheet.x(i)*TrailSheet.U
        val r=(MycelithSheet.x(i)+w)*TrailSheet.U
        val t=(TrailSheet.CLEARING_TOP+MycelithSheet.y(i))*TrailSheet.V
        b.textured(left,top,left+px*w,top+px*h,if(dir>0)l else r,t,if(dir>0)r else l,
            t+h*TrailSheet.V,-1,LumenQuadBatch.TEX_SURVEYOR)
    }

    // Same soft, straight-alpha light cut as the native Velvetdeep crown.
    private fun bloom(b:LumenQuadBatch,x:Float,y:Float,r:Float,alpha:Int,gold:Boolean) {
        val u=if(gold)1196f else 1160f
        b.textured(x-r,y-r,x+r,y+r,u/512f,146f/512f,(u+32f)/512f,178f/512f,
            (alpha shl 24) or 0xffffff,LumenQuadBatch.TEX_SCENE)
    }

    fun draw(b:LumenQuadBatch,v:Velvetdeep,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
             tick:Long,heroX:Double,heroY:Double,motion:Boolean):Int {
        if(!b.artReady || !b.canFitScene(LIMIT+1) || !u.isFinite() || u<=0f || tick<0L ||
            !heroX.isFinite() || !heroY.isFinite())return -1
        val root=v.host+.5
        val sign=v.side
        val origin=mx+((root-cx)*u).toFloat()
        val floor=my+((v.floor-cy)*u).toFloat()
        if(!origin.isFinite() || !floor.isFinite() || floor<=0f || floor-2.4f*u>=2*my ||
            maxOf(origin,origin+sign*5.5f*u)<=0f || minOf(origin,origin+sign*5.5f*u)>=2*mx)return -1
        val seed=v.species*37+v.zone*71
        val phase=if(motion)((tick%480L+seed)%480L).toInt() else LEG
        val out=phase<LEG+TURN
        val time=phase%(LEG+TURN)
        val pace=minOf(time,LEG)/6
        // Quantize translation and pose on the same tick. The baked root
        // has already been removed. Facing mirrors around the ankle pivot.
        val along=NEAR+(if(out)pace else 24-pace)*STEP*PIXEL
        val away=heroX-(root+sign*along)
        val alert=abs(away)<.80 && abs(v.floor-heroY-.72)<.9
        val walk=time<LEG
        val face=when {
            walk -> if(out)sign else -sign
            v.active || v.silk -> if(away>=0)1 else -1
            else -> if(out)sign else -sign
        }
        val clip=when {
            walk -> MycelithSheet.WALK
            v.silk -> MycelithSheet.CURIOUS
            alert -> MycelithSheet.DEFEND
            v.active -> MycelithSheet.CURIOUS
            out -> MycelithSheet.FORAGE
            else -> MycelithSheet.IDLE
        }
        val millis=if(walk)pace*100L else (time-LEG)*1000L/60L
        val i=MycelithSheet.frame(clip,millis)
        val x=origin+sign*along*u
        val px=PIXEL*u
        val a=MycelithSheet
        val capX=x+face*(a.anchorX(i,a.CAP)-a.pivotX(i))*px
        val capY=floor+(a.anchorY(i,a.CAP)-a.pivotY(i))*px
        val pulse=if(motion)abs(60-phase%120)/3 else 10
        val lit=v.active || v.silk
        val close=a.fungus((seed+1)%3)
        val far=a.fungus(seed%3)
        val bed=origin+sign*4.55f*u
        val base=origin+sign*1.22f*u
        if(b.pearlFrondsReady) {
            // The frond is part of the cap silhouette. The foreground
            // keeper still supplies every pixel of the face and coat.
            PearlFronds.draw(b,v.zone,lit,pulse,capX,capY,px,face)
            PearlFronds.bed(b,seed%3,bed,floor,u/46f,-sign)
        } else {
            bloom(b,bed,floor-.46f*u,.86f*u,if(lit)112+pulse else 63,false)
            cell(b,far,bed,floor,u/46f,-sign)
        }
        cell(b,close,base,floor,u/57f,sign)
        bloom(b,capX,capY,.92f*u,if(lit)138+pulse else 68+pulse,v.silk)
        cell(b,i,x,floor,px,face)
        if(lit) {
            // A pearl held low marks focus. It rises to the cap in gold
            // only during Rust's short, usable second-jump window.
            val socket=if(v.silk)a.CAP else a.HAND_R
            val hx=x+face*(a.anchorX(i,socket)-a.pivotX(i))*px
            val hy=floor+(a.anchorY(i,socket)-a.pivotY(i))*px
            bloom(b,hx,hy,if(v.silk).37f*u else .17f*u,241,v.silk)
        }
        return i
    }
}

/** Nine 48px cuts in the unused end of the Surveyor row. Every cut keeps
 * a two-pixel border. Nothing here alters a PROMETHEUS cell or its bleed. */
internal object PearlFronds {
    const val X=1488
    private const val PITCH=52
    private const val SIZE=PITCH-4
    private const val TOP=TrailSheet.CLEARING_TOP+2
    private const val ROOT=22
    private const val STRIDE=TrailSheet.WIDTH

    fun install(sheet:ByteArray):Boolean {
        val a=MycelithSheet
        if(X+9*PITCH>STRIDE || TOP+SIZE+2>TrailSheet.HEIGHT ||
            sheet.size!=STRIDE*TrailSheet.HEIGHT*4)return false
        // Include both gutters even if a future source cut ends in alpha.
        for(i in 0..a.fungus(2))if(a.x(i)+a.w(i)+2>X)return false
        for(n in 0..2) {
            val i=a.fungus(n)
            val x=SIZE/2-a.pivotX(i).toInt()
            if(a.h(i)>SIZE || x<0 || x+a.w(i)>SIZE || a.pivotY(i)!=a.h(i).toFloat())return false
        }
        for(y in TOP-2 until TOP+SIZE+2) {
            val first=(y*STRIDE+X)*4
            for(i in first until first+9*PITCH*4)if(sheet[i]!=0.toByte())return false
        }
        for(n in 0..2) {
            paint(sheet,n*2,n+1,false)
            paint(sheet,n*2+1,n+1,true)
            lightBed(sheet,n)
        }
        return true
    }

    private fun corner(n:Int)=(TOP*STRIDE+X+n*PITCH+2)*4

    private fun ink(s:ByteArray,k:Int,rgb:Int,alpha:Int=255) {
        s[k]=(rgb shr 16).toByte()
        s[k+1]=(rgb shr 8).toByte()
        s[k+2]=rgb.toByte()
        s[k+3]=alpha.toByte()
    }

    // Put the pool of light and its fungus on the same quad. Retain the
    // exact floor, pivot and source scale of the original wild fungus.
    private fun lightBed(s:ByteArray,n:Int) {
        val a=MycelithSheet
        val i=a.fungus(n)
        val base=corner(n+6)
        for(y in 0 until SIZE)for(x in 0 until SIZE) {
            val d=24*24-(x-24)*(x-24)-(y-24)*(y-24)
            if(d>0)ink(s,base+(y*STRIDE+x)*4,0x61e6ed,d*d/3120)
        }
        val left=24-a.pivotX(i).toInt()
        for(y in 0 until a.h(i))for(x in 0 until a.w(i)) {
            val src=((TrailSheet.CLEARING_TOP+a.y(i)+y)*STRIDE+a.x(i)+x)*4
            if(s[src+3].toInt()==0)continue
            val dst=base+((SIZE-a.h(i)+y)*STRIDE+left+x)*4
            s.copyInto(s,dst,src,src+4)
        }
    }

    // Pixel art in cap-local coordinates. The lower end of every stem
    // continues behind the cap, including when the keeper leans to forage.
    private fun paint(s:ByteArray,n:Int,zone:Int,open:Boolean) {
        val base=corner(n)
        val dark=0x231835
        fun dot(x:Int,h:Int,color:Int) {
            ink(s,base+((ROOT-h)*STRIDE+x+24)*4,color)
        }
        fun rim(x:Int,h:Int) {
            dot(x-1,h,dark);dot(x+1,h,dark);dot(x,h-1,dark);dot(x,h+1,dark)
        }
        // Draw the stepped curves twice so the ink outline never cuts
        // through a neighbouring jewel or the spine of a feather.
        for(edge in 1 downTo 0) {
            fun pen(x:Int,h:Int,c:Int) {
                if(edge==1)rim(x,h) else dot(x,h,c)
            }
            when(zone) {
                1 -> { // Flooded clay. Dew gathers at the tips of croziers.
                    for(j in 0..2) {
                        val reach=if(j==0)-17 else if(j==1)11 else -6
                        val high=(if(j==0)13 else if(j==1)11 else 18)-(if(open)0 else 4)
                        val far=if(open)reach else reach*3/4
                        for(t in 0..32) {
                            val x=far*t*t/1024
                            val h=((high+5)*(64-t)*t+12*(32-t)*t)/1024-5
                            pen(x,h-1,0x216581)
                            pen(x,h,if(t>22)0x9ef1ce else if(t>12)0x47b3ae else 0x29658a)
                        }
                        pen(far,high-1,0x72ecc9)
                        val h=high-3
                        for(y in -2..1)for(x in -2..2)if(x*x+y*y<=5) {
                            pen(far+x,h+y,if(x>0 || y<0)0x3191bd else 0x73efe0)
                        }
                        pen(far,h-2,0x92ffe6)
                        pen(far+1,h-1,0x7ffcf6)
                        pen(far-1,h+1,0xf4ffea)
                        pen(far,h,0xf4ffea)
                    }
                }
                2 -> { // Sand galleries. Bent combs bearing rows of amber seed.
                    for(j in 0..2) {
                        val tilt=if(j==0)-16 else if(j==1)-6 else 8
                        val high=(if(j==0)9 else if(j==1)18 else 12)-(if(open)0 else 5)
                        for(t in 0..36) {
                            val x=tilt*t*t/1296+(j-1)*3
                            val h=(high+5)*t/36-5
                            // Long narrow awns fan out from the warm seam.
                            val spread=minOf(3,t/6,(36-t)/4)
                            for(k in -spread..spread)pen(x+k,h,when {
                                k==0 -> 0xffd888
                                t%7<=1 -> if(k<0)0xffad62 else 0xffe89c
                                k<0 -> 0xad564a
                                else -> 0xe98b49
                            })
                            if(t in 16..28 && t%6==0) {
                                pen(x-spread-1,h+1,0xffb867)
                                pen(x+spread+1,h+1,0xffdc91)
                            }
                        }
                        pen(tilt+(j-1)*3,high,0xffffb9)
                    }
                }
                else -> { // Crystal shale. Facets split the rim into cold and warm halves.
                    for(j in -2..2) {
                        val high=(if(j==0)18 else if(abs(j)==1)12 else 7)-(if(open)0 else 4)
                        val tip=j*(if(open)9 else 7)-2
                        for(t in 0..32) {
                            val h=(high+5)*t/32-5
                            val x=j*3+(tip-j*3)*t/32
                            val half=minOf(2,t/4,(32-t)/3)
                            for(k in -half..half)pen(x+k,h,when {
                                t>29 -> 0xfff6fd
                                k<0 -> if(t>22)0x9bfbff else 0x79a7ea
                                k==0 -> 0xffc7fc
                                else -> if(t>22)0xd48bf7 else 0x7d51b6
                            })
                        }
                    }
                }
            }
        }
    }

    private fun cut(b:LumenQuadBatch,n:Int,x:Float,y:Float,px:Float,dir:Int,h:Int,color:Int) {
        val left=(X+PITCH*n+2)*TrailSheet.U
        val right=left+SIZE*TrailSheet.U
        val r=24*px
        b.textured(x-r,y,x+r,y+h*px,if(dir>0)left else right,TOP*TrailSheet.V,
            if(dir>0)right else left,(TOP+h)*TrailSheet.V,color,LumenQuadBatch.TEX_SURVEYOR)
    }

    fun draw(b:LumenQuadBatch,zone:Int,lit:Boolean,pulse:Int,x:Float,y:Float,px:Float,dir:Int) {
        val tint=if(lit)0xffffff else 0xcccedf
        val alpha=if(lit)235+pulse else 210+pulse
        cut(b,(zone-1)*2+if(lit)1 else 0,x,y-ROOT*px,px,dir,ROOT+8,(alpha shl 24) or tint)
    }

    fun bed(b:LumenQuadBatch,n:Int,x:Float,y:Float,px:Float,dir:Int) {
        cut(b,n+6,x,y-SIZE*px,px,dir,SIZE,-1)
    }
}
