// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.roundToInt

/**
 * Bounded WorldLane-to-presenter transport. No Canvas, Surface, mutable world,
 * backend choice, or gameplay-readiness claims. One WorldLane writes snapshots.
 */
class EidolithLiveSceneSource {
    class Request(val surface:Long,val world:Long,val viewport:Long,val art:Long,
                  val width:Int,val height:Int,val pitch:Int)
    data class Offered(val key:EidolithSceneTuple.Key,val packet:ByteArray,val expedition:ByteArray?=null)
    @Volatile private var request:Request?=null
    private var latest:Offered?=null
    private var revision=0L // Only the existing frame producer increments this.
    private val terrain=EidolithCanonicalWsiPacket()
    private var snapshotRequest:Request?=null
    private var snapshotCells:IntArray?=null
    private var snapshotOre:ByteArray?=null
    private var snapshotVisibility:PrismaVisibilityMask?=null
    private var snapshotLeft=0;private var snapshotTop=0;private var snapshotCols=0;private var snapshotRows=0
    private var snapshotToken:Any?=null

    @Synchronized fun bind(value:Request?):Boolean {
        if(value!=null&&(value.surface<=0||value.world<=0||value.viewport<=0||value.art<=0||
            value.width !in 1..192||value.height !in 1..128||value.pitch !in 1..192)) {
            request=null;latest=null
            return false
        }
        request=value;latest=null
        return true
    }
    @Synchronized fun take(expected:Request):Offered? {
        if(request!==expected)return null
        return latest.also { latest=null }
    }
    /** Opt into reference-identity reuse only for immutable frame arrays; default callers
     * are byte-verified on every publication, including in-place array mutations. */
    fun publish(viewport:Long,left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,ore:ByteArray,
                visibility:PrismaVisibilityMask,playerX:Double,playerY:Double,cameraX:Double,cameraY:Double,
                targetX:Int?,targetY:Int?,hp:Int,maxHp:Int,visual:ExpeditionVisual?=null,
                reuseImmutableSnapshot:Boolean=false) {
        val q=request ?: return
        clearPending(q)
        if(q.viewport!=viewport||revision==Long.MAX_VALUE||!playerX.isFinite()||!playerY.isFinite()||
            !cameraX.isFinite()||!cameraY.isFinite()||(targetX==null)!=(targetY==null))return
        fun projected(v:Double):Int?=if(v.isFinite()&&v in -32768.0..32768.0)v.roundToInt() else null
        val ox=projected(q.width/2.0+(left-cameraX)*q.pitch) ?: return
        val oy=projected(q.height/2.0+(top-cameraY)*q.pitch) ?: return
        fun px(x:Double)=projected(ox+(x-left)*q.pitch)
        fun py(y:Double)=projected(oy+(y-top)*q.pitch)
        val actorX=px(playerX-.30) ?: return
        val actorY=py(playerY-1.15) ?: return
        val aw=(q.pitch*.60).roundToInt().coerceAtLeast(1)
        val ah=(q.pitch*1.15).roundToInt().coerceAtLeast(1)
        val actorVisible=actorX<q.width&&actorX+aw>0&&actorY<q.height&&actorY+ah>0
        val aimX=if(targetX!=null) px(targetX+.5) ?: return else 0
        val aimY=if(targetY!=null) py(targetY+.5) ?: return else 0
        val aimVisible=targetX!=null&&aimX in 0 until q.width&&aimY in 0 until q.height
        val key=EidolithSceneTuple.Key(q.surface,q.world,q.viewport,++revision,q.art,q.width,q.height)
        val token=if(reuseImmutableSnapshot) immutableSnapshotToken(q,left,top,cols,rows,cells,ore,visibility)
            else { clearSnapshotToken(); null }
        val base=terrain.build(left,top,cols,rows,cells,ore,visibility,q.width,q.height,ox,oy,q.pitch,token) ?: return
        val packet=EidolithSceneTuple.join(
            EidolithSceneTuple.Fragment.freeze(key,EidolithSceneTuple.Part.TERRAIN,base),
            EidolithSceneTuple.captureActor(key,EidolithSceneTuple.Actor(actorX,actorY,aw,ah,hp,maxHp,actorVisible)),
            EidolithSceneTuple.captureAim(key,EidolithSceneTuple.Aim(aimX,aimY,aimVisible))) ?: return
        val extra=visual?.freeze(packet,q,ox,oy,left,top,cols,rows)
        replace(q,Offered(key,packet,extra))
    }
    @Synchronized private fun clearPending(q:Request) {
        if(request===q)latest=null
    }
    private fun immutableSnapshotToken(q:Request,left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,
                                       ore:ByteArray,visibility:PrismaVisibilityMask):Any {
        if(snapshotRequest!==q || snapshotCells!==cells || snapshotOre!==ore ||
            snapshotVisibility!==visibility || snapshotLeft!=left || snapshotTop!=top ||
            snapshotCols!=cols || snapshotRows!=rows) {
            snapshotRequest=q;snapshotCells=cells;snapshotOre=ore;snapshotVisibility=visibility
            snapshotLeft=left;snapshotTop=top;snapshotCols=cols;snapshotRows=rows
            snapshotToken=Any()
        }
        return checkNotNull(snapshotToken)
    }
    private fun clearSnapshotToken() {
        snapshotRequest=null;snapshotCells=null;snapshotOre=null;snapshotVisibility=null
        snapshotToken=null
    }
    @Synchronized private fun replace(q:Request,frame:Offered) {
        if(request===q)latest=frame
    }
}
