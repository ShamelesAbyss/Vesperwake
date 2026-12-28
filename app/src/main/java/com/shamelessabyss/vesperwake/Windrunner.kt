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

    // Keep the seed husk at the push-off behind the boot during both flight cels.
    // Sample only the already visible tile under the contact. Never reveal hidden ore.
    fun kick(b:LumenQuadBatch,pose:TrailPose,left:Boolean,sx:Float,sy:Float,u:Float,
             x:Double,y:Double,terrain:IntArray,first:Int,top:Int,cols:Int) {
        val beat=pose.windStep
        if(beat !in 0..11 || beat%6<3 || !b.canFitScene(LIMIT+1) || cols !in 1..128 ||
            !x.isFinite() || !y.isFinite() || !sx.isFinite() || !sy.isFinite() || u !in 1f..2048f)return
        val age=beat%6-3
        val back=if(left)1 else -1
        val sole=if(beat<6)TrailPose.WINDRUN_3.toe else TrailPose.WINDRUN_9.heel
        val offset=back*((16-sole)/32.0+age*SurveyorStride.CYCLE/12)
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
        for(i in 0..2) {
            val px=foot+back*s*(2+i*2+age*(i+2))
            val py=sy+s*(20-i-age*(4-i)+age*age)
            val wide=if(plant && (i+age)%2==0)2f else 1f
            b.rect(px-wide*s,py,px+wide*s,py+s,shade)
            val tip=px+back*s*(wide-1)
            b.rect(tip-s,py-s,tip+s,py,bright)
        }
    }
}
