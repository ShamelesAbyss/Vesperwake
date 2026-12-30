// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.SurveyorStride
import com.shamelessabyss.vesperwake.core.Tile
import kotlin.math.floor
import kotlin.math.round

/** Passenger on the existing measured stride. No second clock and no queued action. */
internal object Windrunner {
    const val LIMIT=6
    fun layer(base:TrailPose,kit:RootsPanel?,enabled:Boolean):TrailPose {
        if(!enabled || base.slot !in 30..41 || kit==null || kit.dead || kit.riding ||
            kit.guarding!=0 || kit.crouched || kit.hooked || kit.castWord!=0 ||
            kit.castX!=0 || kit.castY!=0 || kit.ford!=null)return base
        return TrailPose.entries[TrailPose.WINDRUN_0.ordinal+base.slot-30]
    }

    // The camera keeps moving between painted cels. Retreat by exactly
    // that distance to hold the footprint on a single piece of ground.
    fun tread(b:LumenQuadBatch,pose:TrailPose,left:Boolean,sx:Float,sy:Float,u:Float,
              x:Double,y:Double,terrain:IntArray,first:Int,top:Int,cols:Int,
              dx:Double,phase:Double,alpha:Double,rain:Boolean) {
        if(!pose.gait || (dx<0)!=left || kotlin.math.abs(dx) !in 1e-9..0.35 ||
            !alpha.isFinite() || !phase.isFinite() || !x.isFinite() || !y.isFinite() ||
            !sx.isFinite() || !sy.isFinite() || u !in 1f..2048f || cols !in 1..128 ||
            terrain.size%cols!=0 || kotlin.math.abs(y+.72-round(y+.72))>.0046)return
        val frame=HeroStride.frame(kotlin.math.abs(dx),phase,alpha)
        val beat=if(pose.windrun)pose.windStep else (pose.slot-18)%12
        // A held pose, reversed bow or another layer owns its own timing.
        if(beat!=frame.toInt())return
        if(pose.windrun && beat%6>=3) {
            kick(b,pose,left,sx,sy,u,x,y,terrain,first,top,cols,frame-beat,rain)
            return
        }
        if(!b.canFitScene(5) || (if(beat<6)pose.toeY else pose.heelY)!=44)return
        val sole=if(pose.windrun)22 else 25
        val offset=(if(left)-1 else 1)*((sole-15.5)/32.0+(.5-frame%6)*SurveyorStride.CYCLE/12)
        val at=x+offset
        val col=floor(at)-first
        val row=round(y+.72)-top
        if(col<0 || col>=cols || row<0 || row>=terrain.size/cols)return
        val id=terrain[row.toInt()*cols+col.toInt()]
        if(id!=Tile.EARTH.ordinal && id!=Tile.MOSS.ordinal &&
            id!=Tile.STONE.ordinal && id!=Tile.BEDROCK.ordinal)return
        val foot=sx+offset.toFloat()*u
        val l=foot-(at-floor(at)).toFloat()*u
        val s=u/32
        val ground=sy+22*s
        // Clip both penumbra and contact to the occupied face at a lip.
        val a=maxOf(l,foot-6*s)
        val z=minOf(l+u,foot+6*s)
        b.gradient(a,ground,z,ground+3*s,0x68140d22,0x00140d22)
        b.rect(maxOf(l,foot-4*s),ground,minOf(l+u,foot+4*s),ground+s,0x8e130e20.toInt())
        if(!rain)return
        val age=(frame%6).toFloat()
        val d=(3+age*1.35f)*s
        val glint=((165-21*age).toInt() shl 24) or 0xb9faff
        if(foot-d>=l)b.rect(foot-d,ground,foot-d+2*s,ground+s,glint)
        if(foot+d<=l+u)b.rect(foot+d-2*s,ground,foot+d,ground+s,glint)
    }

    // Keep the seed husk at the push-off behind the boot during both flight cels.
    // Sample only the already visible tile under the contact. Never reveal hidden ore.
    fun kick(b:LumenQuadBatch,pose:TrailPose,left:Boolean,sx:Float,sy:Float,u:Float,
             x:Double,y:Double,terrain:IntArray,first:Int,top:Int,cols:Int,
             fraction:Double=0.0,rain:Boolean=false) {
        val beat=pose.windStep
        if(beat !in 0..11 || beat%6<3 || !b.canFitScene(LIMIT+1) || cols !in 1..128 ||
            !x.isFinite() || !y.isFinite() || !sx.isFinite() || !sy.isFinite() || u !in 1f..2048f)return
        if(fraction !in 0.0..1.0)return
        val age=beat%6-3+fraction
        val back=if(left)1 else -1
        val sole=if(beat<6)TrailPose.WINDRUN_3.toe else TrailPose.WINDRUN_9.heel
        val offset=back*((15.5-sole)/32.0+(age-.5)*SurveyorStride.CYCLE/12)
        val col=floor(x+offset)-first
        val row=round(y+.72)-top
        if(col<0 || col>=cols || row<0 || row>=terrain.size/cols)return
        val tile=terrain[row.toInt()*cols+col.toInt()]
        val bright:Int
        val shade:Int
        val plant=tile==Tile.MOSS.ordinal
        when(tile) {
            Tile.MOSS.ordinal -> { bright=0xffc6ea93.toInt(); shade=0xbf51ba87.toInt() }
            Tile.EARTH.ordinal -> { bright=0xfff1be72.toInt(); shade=0xbda76a58.toInt() }
            Tile.STONE.ordinal, Tile.BEDROCK.ordinal -> { bright=0xffcedeec.toInt(); shade=0xb1838dae.toInt() }
            Tile.LUMEN.ordinal -> { bright=0xffffe1ff.toInt(); shade=0xbdb883ee.toInt() }
            else -> return
        }
        val s=u/32
        val foot=sx+offset.toFloat()*u
        val time=age.toFloat()
        for(i in 0..2) {
            val px=foot+back*s*(2+i*2+time*(i+2))
            val drop=rain && i!=1
            val lift=if(drop) (3-time)*time*(2.7f-i*.5f) else time*(4-i)-time*time
            val py=sy+s*(20-i-lift)
            val wide=if(!drop && plant && (i+age.toInt())%2==0)2f else 1f
            b.rect(px-wide*s,py,px+wide*s,py+s,if(drop)0xab4299c1.toInt() else shade)
            val tip=px+back*s*(wide-1)
            b.rect(tip-s,py-s,tip+s,py,if(drop)0xe3cbffff.toInt() else bright)
        }
    }
}
