// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The low cut turns the actual iron or mossbound pick in the hand.
 * Turn the two most vertical Zenith cuts over their grip to bite and
 * lever the stone. No duplicate tool plates or extra atlas upload. */
internal object SoundingArt {
    private val edge=intArrayOf(5,2,0,4,3,1)
    fun cut(step:Int,upgraded:Boolean)=ZenithArt.cut(edge[step],upgraded)
    fun flipped(step:Int)=step in 3..4

    fun draw(b:LumenQuadBatch,pose:TrailPose,sx:Float,sy:Float,u:Float,left:Boolean,upgraded:Boolean):Boolean {
        if(!pose.sounding || !b.canFitScene(1) || !sx.isFinite() || !sy.isFinite() || u !in 1f..2048f)return false
        val index=pose.soundingStep
        val down=flipped(index)
        val origin=cut(index,upgraded)
        val size=ZenithArt.SIZE
        val l=origin*TrailSheet.U
        val r=(origin+size)*TrailSheet.U
        val t=ZenithArt.TOP*TrailSheet.V
        val a=(ZenithArt.TOP+size)*TrailSheet.V
        val scale=u/32
        // Texel 24,24 becomes 23,23 after mirroring in both axes.
        val x=sx+scale*(if(left) -12-pose.handX-23 else 11+pose.handX-24)
        val y=sy+scale*(pose.handY-if(down)23 else 24)
        b.textured(x,y,x+size*scale,y+size*scale,if(left)r else l,if(down)a else t,
            if(left)l else r,if(down)t else a,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
        return true
    }
}
