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
        bloom(b,bed,floor-.46f*u,.86f*u,if(lit)112+pulse else 63,false)
        cell(b,far,bed,floor,u/46f,-sign)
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
